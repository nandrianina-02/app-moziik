package com.moziik.app.lecteur

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.SettableFuture
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.moziik.app.BuildConfig
import com.moziik.app.MainActivity
import com.moziik.app.MoziikApplication
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.Ecoute
import com.moziik.app.donnees.horsligne.EcouteGardee
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.donnees.session.appel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import android.media.AudioManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first

/** Canal de la notification de lecture, repris de l'app Capacitor : les réglages de l'utilisateur sur ce canal sont gardés. */
private const val CANAL = "moziik_lecture"
/** L'écoute qui fait changer d'univers : assez pour être voulue, assez peu pour suivre l'auditeur. */
private const val DELAI_UNIVERS_MS = 30_000L
/** Durée du fondu de fin de la minuterie de veille. */
private const val FONDU_MS = 8_000L
/** Plafond du site pour le temps déclaré d'une écoute (6 heures). */
private const val ECOUTE_MAX_SECONDES = 21_600
private const val HISTORIQUE_MAX = 60
/** Relances automatiques après une coupure réseau, sur deux minutes au plus : jamais en boucle. */
private const val RELANCES_RESEAU_MAX = 3
private const val FENETRE_RELANCES_MS = 2 * 60_000L
/** Au-delà, la musique ne repart plus seule au retour du réseau : la personne serait surprise. */
private const val ATTENTE_RESEAU_MS = 3 * 60_000L
/** Pause laissée au réseau revenu pour s'établir, multipliée par le rang de la relance. */
private const val PAS_RELANCE_MS = 3_000L
/** Un appel très long ne laisse pas une attente ouverte indéfiniment. */
private const val ATTENTE_APPEL_MAX_MS = 2 * 60 * 60_000L
private const val MESSAGE_RESEAU_ATTENTE = "Connexion perdue. La lecture reprendra au retour du réseau."
/** Essais de chargement : trois pour un début de titre, six en plein titre (réseau présent). */
private const val ESSAIS_DEBUT = 3
private const val ESSAIS_EN_COURS = 6
/** Sans réseau en plein titre : un essai toutes les cinq secondes, cinq minutes au plus. */
private const val ATTENTE_HORS_RESEAU_MS = 5_000L
private const val ESSAIS_MAX = 60

private fun Throwable.chaine(): List<Throwable> = generateSequence(this) { it.cause }.take(8).toList()

/**
 * Le lecteur réel de l'app : il joue le son, garde la file et continue
 * écran éteint, avec sa notification, l'écran verrouillé et les boutons du
 * casque (Media3). Les écrans le pilotent par une MediaController (Lecteur).
 *
 * La file, son prolongement et le comptage des écoutes vivent ici et non
 * dans l'interface (spécification 5.1) : ils continuent quand l'app est en
 * arrière-plan.
 */
