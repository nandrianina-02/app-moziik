@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.moziik.app.ui.bibliotheque

import com.moziik.app.ui.composants.entree
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.moziik.app.ui.coquille.Destination
import com.moziik.app.ui.coquille.RetoucheOnglet
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import com.moziik.app.donnees.Conteneur
import com.moziik.app.donnees.horsligne.ActionGardee
import com.moziik.app.donnees.session.appel
import com.moziik.app.lecteur.AlerteLecture
import com.moziik.app.theme.Mouvement
import com.moziik.app.ui.menus.Menus
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.AlbumCourt
import com.moziik.app.donnees.catalogue.ArtisteCarte
import com.moziik.app.donnees.catalogue.Bibliotheque
import com.moziik.app.donnees.catalogue.PlaylistMienne
import com.moziik.app.donnees.catalogue.Titre
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.lecteur.EtatLecteur
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.BoutonPrincipal
import com.moziik.app.ui.composants.CarteArtiste
import com.moziik.app.ui.composants.CarteCollection
import com.moziik.app.ui.composants.CarteTitre
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.EnTeteSection
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.LigneTitre
import com.moziik.app.ui.composants.Puce
import com.moziik.app.ui.composants.apparitionUneFois
import com.moziik.app.ui.composants.pressable
import com.moziik.app.ui.conteneur
import com.moziik.app.ui.horsligne.listeTelechargements
import com.moziik.app.ui.menus.LocalMenus
import com.moziik.app.ui.menus.TuileIA
import com.moziik.app.ui.menus.fonctionIA
import com.moziik.app.ui.navigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.moziik.app.ui.horsligne.PastilleAlbum
import com.moziik.app.ui.horsligne.PastillePlaylist
import com.moziik.app.ui.composants.SqueletteListe

/** Une liste de la bibliothèque, chargée à part : chacune s'affiche à son arrivée (F1). */
data class Liste<T>(val elements: List<T>? = null, val erreur: String? = null)

class ModeleBibliotheque(private val bibliotheque: Bibliotheque) : ViewModel() {
    private fun <T> flux() = MutableStateFlow(Liste<T>())
    private val _playlists = flux<PlaylistMienne>()
    private val _aimes = flux<Titre>()
    private val _albums = flux<AlbumCourt>()
    private val _artistes = flux<ArtisteCarte>()
    private val _recents = flux<Titre>()
    val playlists: StateFlow<Liste<PlaylistMienne>> = _playlists.asStateFlow()
    val aimes: StateFlow<Liste<Titre>> = _aimes.asStateFlow()
    val albums: StateFlow<Liste<AlbumCourt>> = _albums.asStateFlow()
    val artistes: StateFlow<Liste<ArtisteCarte>> = _artistes.asStateFlow()
    val recents: StateFlow<Liste<Titre>> = _recents.asStateFlow()

    /** Le compte dont les listes sont affichées : un autre compte ne doit jamais les voir. */
    private var compte: String? = null
    /** Augmente à chaque changement de compte : une réponse demandée pour l'ancien est jetée. */
    private var generation = 0
    /** Les titres retirés des aimés dont l'annulation reste possible : un rechargement ne les remet pas. */
    private val retraits = mutableSetOf<String>()

    private fun <T> remplir(cible: MutableStateFlow<Liste<T>>, chargement: suspend () -> List<T>) {
        val tour = generation
        viewModelScope.launch {
            val resultat = try {
                Liste(chargement())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // La liste déjà affichée reste en place : une panne ne vide pas l'écran.
                cible.value.copy(erreur = messageErreur(e))
            }
            if (tour == generation) cible.value = resultat
        }
    }

    fun charger(compte: String) {
        if (compte != this.compte) {
            // Déconnexion puis autre compte : les listes du précédent disparaissent avant
            // tout chargement, même si celui-ci échoue faute de réseau.
            this.compte = compte
            generation++
            retraits.clear()
            _playlists.value = Liste()
            _aimes.value = Liste()
            _albums.value = Liste()
            _artistes.value = Liste()
            _recents.value = Liste()
        }
        remplir(_playlists) { bibliotheque.mesPlaylists() }
        remplir(_aimes) { bibliotheque.titresAimes().filterNot { it.id in retraits } }
        remplir(_albums) { bibliotheque.albumsEnregistres() }
        remplir(_artistes) { bibliotheque.artistesSuivis() }
        remplir(_recents) { bibliotheque.recents() }
    }

    /** Retire la ligne d'un titre aimé tout de suite ; rend sa place, pour l'annulation. */
    fun masquerAime(titre: Titre): Int {
        retraits += titre.id
        val liste = _aimes.value.elements ?: return 0
        val place = liste.indexOfFirst { it.id == titre.id }
        if (place >= 0) _aimes.value = _aimes.value.copy(elements = liste.toMutableList().also { it.removeAt(place) })
        return place.coerceAtLeast(0)
    }

    /** « Annuler » : la ligne revient à sa place, rien n'a été envoyé au site. */
    fun retablirAime(titre: Titre, place: Int) {
        retraits -= titre.id
        val liste = _aimes.value.elements ?: return
        if (liste.any { it.id == titre.id }) return
        _aimes.value = _aimes.value.copy(elements = liste.toMutableList().also { it.add(place.coerceIn(0, it.size), titre) })
    }

    fun retraitEnvoye(id: String) {
        retraits -= id
    }
}

/**
 * Le retrait d'un titre aimé, envoyé quand la barre d'annulation s'est refermée. Le site
 * bascule l'état : si le titre n'était déjà plus aimé, la bascule vient de le remettre,
 * et une seconde le retire.
 */
private fun envoyerRetraitAime(c: Conteneur, menus: Menus, modele: ModeleBibliotheque, titre: Titre) {
    c.portee.launch {
        appel { c.reseau.api.basculerAime(titre.id) }
            .onSuccess { etat -> if (etat.liked) appel { c.reseau.api.basculerAime(titre.id) } }
            .onFailure {
                if (it is java.io.IOException) {
                    c.horsLigne.actions.garder(ActionGardee.Aime(titre.id, false))
                    c.alertes.signaler(AlerteLecture.Message("Pas de réseau : le retrait sera envoyé au retour de la connexion."))
                } else {
                    c.alertes.signaler(AlerteLecture.Message(messageErreur(it)))
                }
            }
        modele.retraitEnvoye(titre.id)
        menus.bibliothequeChangee()
    }
}

private enum class Onglet(val libelle: String) { TOUT("Tout"), PLAYLISTS("Playlists"), TITRES("Titres"), ALBUMS("Albums"), ARTISTES("Artistes"), PODCASTS("Podcasts"), TELECHARGEMENTS("Téléchargements") }

/**
 * « Ma zone » (app/bibliotheque/page.tsx) : playlists, titres aimés, albums
 * et podcasts enregistrés, artistes suivis, écoutes récentes, titres
 * téléchargés. Réservée aux comptes connectés : une déconnexion efface les
 * téléchargements (6.1).
 */