@OptIn(UnstableApi::class)
class ServiceLecture : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var arborescence: ArborescenceAuto
    private val portee = MainScope()
    private val compteur = CompteurEcoute()
    private val historique = ArrayDeque<String>()
    private lateinit var resolution: ResolutionFlux
    private lateinit var prolongement: Prolongement
    private var prolongementEnCours = false
    private var toursVides = 0
    private var ajoutInterne = false
    /** L'élément déjà relancé après un lien expiré chez l'hébergeur : une seule nouvelle tentative. */
    private var relance: String? = null

    private val conteneur get() = (application as MoziikApplication).conteneur

    override fun onCreate() {
        super.onCreate()
        val c = conteneur
        resolution = ResolutionFlux(c.reseau.client, BuildConfig.SITE, estVisiteur = { c.session.etat.value is EtatSession.Anonyme })
        prolongement = Prolongement(c.reseau.api, c.catalogue::univers, c.catalogue::mode) {
            // Un invité d'une écoute à plusieurs ne choisit pas la suite : c'est l'hôte.
            if (c.ensemble.estInvite) ModeSuite.ARRET else ModeSuite.AUTOMATIQUE
        }
        arborescence = ArborescenceAuto(c, BuildConfig.SITE)

        // Le réseau : /api/stream résolu en adresse du fichier, puis lu par OkHttp.
        val reseau = ResolvingDataSource.Factory(OkHttpDataSource.Factory(c.reseau.clientPublic)) { spec ->
            resolution.resoudre(spec.uri.toString())?.let { spec.withUri(Uri.parse(it)) } ?: spec
        }
        // Devant le réseau, le cache d'écoute : sa clé est l'adresse /api/stream (titre et qualité),
        // pas l'adresse signée qui change à chaque résolution. Un réécoute ne retélécharge rien.
        val avecCache = CacheDataSource.Factory()
            .setCache(c.cacheLecture.cache)
            .setUpstreamDataSourceFactory(reseau)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // Un visiteur passe toujours par le site : son quota d'écoutes se compte à la résolution (5.2).
        val distant = DataSource.Factory {
            if (c.session.etat.value is EtatSession.Anonyme) reseau.createDataSource() else avecCache.createDataSource()
        }
        // Un titre téléchargé se lit depuis le téléphone, sans passer par le site ni par le cache (spécification 6.2) :
        // DefaultDataSource lit les fichiers locaux et confie le reste au réseau.
        val sources = DefaultDataSource.Factory(this, distant)
        val fichiers = ResolvingDataSource.Factory(sources) { spec ->
            val local = idDuFlux(spec.uri.toString(), BuildConfig.SITE)?.let { c.horsLigne.telechargements.fichier(it) }
            if (local != null) spec.withUri(Uri.fromFile(local)) else spec
        }
        // Le Bass Boost se branche dans la sortie audio du lecteur, avant le changement de vitesse.
        val basses = TraitementBasses()
        portee.launch {
            combine(c.reglages.basses, c.reglages.bassesPuissance, c.reglages.bassesHarmoniques) { cle, puissance, harmoniques ->
                NiveauBass.de(cle).reglage ?: ReglageBasses.personnalise(puissance, harmoniques)
            }.collect { basses.chaine.reglage = it }
        }
        val rendus = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(basses))
                    .build()
        }
        val joueur = ExoPlayer.Builder(this, rendus)
            .setMediaSourceFactory(DefaultMediaSourceFactory(fichiers).setLoadErrorHandlingPolicy(PolitiqueErreurs { c.horsLigne.horsReseau.value }))
            // Démarrage rapide : la lecture part dès une seconde en mémoire (deux après une coupure),
            // et le tampon monte jusqu'à une minute, ce qui couvre aussi le début du titre suivant.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(20_000, 60_000, 1_000, 2_000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build(),
            )
            // Les déplacements de la notification et du casque : 10 s en arrière, 15 s en avant.
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(15_000)
            // `true` : pause quand un appel ou une autre app prend le son, reprise ensuite.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            // Casque débranché : pause, plutôt que de continuer sur le haut-parleur.
            .setHandleAudioBecomingNoisy(true)
            // Processeur et Wi-Fi gardés éveillés pendant la lecture en flux, écran éteint.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        joueur.addListener(Ecouteur(joueur))
        // Le réglage « volume égal » change en pleine lecture : le titre en cours suit aussitôt.
        portee.launch {
            c.reglages.volumeEgal.collect {
                volumeNormalisation = gainNormalisation(joueur.currentMediaItem?.sonie(), it)
                appliquerVolume()
            }
        }
        portee.launch {
            while (true) {
                if (joueur.isPlaying || volumeFondu != 1f) majFondu(joueur)
                delay(50)
            }
        }
        portee.launch {
            var tour = 0
            while (true) {
                if (joueur.isPlaying) {
                    val duree = joueur.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                    GadgetLecture.progression(this@ServiceLecture, joueur.currentPosition, duree)
                    joueur.currentMediaItem?.let { c.positionsLongues.garder(it.mediaId, joueur.currentPosition, duree) }
                    // Toutes les six secondes : si Android tue le processus, la position perdue reste courte (E10).
                    if (++tour % 2 == 0) garderReprise(this@ServiceLecture, joueur)
                }
                delay(3_000)
            }
        }

        val ouvrirApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, joueur, Rappels())
            .setSessionActivity(ouvrirApp)
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CANAL)
                .setChannelName(R.string.canal_lecture)
                .build()
                .also { it.setSmallIcon(R.drawable.ic_stat_moziik) },
        )

        // Connexion ou déconnexion : le quota et le plafond de qualité changent, les adresses déjà résolues ne valent plus.
        portee.launch {
            c.session.etat.drop(1).collect {
                resolution.oublier()
                if (it is EtatSession.Anonyme) withContext(Dispatchers.IO) { c.cacheLecture.vider() }
            }
        }

        // Minuterie de veille à heure fixe : le son baisse sur les 8 dernières secondes, puis la lecture s'arrête.
        portee.launch {
            c.veille.veille.collectLatest { v ->
                if (v !is Veille.A) return@collectLatest
                val j = session?.player ?: return@collectLatest
                try {
                    delay((v.finMs - System.currentTimeMillis() - FONDU_MS).coerceAtLeast(0))
                    val pas = 16
                    repeat(pas) { i ->
                        volumeVeille = 1f - (i + 1).toFloat() / pas
                        appliquerVolume()
                        delay(FONDU_MS / pas)
                    }
                    j.pause()
                    c.veille.annuler()
                } finally {
                    // Annulée en plein fondu, ou terminée : le volume revient pour la prochaine écoute.
                    volumeVeille = 1f
                    appliquerVolume()
                }
            }
        }
    }

    // Le volume du lecteur est le produit de trois réglages indépendants : l'égalisation du
    // titre en cours, le fondu entre deux titres et la minuterie de veille.
    private var volumeNormalisation = 1f
    private var volumeFondu = 1f
    private var volumeVeille = 1f
    private var arriveeAuto = false
    private var enchaineAvecPrecedent = false
    private var albumCourant: String? = null

    private var volumeReveil = 1f

    private fun appliquerVolume() {
        session?.player?.volume = volumeNormalisation * volumeFondu * volumeVeille * volumeReveil
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultat = super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_REVEIL) lancerReveil()
        return resultat
    }

    /**
     * Le réveil : la musique choisie part tout de suite, volume au plus bas,
     * puis monte sur une minute. La liste en ligne a deux secondes et demie
     * pour arriver ; au-delà, ou sans réseau, ce sont les titres téléchargés,
     * puis la dernière file écoutée : le réveil sonne toujours.
     */
    private fun lancerReveil() {
        val c = conteneur
        val joueur = session?.player ?: return
        portee.launch {
            val qualite = c.reglages.qualiteEffective()
            val enLigne = when (c.reglages.reveilSource.value) {
                "telechargements" -> null
                "aimes" -> withTimeoutOrNull(2_500) { runCatching { c.bibliotheque.titresAimes().shuffled() }.getOrNull() }
                else -> withTimeoutOrNull(2_500) { runCatching { c.catalogue.station().titres }.getOrNull() }
            }
            val elements = enLigne?.takeIf { it.isNotEmpty() }?.map { it.versElement(BuildConfig.SITE, "Réveil", qualite) }
                ?: c.horsLigne.telechargements.titres.value.shuffled().map { c.horsLigne.telechargements.versTitre(it).versElement(BuildConfig.SITE, "Réveil", qualite) }.takeIf { it.isNotEmpty() }
                ?: repriseSauvegardee(this@ServiceLecture, BuildConfig.SITE)?.mediaItems
            if (elements.isNullOrEmpty()) {
                stopSelf()
                return@launch
            }
            volumeReveil = 0.1f
            appliquerVolume()
            joueur.setMediaItems(elements.map(::complet), 0, 0L)
            joueur.prepare()
            joueur.play()
            val pas = 30
            repeat(pas) { i ->
                delay(MONTEE_REVEIL_MS / pas)
                volumeReveil = 0.1f + 0.9f * (i + 1) / pas
                appliquerVolume()
            }
        }
    }

    /** Le fondu, relu vingt fois par seconde pendant la lecture : il suit la position du titre. */
    private fun majFondu(j: Player) {
        val dureeMs = conteneur.reglages.fondu.value * 1000L
        val suivant = j.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { j.getMediaItemAt(it) }
        val courant = j.currentMediaItem
        val memeAlbum = courant?.albumId() != null && courant.albumId() == suivant?.albumId()
        val f = facteurFondu(
            positionMs = j.currentPosition,
            dureeTitreMs = j.duration.takeIf { it != C.TIME_UNSET } ?: 0L,
            dureeMs = dureeMs,
            finVersUnAutre = suivant != null && !memeAlbum && j.repeatMode != Player.REPEAT_MODE_ONE,
            debutDepuisUnAutre = arriveeAuto && !enchaineAvecPrecedent,
        )
        if (kotlin.math.abs(f - volumeFondu) > 0.004f) {
            volumeFondu = f
            appliquerVolume()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /**
     * L'app retirée des applications récentes : la musique en cours
     * continue, comme dans tout lecteur ; une lecture en pause s'arrête et
     * libère sa notification. Un service qui n'est plus au premier plan
     * (lecture en attente du réseau, par exemple) doit s'arrêter aussi :
     * laissé tel quel, Android le tuerait puis le relancerait sans file.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val joueur = session?.player
        if (joueur == null || !isPlaybackOngoing() || !joueur.playWhenReady || joueur.mediaItemCount == 0 || joueur.playbackState == Player.STATE_ENDED) {
            joueur?.let { garderReprise(this, it) }
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        session?.player?.let { garderReprise(this, it) }
        GadgetLecture.auRepos(this)
        declarer(compteur.terminer(SystemClock.elapsedRealtime()))
        session?.run {
            player.release()
            release()
        }
        session = null
        portee.cancel()
        super.onDestroy()
    }

    private fun declarer(ecoute: EcouteFinie?) {
        ecoute ?: return
        val c = conteneur
        val secondes = minOf(ecoute.secondes, ECOUTE_MAX_SECONDES).toDouble()
        c.horsLigne.telechargements.marquerEcoute(ecoute.id)
        // Portée de l'app : la déclaration part même si le service s'arrête juste après.
        c.portee.launch {
            val echec = appel { c.reseau.api.ecoute(ecoute.id, Ecoute(secondes, ecoute.complete)) }.exceptionOrNull()
            // Sans réseau, l'écoute est gardée et déclarée au retour de la connexion (6.4).
            if (echec is IOException) c.horsLigne.ecoutes.garder(EcouteGardee(ecoute.id, secondes, ecoute.complete))
        }
    }

    /**
     * Les éléments envoyés par l'écran, Android Auto ou un casque arrivent
     * sans adresse : on la repose ici, toujours /api/stream. Android Auto
     * n'envoie parfois que l'identifiant : les métadonnées viennent alors
     * de la liste qu'on lui a servie.
     */
    private fun complet(element: MediaItem): MediaItem {
        val base = if (element.mediaMetadata.title == null) arborescence.element(element.mediaId) ?: element else element
        return base.buildUpon().setUri(adresseFlux(BuildConfig.SITE, base.mediaId, conteneur.reglages.qualiteEffective())).build()
    }

    private inner class Rappels : MediaLibrarySession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems.map(::complet).toMutableList())

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // Android Auto envoie le seul titre touché : on joue toute sa liste à partir de lui, comme dans l'app.
            val seul = mediaItems.singleOrNull()
            val liste = if (seul != null && controller.packageName != packageName) arborescence.listeDe(seul.mediaId) else null
            val resultat = if (liste != null) {
                MediaSession.MediaItemsWithStartPosition(liste.first.map(::complet), liste.second, C.TIME_UNSET)
            } else {
                MediaSession.MediaItemsWithStartPosition(mediaItems.map(::complet), startIndex, startPositionMs)
            }
            return Futures.immediateFuture(resultat)
        }

        /**
         * Lecture demandée sans file (casque Bluetooth, voiture, gadget) : la dernière file reprend.
         * Ses adresses passent par complet(), comme toute file : la qualité suit le réglage et
         * l'économie de données, au lieu de la qualité haute posée par défaut à la sauvegarde.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            repriseSauvegardee(this@ServiceLecture, BuildConfig.SITE)?.let {
                Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(it.mediaItems.map(::complet), it.startIndex, it.startPositionMs))
            } ?: Futures.immediateFailedFuture(UnsupportedOperationException("Aucune file à reprendre"))

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(arborescence.racine, params))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            arborescence.element(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val futur = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            portee.launch {
                val resultat = runCatching { arborescence.enfants(parentId) }.fold(
                    { LibraryResult.ofItemList(paginer(it, page, pageSize), params) },
                    // Sans réseau, une liste du site ne vient pas : Android Auto l'annonce, les téléchargements restent.
                    { LibraryResult.ofError(SessionError.ERROR_IO) },
                )
                futur.set(resultat)
            }
            return futur
        }
    }

    private inner class Ecouteur(private val joueur: ExoPlayer) : Player.Listener {
        private var bascule: kotlinx.coroutines.Job? = null
        /** L'attente du réseau après une coupure, et combien de relances ont déjà eu lieu récemment. */
        private var relanceReseau: Job? = null
        private var relancesReseau = 0
        private var derniereRelance = 0L
        /** L'attente de la fin d'un appel qui a pris le son pour de bon. */
        private var finAppel: Job? = null

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                GadgetLecture.actualiser(this@ServiceLecture, joueur, portee)
            }
            // La file sauvegardée à chaque changement, la position à chaque pause (E10). Ici, dans le
            // service, et non dans l'app : la lecture continue écran éteint, l'app fermée.
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) {
                // Une file devenue vide ne l'est que par un geste explicite (Lecteur.viderLaFile : effacement
                // à la déconnexion) : la reprise est alors oubliée ici, après toute sauvegarde demandée avant.
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) && joueur.mediaItemCount == 0) {
                    oublierRepriseSauvegardee(this@ServiceLecture)
                } else {
                    garderReprise(this@ServiceLecture, joueur)
                }
            }
        }

        /**
         * Un appel prend en principe le son pour un temps : Media3 met alors en pause puis
         * reprend seul. Certaines applications d'appel le prennent pour de bon, et la musique
         * ne repartait plus. Si le téléphone est en appel à ce moment, la lecture reprend
         * quand il raccroche, sauf si la personne a relancé ou changé de titre entre-temps.
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                finAppel?.cancel()
                return
            }
            if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || !enAppel()) return
            val id = joueur.currentMediaItem?.mediaId ?: return
            finAppel?.cancel()
            finAppel = portee.launch {
                val fini = withTimeoutOrNull(ATTENTE_APPEL_MAX_MS) {
                    while (enAppel()) delay(1_000)
                } != null
                // Une seconde après le raccroché : le téléphone rend le son à la musique.
                delay(1_000)
                if (fini && !joueur.playWhenReady && joueur.currentMediaItem?.mediaId == id && joueur.playbackState != Player.STATE_ENDED) {
                    if (joueur.playbackState == Player.STATE_IDLE) joueur.prepare()
                    joueur.play()
                }
            }
        }

        private fun enAppel(): Boolean {
            val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            return audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            suivreUnivers(mediaItem)
            // Volume du nouveau titre ; le fondu d'entrée ne joue qu'après un enchaînement automatique.
            arriveeAuto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            enchaineAvecPrecedent = albumCourant != null && albumCourant == mediaItem?.albumId()
            albumCourant = mediaItem?.albumId()
            volumeNormalisation = gainNormalisation(mediaItem?.sonie(), conteneur.reglages.volumeEgal.value)
            // Une longue écoute laissée en cours reprend là où on l'avait quittée.
            mediaItem?.let { e -> conteneur.positionsLongues.reprise(e.mediaId)?.let { joueur.seekTo(it) } }
            majFondu(joueur)
            appliquerVolume()
            // « Fin du titre » : le titre suivant ne démarre pas.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && conteneur.veille.veille.value == Veille.FinDuTitre) {
                joueur.pause()
                conteneur.veille.annuler()
            }
            val maintenant = SystemClock.elapsedRealtime()
            declarer(compteur.terminer(maintenant))
            if (mediaItem != null) {
                compteur.demarrer(mediaItem.mediaId, mediaItem.dureeSecondes(), joueur.isPlaying, maintenant)
                historique.remove(mediaItem.mediaId)
                historique.addLast(mediaItem.mediaId)
                while (historique.size > HISTORIQUE_MAX) historique.removeFirst()
            }
            relance = null
            // Un autre titre : les attentes du titre précédent (réseau, fin d'appel) ne valent plus.
            relanceReseau?.cancel()
            finAppel?.cancel()
            relancesReseau = 0
            prolonger()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // En pause : la position d'une longue écoute est gardée tout de suite.
            if (!isPlaying) joueur.currentMediaItem?.let {
                conteneur.positionsLongues.garder(it.mediaId, joueur.currentPosition, joueur.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0L)
            }
            compteur.lecture(isPlaying, SystemClock.elapsedRealtime())
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) declarer(compteur.terminer(SystemClock.elapsedRealtime()))
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Une nouvelle file choisie par l'utilisateur : le prolongement repart de zéro.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && !ajoutInterne) toursVides = 0
        }

        override fun onRepeatModeChanged(repeatMode: Int) = prolonger()

        override fun onPlayerError(error: PlaybackException) {
            val chaine = error.chaine()
            val refus = chaine.firstNotNullOfOrNull { it as? ErreurFlux }
            val hote = chaine.firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }
            val courant = joueur.currentMediaItem
            when {
                refus?.statut == 402 -> {
                    joueur.pause()
                    conteneur.alertes.signaler(AlerteLecture.Quota)
                }
                refus?.statut == 403 || refus?.statut == 404 -> {
                    conteneur.alertes.signaler(AlerteLecture.Message("« ${courant?.mediaMetadata?.title ?: "Ce titre"} » n'est pas disponible."))
                    passerAuSuivant()
                }
                // Lien de l'hébergeur expiré ou révoqué : une nouvelle adresse au site, une fois.
                hote != null && hote.responseCode in setOf(403, 404, 410) && relance != courant?.mediaId -> {
                    relance = courant?.mediaId
                    resolution.oublier()
                    joueur.prepare()
                }
                refus == null && hote == null && chaine.any { it is IOException } -> {
                    val voulue = joueur.playWhenReady
                    joueur.pause()
                    val maintenant = SystemClock.elapsedRealtime()
                    if (maintenant - derniereRelance > FENETRE_RELANCES_MS) relancesReseau = 0
                    if (voulue && courant != null && relancesReseau < RELANCES_RESEAU_MAX) {
                        conteneur.alertes.signaler(AlerteLecture.Message(MESSAGE_RESEAU_ATTENTE))
                        relancerAuRetourDuReseau(courant.mediaId)
                    } else {
                        conteneur.alertes.signaler(AlerteLecture.Message("Connexion impossible. Vérifie ton réseau et réessaie."))
                    }
                }
                else -> {
                    joueur.pause()
                    conteneur.alertes.signaler(AlerteLecture.Message("La lecture de ce titre a échoué."))
                }
            }
        }

        /**
         * L'univers suit l'écoute : un titre évangélique écouté pour de bon
         * (30 s, toujours en cours) fait passer l'accueil, la radio et les
         * suites en évangélique, et inversement. Un titre lancé puis passé
         * aussitôt ne change rien.
         */
        private fun suivreUnivers(element: MediaItem?) {
            bascule?.cancel()
            val cible = element?.univers() ?: return
            val c = conteneur
            if (!c.reglages.universSuitEcoute.value) return
            bascule = portee.launch {
                delay(DELAI_UNIVERS_MS)
                if (joueur.currentMediaItem?.mediaId != element.mediaId || joueur.currentPosition < DELAI_UNIVERS_MS * 2 / 3) return@launch
                val actuel = c.catalogue.univers() ?: return@launch
                if (actuel == cible) return@launch
                c.catalogue.changerUnivers(cible)
                c.alertes.signaler(
                    AlerteLecture.Message(
                        if (cible == "christian") "Univers évangélique : l'accueil et la radio suivent votre écoute."
                        else "Univers général : l'accueil et la radio suivent votre écoute.",
                        succes = true,
                    ),
                )
            }
        }

        /**
         * La lecture coupée par le réseau repart seule quand il revient, au même endroit.
         * Bornée : trois relances en deux minutes au plus, et rien après trois minutes
         * d'attente. Si la personne a relancé, changé de titre ou vidé la file, rien ne bouge.
         */
        private fun relancerAuRetourDuReseau(id: String) {
            relancesReseau++
            relanceReseau?.cancel()
            relanceReseau = portee.launch {
                val revenu = withTimeoutOrNull(ATTENTE_RESEAU_MS) { conteneur.horsLigne.horsReseau.first { !it } } != null
                if (!revenu) return@launch
                delay(PAS_RELANCE_MS * relancesReseau)
                if (joueur.currentMediaItem?.mediaId != id || joueur.playWhenReady || joueur.playbackState != Player.STATE_IDLE) return@launch
                derniereRelance = SystemClock.elapsedRealtime()
                joueur.prepare()
                joueur.play()
                // Le message d'attente, s'il n'a pas encore été vu, n'a plus lieu d'être.
                val alertes = conteneur.alertes
                if (alertes.alerte.value == AlerteLecture.Message(MESSAGE_RESEAU_ATTENTE)) alertes.oublier()
            }
        }

        private fun passerAuSuivant() {
            if (joueur.hasNextMediaItem()) {
                joueur.seekToNextMediaItem()
                joueur.prepare()
            } else {
                joueur.pause()
            }
        }

        /** Combien de titres restent après le titre en cours, dans l'ordre réel (aléatoire compris), jusqu'à deux. */
        private fun restants(): Int {
            val chronologie = joueur.currentTimeline
            var index = joueur.currentMediaItemIndex
            var compte = 0
            while (compte < 2) {
                index = chronologie.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, joueur.shuffleModeEnabled)
                if (index == C.INDEX_UNSET) break
                compte++
            }
            return compte
        }

        /**
         * Sous deux titres restants, la suite est demandée (spécification
         * 5.6). La répétition de la file la rend inutile ; deux tours sans
         * rien de nouveau arrêtent les demandes.
         */
        private fun prolonger() {
            if (prolongementEnCours || toursVides >= 2 || joueur.mediaItemCount == 0) return
            if (joueur.repeatMode != Player.REPEAT_MODE_OFF || restants() >= 2) return
            val dernier = joueur.getMediaItemAt(joueur.mediaItemCount - 1)
            val exclus = (0 until joueur.mediaItemCount).map { joueur.getMediaItemAt(it).mediaId }.toSet() + historique
            prolongementEnCours = true
            portee.launch {
                val suite = prolongement.suite(dernier.mediaId, exclus, dernier.origine())
                prolongementEnCours = false
                // Une autre file a été lancée pendant l'attente : cette suite ne la concerne pas.
                if (joueur.mediaItemCount == 0 || joueur.getMediaItemAt(joueur.mediaItemCount - 1).mediaId != dernier.mediaId) return@launch
                if (suite.isEmpty()) {
                    toursVides++
                    return@launch
                }
                toursVides = 0
                val premier = joueur.mediaItemCount
                val finie = joueur.playbackState == Player.STATE_ENDED
                ajoutInterne = true
                joueur.addMediaItems(suite.map { it.versElement(BuildConfig.SITE, dernier.versTitreLu().source, conteneur.reglages.qualiteEffective()) })
                ajoutInterne = false
                // La file s'était terminée avant l'arrivée de la suite : la lecture reprend dessus.
                if (finie) joueur.seekToDefaultPosition(premier)
            }
        }
    }

    /**
     * Un refus du site ou de l'hébergeur ne s'arrange pas en réessayant : l'erreur remonte tout de suite.
     *
     * Une coupure réseau en plein titre (tunnel, ascenseur, passage du Wi-Fi au mobile) ne
     * l'arrête pas : tant que le téléphone n'a pas de réseau, le chargement est retenté toutes
     * les cinq secondes, cinq minutes au plus. Le lecteur reste « en chargement », donc au
     * premier plan avec son verrou de réveil, et repart seul au retour du réseau. Un titre qui
     * n'a encore rien chargé échoue vite, comme avant : sinon toucher un titre sans réseau
     * laisserait l'égaliseur tourner de longues minutes.
     */
    private class PolitiqueErreurs(private val horsReseau: () -> Boolean) : DefaultLoadErrorHandlingPolicy(ESSAIS_MAX) {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val definitive = loadErrorInfo.exception.chaine().any {
                it is ErreurFlux || (it is HttpDataSource.InvalidResponseCodeException && it.responseCode in 400..499)
            }
            if (definitive) return C.TIME_UNSET
            val delai = super.getRetryDelayMsFor(loadErrorInfo)
            if (delai == C.TIME_UNSET) return C.TIME_UNSET
            val evenement = loadErrorInfo.loadEventInfo
            val enCours = evenement.dataSpec.position > 0 || evenement.bytesLoaded > 0
            if (enCours && horsReseau()) return ATTENTE_HORS_RESEAU_MS
            // Les essais habituels de Media3 : trois pour un début de titre, six en plein titre.
            return if (loadErrorInfo.errorCount > (if (enCours) ESSAIS_EN_COURS else ESSAIS_DEBUT)) C.TIME_UNSET else delai
        }
    }
}