@Composable
fun EcranBibliotheque(onConnexion: () -> Unit) {
    val c = conteneur()
    val session by c.session.etat.collectAsStateWithLifecycle()
    if (session !is EtatSession.Connecte) {
        Invitation(onConnexion)
        return
    }
    val menus = LocalMenus.current
    val modele: ModeleBibliotheque = viewModel { ModeleBibliotheque(c.bibliotheque) }
    val compte = (session as EtatSession.Connecte).utilisateur.id
    // Rechargée à chaque changement fait ailleurs : un j'aime, une playlist créée ou modifiée.
    LaunchedEffect(menus.version, compte) { modele.charger(compte) }
    val playlists by modele.playlists.collectAsStateWithLifecycle()
    val aimes by modele.aimes.collectAsStateWithLifecycle()
    val albums by modele.albums.collectAsStateWithLifecycle()
    val artistes by modele.artistes.collectAsStateWithLifecycle()
    val recents by modele.recents.collectAsStateWithLifecycle()
    val lecture by c.lecteur.etat.collectAsStateWithLifecycle()
    val telecharges by c.horsLigne.telechargements.titres.collectAsStateWithLifecycle()
    val titresHorsLigne = androidx.compose.runtime.remember(telecharges) { telecharges.map(c.horsLigne.telechargements::versTitre) }
    // Sans réseau, rien d'autre ne se charge : Ma zone s'ouvre sur ce qui est sur le téléphone.
    var onglet by rememberSaveable { mutableStateOf(if (c.horsLigne.horsReseau.value) Onglet.TELECHARGEMENTS else Onglet.TOUT) }
    val p = LocalPalette.current
    val nav = navigation()
    val vus = com.moziik.app.ui.composants.rememberVus()

    val podcasts = albums.elements.orEmpty().filter { it.type == "podcast" }
    val disques = albums.elements.orEmpty().filter { it.type != "podcast" }
    val onglets = Onglet.entries.filter { it != Onglet.PODCASTS || podcasts.isNotEmpty() }
    val avecIA = fonctionIA("playlist")

    // Retirer un titre aimé : la ligne se replie tout de suite, une barre propose d'annuler,
    // et l'envoi au site attend qu'elle se referme d'elle-même (durée courte).
    val barre = remember { SnackbarHostState() }
    val portee = rememberCoroutineScope()
    val retirerAime: (Titre) -> Unit = { t ->
        val place = modele.masquerAime(t)
        portee.launch {
            // Une seule barre à la fois : la précédente se referme et son retrait part.
            barre.currentSnackbarData?.dismiss()
            var annule = false
            try {
                annule = barre.showSnackbar(
                    "« ${t.title} » retiré de tes titres aimés.",
                    actionLabel = "Annuler",
                    duration = SnackbarDuration.Short,
                ) == SnackbarResult.ActionPerformed
            } finally {
                // Écran quitté pendant la barre : le retrait part quand même, il a été demandé.
                if (annule) modele.retablirAime(t, place) else envoyerRetraitAime(c, menus, modele, t)
            }
        }
    }

    // Changement d'onglet : le contenu arrive en fondu, glissé de 16 dp du côté de l'onglet choisi.
    val etatListe = rememberLazyListState()
    RetoucheOnglet(Destination.MA_ZONE) { etatListe.animateScrollToItem(0) }
    val bascule = remember { Animatable(1f) }
    var sens by remember { mutableIntStateOf(1) }
    val dernier = remember { intArrayOf(onglet.ordinal) }
    LaunchedEffect(onglet) {
        if (dernier[0] == onglet.ordinal) return@LaunchedEffect
        sens = if (onglet.ordinal > dernier[0]) 1 else -1
        dernier[0] = onglet.ordinal
        // Les onglets restent collés en haut : le nouvel onglet commence juste dessous.
        if (etatListe.firstVisibleItemIndex > 1) etatListe.scrollToItem(1)
        bascule.snapTo(0f)
        bascule.animateTo(1f, tween(Mouvement.ENTREE_PAGE, easing = Mouvement.sortieDouce))
    }
    val glisse = with(LocalDensity.current) { 16.dp.toPx() }
    val mouvement = Modifier.graphicsLayer {
        alpha = bascule.value
        translationX = sens * glisse * (1f - bascule.value)
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = etatListe, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item(key = "titre") { Text("Ma bibliothèque", style = Texte.titreFiche, color = p.encre.compose, modifier = Modifier.padding(top = 16.dp)) }
        // Les onglets restent en haut : on passe des titres aux albums sans remonter.
        stickyHeader(key = "onglets") {
            LazyRow(Modifier.fillMaxWidth().background(p.base.compose).padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(onglets) { o -> Puce(o.libelle, o == onglet) { onglet = o } }
            }
        }
        if (onglet == Onglet.TOUT) {
            item(key = "compteurs") {
                // Les compteurs prennent l'accent du thème : des teintes fixes ignoreraient le thème choisi.
                val teinte = p.accent.compose
                Column(mouvement.apparitionUneFois("compteurs", 0, vus), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Compteur(R.drawable.lucide_heart, "Titres aimés", aimes.elements?.size, teinte, Modifier.weight(1f)) { onglet = Onglet.TITRES }
                        Compteur(R.drawable.lucide_list_music, "Playlists", playlists.elements?.size, teinte, Modifier.weight(1f)) { onglet = Onglet.PLAYLISTS }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Compteur(R.drawable.lucide_disc_3, "Albums", disques.size.takeIf { albums.elements != null }, teinte, Modifier.weight(1f)) { onglet = Onglet.ALBUMS }
                        Compteur(R.drawable.lucide_users, "Artistes suivis", artistes.elements?.size, teinte, Modifier.weight(1f)) { onglet = Onglet.ARTISTES }
                    }
                }
            }
            recents.elements?.takeIf { it.isNotEmpty() }?.let { titres ->
                item(key = "recents") {
                    Column(mouvement.padding(top = 28.dp)) {
                        EnTeteSection("Récemment écoutés")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(titres, key = { _, t -> t.id }) { i, t ->
                                CarteTitre(
                                    t, t.id == lecture.courant?.id, lecture.enLecture,
                                    onClick = { c.lecteur.lire(titres, i, "Récemment écouté") },
                                    modifier = Modifier.width(132.dp),
                                    onAppuiLong = { menus.titre(t, "Récemment écouté") },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "playlists-apercu") {
                Column(mouvement.padding(top = 28.dp)) {
                    EnTeteSection("Playlists", onVoirTout = { onglet = Onglet.PLAYLISTS })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        item(key = "creer") { TuileCreer(Modifier.width(132.dp)) { menus.nouvellePlaylist() } }
                        if (avecIA) item(key = "ia") { TuileIA(Modifier.width(132.dp)) { menus.composerAvecIA() } }
                        items(playlists.elements.orEmpty().take(8), key = { it.id }) { pl -> CartePlaylist(pl, Modifier.width(132.dp)) { nav.playlist(pl.id) } }
                    }
                }
            }
            titresAimes(aimes, lecture, apercu = true, onVoirTout = { onglet = Onglet.TITRES }, mouvement = mouvement, retirer = retirerAime)
            if (disques.isNotEmpty()) {
                item(key = "albums-apercu") {
                    Column(mouvement.padding(top = 28.dp)) {
                        EnTeteSection("Albums", onVoirTout = { onglet = Onglet.ALBUMS })
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(disques.take(8), key = { it.id }) { a ->
                                CarteCollection(
                                    a.title, a.artist?.stageName ?: "Artiste supprimé", a.coverUrl, onClick = { nav.album(a.id) },
                                    modifier = Modifier.width(132.dp), verifie = a.artist?.verified == true, badge = R.drawable.lucide_disc_3, pastille = { PastilleAlbum(a.id, a.title, a.coverUrl) },
                                )
                            }
                        }
                    }
                }
            }
            artistes.elements?.takeIf { it.isNotEmpty() }?.let { liste ->
                item(key = "artistes-apercu") {
                    Column(mouvement.padding(top = 28.dp)) {
                        EnTeteSection("Artistes suivis", onVoirTout = { onglet = Onglet.ARTISTES })
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(liste.take(10), key = { it.id }) { a ->
                                CarteArtiste(a.stageName, a.coverUrl, a.verified, null, onClick = { nav.artiste(a.id) }, modifier = Modifier.width(88.dp))
                            }
                        }
                    }
                }
            }
        }
        when (onglet) {
            Onglet.PLAYLISTS -> grille("playlists", listOfNotNull<Any>("creer", if (avecIA) "ia" else null) + playlists.elements.orEmpty(), playlists.erreur, playlists.elements == null, mouvement) { element ->
                when (element) {
                    is PlaylistMienne -> CartePlaylist(element, Modifier.fillMaxWidth()) { nav.playlist(element.id) }
                    "ia" -> TuileIA(Modifier.fillMaxWidth()) { menus.composerAvecIA() }
                    else -> TuileCreer(Modifier.fillMaxWidth()) { menus.nouvellePlaylist() }
                }
            }
            Onglet.TITRES -> titresAimes(aimes, lecture, apercu = false, onVoirTout = null, mouvement = mouvement, retirer = retirerAime)
            Onglet.ALBUMS -> grille("albums", disques, albums.erreur, albums.elements == null, mouvement, vide = "Aucun album enregistré. Touche « Ajouter » sur la fiche d'un album.") { a ->
                a as AlbumCourt
                CarteCollection(
                    a.title, a.artist?.stageName ?: "Artiste supprimé", a.coverUrl, onClick = { nav.album(a.id) },
                    modifier = Modifier.fillMaxWidth(), verifie = a.artist?.verified == true, badge = R.drawable.lucide_disc_3, pastille = { PastilleAlbum(a.id, a.title, a.coverUrl) },
                )
            }
            Onglet.PODCASTS -> grille("podcasts", podcasts, albums.erreur, albums.elements == null, mouvement, vide = "Aucun podcast enregistré.") { a ->
                a as AlbumCourt
                CarteCollection(
                    a.title, a.artist?.stageName ?: "Artiste supprimé", a.coverUrl, onClick = { nav.album(a.id) }, modifier = Modifier.fillMaxWidth(),
                    badge = R.drawable.lucide_podcast, pastille = { PastilleAlbum(a.id, a.title, a.coverUrl) },
                )
            }
            Onglet.ARTISTES -> grille("artistes", artistes.elements.orEmpty(), artistes.erreur, artistes.elements == null, mouvement, colonnes = 3, vide = "Tu ne suis encore aucun artiste.") { a ->
                a as ArtisteCarte
                CarteArtiste(a.stageName, a.coverUrl, a.verified, a.followersCount?.let { "$it abonné${if (it > 1) "s" else ""}" }, onClick = { nav.artiste(a.id) }, modifier = Modifier.fillMaxWidth())
            }
            Onglet.TELECHARGEMENTS -> listeTelechargements(titresHorsLigne, lecture, mouvement)
            Onglet.TOUT -> Unit
        }
    }
        SnackbarHost(barre, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp)) { donnees ->
            Snackbar(
                donnees,
                shape = RoundedCornerShape(p.rayon.dp),
                containerColor = p.encre.compose,
                contentColor = p.base.compose,
                actionColor = p.base.compose,
            )
        }
    }
}

/**
 * Les titres aimés : cinq en aperçu sur « Tout », tous sur leur onglet, avec « Tout écouter ».
 * `retirer` : « Ne plus aimer » depuis le menu d'une ligne, avec annulation possible.
 */
private fun LazyListScope.titresAimes(
    aimes: Liste<Titre>,
    lecture: EtatLecteur,
    apercu: Boolean,
    onVoirTout: (() -> Unit)?,
    mouvement: Modifier,
    retirer: (Titre) -> Unit,
) {
    val titres = aimes.elements
    item(key = "aimes-entete") {
        Column(mouvement.padding(top = if (apercu) 28.dp else 0.dp)) {
            EnTeteSection("Titres aimés", titres?.let { "${it.size} titre${if (it.size > 1) "s" else ""}" }, onVoirTout = onVoirTout)
            val c = conteneur()
            if (!apercu && !titres.isNullOrEmpty()) {
                BoutonPrincipal("Tout écouter", { c.lecteur.lire(titres, 0, "Titres aimés") }, Modifier.padding(bottom = 12.dp))
            }
            when {
                aimes.erreur != null && titres == null -> Text(aimes.erreur, style = Texte.corps, color = LocalPalette.current.encreAttenuee.compose)
                titres == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Egaliseur(hauteur = 16.dp) }
                titres.isEmpty() -> EtatVide(R.drawable.lucide_heart, "Aucun titre aimé pour l'instant", "Touche le coeur d'un titre, dans le lecteur ou son menu, pour le retrouver ici.")
            }
        }
    }
    val affiches = titres.orEmpty().let { if (apercu) it.take(5) else it }
    itemsIndexed(affiches, key = { _, t -> "aime-${t.id}" }) { i, t ->
        val c = conteneur()
        val menus = LocalMenus.current
        LigneTitre(
            t, null, t.id == lecture.courant?.id, lecture.enLecture,
            onClick = { c.lecteur.lire(titres.orEmpty(), i, "Titres aimés") },
            // La ligne retirée se replie en fondu : animateItem suit la clé de chaque titre.
            modifier = Modifier.animateItem().entree(i).then(mouvement),
            onAppuiLong = { menus.titre(t, "Titres aimés", retirerAime = { retirer(t) }) },
        )
    }
}

/** Un onglet vide : ce qui manque, et comment le remplir. */
@Composable
private fun EtatVide(icone: Int, titre: String, detail: String) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icone(icone, description = null, teinte = p.encreAttenuee.compose, taille = 24.dp)
        Spacer(Modifier.height(10.dp))
        Text(titre, style = Texte.corpsFort, color = p.encre.compose, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detail, style = Texte.secondaire, color = p.encreAttenuee.compose, textAlign = TextAlign.Center)
    }
}

/** Une grille de deux (ou trois) colonnes, posée dans la liste. */
private fun LazyListScope.grille(
    cle: String,
    elements: List<Any>,
    erreur: String?,
    chargement: Boolean,
    mouvement: Modifier,
    colonnes: Int = 2,
    vide: String = "Rien ici pour l'instant.",
    vignette: @Composable (Any) -> Unit,
) {
    when {
        chargement -> item(key = "$cle-attente") { Box(mouvement) { SqueletteListe(4) } }
        elements.isEmpty() -> item(key = "$cle-vide") {
            Text(erreur ?: vide, style = Texte.corps, color = LocalPalette.current.encreAttenuee.compose, modifier = mouvement.padding(vertical = 16.dp))
        }
        else -> elements.chunked(colonnes).forEachIndexed { i, ligne ->
            item(key = "$cle-$i") {
                Row(mouvement.padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ligne.forEach { e -> Box(Modifier.weight(1f)) { vignette(e) } }
                    repeat(colonnes - ligne.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CartePlaylist(pl: PlaylistMienne, modifier: Modifier, onClick: () -> Unit) {
    CarteCollection(
        pl.title,
        "${pl.songs.size} titre${if (pl.songs.size > 1) "s" else ""} · ${if (pl.isPublic) "Publique" else "Privée"}",
        pl.coverUrl,
        onClick = onClick,
        modifier = modifier,
        badge = R.drawable.lucide_list_music,
        pastille = if (pl.songs.isEmpty()) null else ({ PastillePlaylist(pl.id, pl.title, pl.coverUrl) }),
    )
}

/** La tuile « Créer une playlist », en tête des playlists (CreatePlaylistTile.tsx). */
@Composable
private fun TuileCreer(modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.pressable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(p.rayon.dp))
                .border(BorderStroke(1.dp, p.bordure.compose), RoundedCornerShape(p.rayon.dp))
                .background(p.accent.compose.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.accent.compose), contentAlignment = Alignment.Center) {
                Icone(R.drawable.lucide_plus, description = null, teinte = p.base.compose, taille = 22.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Créer une playlist", style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose)
    }
}

/** Un compteur de la bibliothèque (LibraryStatCard.tsx) : il ouvre l'onglet correspondant. */
@Composable
private fun Compteur(icone: Int, libelle: String, nombre: Int?, teinte: Color, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier
            .clip(RoundedCornerShape(p.rayon.dp))
            .border(BorderStroke(1.dp, p.bordure.compose), RoundedCornerShape(p.rayon.dp))
            .background(p.surface.compose)
            .pressable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(teinte.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icone(icone, description = null, teinte = teinte, taille = 18.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(libelle, style = Texte.secondaire.copy(fontWeight = FontWeight.Medium), color = p.encre.compose, maxLines = 1)
            Text(nombre?.toString() ?: "…", style = Texte.titreSection, color = p.encre.compose)
        }
    }
}

@Composable
private fun Invitation(onConnexion: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(p.accent.compose.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icone(R.drawable.lucide_library, description = null, teinte = p.accent.compose, taille = 26.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text("Ma bibliothèque", style = Texte.titreSection, color = p.encre.compose)
        Spacer(Modifier.height(6.dp))
        Text(
            "Connecte-toi pour retrouver tes playlists, tes titres aimés, tes albums et les artistes que tu suis.",
            style = Texte.corps, color = p.encreAttenuee.compose, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        BoutonPrincipal("Se connecter", onConnexion, Modifier.width(200.dp))
    }
}
