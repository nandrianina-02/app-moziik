package com.moziik.app.ui.accueil

import com.moziik.app.ui.selections.RangeeSelections
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.moziik.app.ui.coquille.Destination
import com.moziik.app.ui.coquille.RetoucheOnglet
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.moziik.app.ui.fiches.changementFiltre
import com.moziik.app.ui.fiches.rememberChangementFiltre
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moziik.app.BuildConfig
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.CartePourToi
import com.moziik.app.donnees.catalogue.Cible
import com.moziik.app.donnees.catalogue.Diapo
import com.moziik.app.donnees.catalogue.Section
import com.moziik.app.donnees.catalogue.Titre
import com.moziik.app.donnees.catalogue.cibleDe
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.lecteur.EtatLecteur
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.Lancement
import com.moziik.app.ui.composants.BoutonPrincipal
import com.moziik.app.ui.composants.CarteArtiste
import com.moziik.app.ui.composants.CarteCollection
import com.moziik.app.ui.composants.CarteTitre
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.EnTeteSection
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.LigneTitre
import com.moziik.app.ui.composants.Pochette
import com.moziik.app.ui.composants.apparitionUneFois
import com.moziik.app.ui.composants.pressable
import com.moziik.app.ui.conteneur
import com.moziik.app.ui.menus.LocalMenus
import com.moziik.app.ui.navigation
import com.moziik.app.ui.ouvrirLien
import com.moziik.app.ui.rememberLancement
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import com.moziik.app.donnees.catalogue.SectionsAuto
import androidx.compose.ui.platform.LocalConfiguration
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.moziik.app.ui.composants.LogoMoziik
import com.moziik.app.ui.composants.LienTexte
import com.moziik.app.ui.horsligne.PastilleAlbum
import com.moziik.app.ui.horsligne.PastillePlaylist
import com.moziik.app.ui.composants.SqueletteAccueil

/** Sous-titres des sections, repris de components/home/sectionMeta.ts. */
private val SOUS_TITRES = mapOf(
    "recently_played" to "Reprenez là où vous vous êtes arrêté",
    "new_releases" to "Les derniers titres ajoutés",
    "recommendations" to "Sélectionnés d'après vos écoutes",
    "genres" to "Choisissez une ambiance",
    "playlists" to "Les playlists les plus écoutées",
    "albums" to "À découvrir en ce moment",
)

private val LIBELLE_SOURCE = mapOf(
    "pinned" to "À la une",
    "new_release" to "Nouvelle sortie",
    "popular" to "Le plus populaire",
    "playlist" to "Playlist tendance",
    "event" to "Évènement à venir",
)

/** Avance automatique de la bannière : assez lente pour laisser lire (HeroCarousel.tsx). */
private const val DELAI_DIAPO_MS = 7_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EcranAccueil() {
    val c = conteneur()
    val modele: ModeleAccueil = viewModel { ModeleAccueil(c.catalogue, c.session) }
    val etat by modele.etat.collectAsStateWithLifecycle()
    val lecture by c.lecteur.etat.collectAsStateWithLifecycle()
    val session by c.session.etat.collectAsStateWithLifecycle()
    val lancement = rememberLancement()
    val contexte = LocalContext.current
    val p = LocalPalette.current
    val vus = com.moziik.app.ui.composants.rememberVus()
    var filtre by rememberSaveable { mutableStateOf(FiltreAccueil.TOUT) }
    val prenom = (session as? EtatSession.Connecte)?.utilisateur?.name?.trim()?.split(Regex("\\s+"))?.firstOrNull()
    val nav = navigation()
    val menus = LocalMenus.current

    // Un lien des données du site : une fiche, une lecture, la recherche, ou une page externe.
    val suivre: (String, String) -> Unit = { cle, lien ->
        val cible = cibleDe(lien, BuildConfig.SITE)
        if (!nav.suivre(cible)) {
            when (cible) {
                is Cible.Ancre -> etat.sections.filterIsInstance<Section.Titres>().firstOrNull { it.cle == cible.cle }
                    ?.let { lancement.titres(it.titres, 0, it.titre) }
                is Cible.Externe -> ouvrirLien(contexte, cible.adresse, p.base.enArgb().toInt())
                Cible.Inconnue -> Unit
                else -> lancement.cible(cle, cible)
            }
        }
    }

    // Changer de filtre fait se poser le contenu en fondu (comme Finday) ; l'en-tête et l'accès rapide, qui
    // ne dépendent pas du filtre, restent immobiles.
    val changement = rememberChangementFiltre(filtre)
    val rafraichissement = rememberPullToRefreshState()
    val liste = rememberLazyListState()
    RetoucheOnglet(Destination.ACCUEIL) { liste.animateScrollToItem(0) }
    PullToRefreshBox(
        isRefreshing = etat.chargement && !etat.vide,
        onRefresh = modele::charger,
        state = rafraichissement,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            IndicateurActualisation(rafraichissement, actif = etat.chargement && !etat.vide, modifier = Modifier.align(Alignment.TopCenter))
        },
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = liste, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) {
            item(key = "entete") { EnTeteSalutation(prenom, filtre) { filtre = it } }
            if (etat.reprise) {
                item(key = "reprise") { MentionReprise() }
            }
            when {
                etat.vide && etat.chargement -> item(key = "attente") {
                    SqueletteAccueil(Modifier.padding(top = 8.dp))
                }
                etat.vide && etat.erreur != null -> item(key = "erreur") { ErreurAccueil(etat.erreur.orEmpty(), modele::charger) }
            }
            if (!etat.vide) {
                item(key = "acces-rapide") {
                    val secours = etat.sections.filterIsInstance<Section.Titres>().let { t -> (t.firstOrNull { it.cle == "top_tracks" } ?: t.firstOrNull { it.cle == "new_releases" })?.titres.orEmpty() }
                    GrilleAccesRapide(secours, lancement, Modifier.padding(bottom = 8.dp).apparitionUneFois("acces-rapide", 0, vus))
                }
            }
            if (filtre == FiltreAccueil.TOUT && etat.diapos.isNotEmpty()) {
                item(key = "banniere") {
                    Banniere(
                        diapos = etat.diapos,
                        nouveautes = etat.sections.filterIsInstance<Section.Titres>().firstOrNull { it.cle == "new_releases" }?.titres.orEmpty(),
                        lancement = lancement,
                        suivre = suivre,
                        modifier = Modifier.changementFiltre(changement).apparitionUneFois("banniere", 0, vus),
                    )
                }
            }
            if (!etat.vide) {
                // Mix du jour, Découvertes de la semaine, Radar des sorties : composés par le site.
                if (filtre == FiltreAccueil.TOUT || filtre == FiltreAccueil.PLAYLISTS) {
                    item(key = "selections") { RangeeSelections(Modifier.changementFiltre(changement).padding(top = 28.dp).apparitionUneFois("selections", 2, vus)) }
                }
            }
            // La clé d'une section ne dépend pas de sa place : les sections composées par l'app arrivent
            // après celles du site et s'intercalent, ce qui décalait les rangs ; chaque section décalée
            // était alors prise pour une nouvelle et rejouait son entrée. Une clé qui revient (plusieurs
            // collections) est numérotée dans l'ordre de ses apparitions.
            val occurrences = HashMap<String, Int>()
            val affichees = SectionsAuto.entrelacer(etat.sections, etat.auto)
                .map { s ->
                    val n = (occurrences[s.cle] ?: 0) + 1
                    occurrences[s.cle] = n
                    "${s.cle}-$n" to s
                }
                .filter { (_, s) -> filtre.garde(s) }
            affichees.forEachIndexed { rang, (cle, section) ->
                item(key = "section-$cle") {
                    // Une colonne : l'en-tête et le contenu d'une section se suivent (une boîte les superposait).
                    Column(Modifier.changementFiltre(changement).padding(top = 32.dp).apparitionUneFois("section-$cle", minOf(rang + 2, 6), vus)) {
                        BlocSection(section, lecture, lancement, suivre)
                    }
                }
            }
        }
    }
}

/**
 * L'indicateur du tirer-pour-actualiser : le logo Moziik dans une pastille, qui descend avec le
 * doigt puis s'écrit en boucle le temps du rechargement, à la place de la roue générique de
 * Material (le chargement de l'app est partout le logo animé).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IndicateurActualisation(etat: PullToRefreshState, actif: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val tire = etat.distanceFraction
    if (!actif && tire <= 0f) return
    Box(
        modifier
            .padding(top = 12.dp)
            .graphicsLayer {
                val f = if (actif) 1f else tire.coerceIn(0f, 1f)
                alpha = f
                translationY = (f - 1f) * 32.dp.toPx()
            }
            .clip(CircleShape)
            .background(p.surface.compose)
            .border(BorderStroke(1.dp, p.bordure.compose), CircleShape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        LogoMoziik(hauteur = 14.dp, boucle = actif)
    }
}

@Composable
private fun MentionReprise() {
    val p = LocalPalette.current
    val transition = rememberInfiniteTransition(label = "reprise")
    val opacite by transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "point")
    Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).alpha(opacite).clip(CircleShape).background(p.accent.compose))
        Spacer(Modifier.width(8.dp))
        Text("Affichage de votre dernière visite — mise à jour en cours…", style = Texte.secondaire, color = p.encreAttenuee.compose)
    }
}

@Composable
private fun ErreurAccueil(message: String, onReessayer: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icone(R.drawable.lucide_circle_alert, description = null, teinte = p.encreAttenuee.compose, taille = 32.dp)
        Spacer(Modifier.height(12.dp))
        Text("Impossible de charger la page d'accueil.", style = Texte.titreSection, color = p.encre.compose)
        Spacer(Modifier.height(6.dp))
        Text(message, style = Texte.corps, color = p.encreAttenuee.compose)
        Spacer(Modifier.height(20.dp))
        BoutonPrincipal("Réessayer", onReessayer, Modifier.width(180.dp))
        // Sans réseau, la musique déjà sur le téléphone reste à portée (6.4).
        val c = conteneur()
        val telecharges by c.horsLigne.telechargements.titres.collectAsStateWithLifecycle()
        if (telecharges.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LienTexte("Écouter mes téléchargements (${telecharges.size})", {
                c.lecteur.lire(telecharges.map(c.horsLigne.telechargements::versTitre), 0, "Téléchargements")
            })
        }
        // Le réseau revenu, l'accueil se recharge seul ; une panne du site, elle, attend « Réessayer ».
        LaunchedEffect(Unit) {
            c.horsLigne.horsReseau.drop(1).collect { if (!it) onReessayer() }
        }
    }
}

private fun dateEvenement(iso: String?): String? = iso?.let {
    runCatching {
        val lecture = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(lecture.parse(it.take(19))!!)
    }.getOrNull()
}

/**
 * La bannière défilante (HeroCarousel.tsx) : musique et évènements mêlés,
 * dans l'ordre de l'administration. L'avance automatique s'arrête dès que
 * le doigt la touche, et ne reprend pas.
 */
@Composable
private fun Banniere(diapos: List<Diapo>, nouveautes: List<Titre>, lancement: Lancement, suivre: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val pages = rememberPagerState { diapos.size }
    val glisse by pages.interactionSource.collectIsDraggedAsState()
    var auto by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(glisse) { if (glisse) auto = false }
    LaunchedEffect(auto, diapos.size) {
        while (auto && diapos.size > 1) {
            delay(DELAI_DIAPO_MS)
            if (auto) pages.animateScrollToPage((pages.currentPage + 1) % diapos.size)
        }
    }
    val forme = RoundedCornerShape(p.rayon.dp)
    Box(modifier.fillMaxWidth().height(340.dp).clip(forme).border(BorderStroke(1.dp, p.bordure.compose), forme)) {
        HorizontalPager(pages, Modifier.fillMaxSize(), key = { it }) { i ->
            DiapoBanniere(diapos[i], nouveautes, lancement, suivre)
        }
        if (diapos.size > 1) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(diapos.size) { i ->
                    val active = i == pages.currentPage
                    Box(
                        Modifier
                            .height(6.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (active) 1f else 0.45f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun DiapoBanniere(diapo: Diapo, nouveautes: List<Titre>, lancement: Lancement, suivre: (String, String) -> Unit) {
    val p = LocalPalette.current
    val evenement = diapo.event
    val (titre, sousTitre, image) = when {
        diapo.song != null -> Triple(diapo.song.title, diapo.song.artist?.stageName, diapo.song.coverUrl)
        diapo.album != null -> Triple(diapo.album.title, diapo.album.artist?.stageName, diapo.album.coverUrl)
        diapo.artist != null -> Triple(diapo.artist.stageName, null, diapo.artist.coverUrl)
        diapo.playlist != null -> Triple(diapo.playlist.title, null, diapo.playlist.coverUrl)
        evenement != null -> Triple(evenement.title, listOfNotNull(evenement.location, dateEvenement(evenement.date)).joinToString(" · ").ifEmpty { null }, evenement.coverUrl)
        diapo.custom != null -> Triple(diapo.custom.title, diapo.custom.subtitle, diapo.custom.coverUrl)
        else -> Triple("", null, null)
    }
    val nav = navigation()
    val menus = LocalMenus.current
    // La clé de lancement de cette diapositive : seule celle qu'on a touchée montre le chargement.
    val cleAction = when {
        diapo.song != null -> null
        diapo.album != null -> "diapo-${diapo.album.id}"
        diapo.artist != null -> "diapo-${diapo.artist.id}"
        diapo.playlist != null -> "diapo-${diapo.playlist.id}"
        diapo.custom != null -> "diapo-${diapo.custom.href}"
        else -> null
    }
    val fiche: (() -> Unit)? = when {
        diapo.song != null -> ({ nav.titre(diapo.song.id) })
        diapo.album != null -> ({ nav.album(diapo.album.id) })
        diapo.artist != null -> ({ nav.artiste(diapo.artist.id) })
        diapo.playlist != null -> ({ nav.playlist(diapo.playlist.id) })
        else -> null
    }
    val action: (() -> Unit)? = when {
        diapo.song != null -> {
            val position = nouveautes.indexOfFirst { it.id == diapo.song.id }
            ({ if (position >= 0) lancement.titres(nouveautes, position, "Accueil") else lancement.titres(listOf(diapo.song), 0, "Accueil") })
        }
        diapo.album != null -> ({ lancement.cible("diapo-${diapo.album.id}", Cible.DAlbum(diapo.album.id)) })
        diapo.artist != null -> ({ lancement.cible("diapo-${diapo.artist.id}", Cible.DArtiste(diapo.artist.id)) })
        diapo.playlist != null -> ({ lancement.cible("diapo-${diapo.playlist.id}", Cible.DePlaylist(diapo.playlist.id)) })
        diapo.custom != null -> cibleDe(diapo.custom.href, BuildConfig.SITE).takeIf { it != Cible.Inconnue }?.let { { suivre("diapo-${diapo.custom.href}", diapo.custom.href) } }
        evenement != null -> ({ nav.evenement(evenement.id) })
        else -> null
    }
    Box(Modifier.fillMaxSize()) {
        Pochette(image, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.2f), 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.9f)),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
            LIBELLE_SOURCE[diapo.source]?.let {
                Text(
                    it,
                    style = Texte.secondaire.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(12.dp))
            }
            Text(titre, style = Texte.titreFiche, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sousTitre != null) {
                Spacer(Modifier.height(4.dp))
                Text(sousTitre, style = Texte.corps, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (action != null) {
                Spacer(Modifier.height(16.dp))
                val chargement = cleAction != null && lancement.enCours == cleAction
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(p.accent.compose)
                        .pressable(onClick = action)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (chargement) {
                        Egaliseur(hauteur = 14.dp, libelle = "Chargement", couleur = p.base.compose)
                    } else {
                        Icone(if (evenement != null) R.drawable.lucide_calendar_days else R.drawable.lucide_play_plein, description = null, teinte = p.base.compose, taille = 14.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            evenement != null -> "Voir l'évènement"
                            diapo.custom != null -> "Découvrir"
                            else -> "Écouter maintenant"
                        },
                        style = Texte.corpsFort, color = p.base.compose,
                    )
                }
                if (fiche != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Voir la fiche",
                        style = Texte.corpsFort,
                        color = Color.White,
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)), CircleShape)
                            .pressable(onClick = fiche)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * « Ma bande son » (CarteBandeSon.tsx) : la compilation de la personne,
 * lancée d'un geste depuis la station. Un visiteur a une sélection
 * générique : on change le texte, pas le bouton.
 */
@Composable
internal fun CarteBandeSon(prenom: String?, avatar: String?, lancement: Lancement, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val connecte = prenom != null
    val chargement = lancement.enCours == "station"
    Box(modifier.padding(top = if (connecte) 60.dp else 24.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(p.rayon.dp))
                .background(p.accent.compose)
                .padding(start = 20.dp, end = 20.dp, top = if (connecte) 44.dp else 24.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Ma bande son", style = Texte.titreSection.copy(fontSize = 20.sp), color = p.base.compose)
                Spacer(Modifier.height(4.dp))
                Text(
                    (if (prenom.isNullOrEmpty()) "" else "Bonjour $prenom ! ") +
                        if (connecte) "Voici une compilation créée pour toi." else "Une sélection pour découvrir le catalogue.",
                    style = Texte.corps,
                    color = p.base.compose.copy(alpha = 0.9f),
                )
            }
            Spacer(Modifier.width(16.dp))
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .border(BorderStroke(2.dp, p.base.compose), CircleShape)
                    .pressable { lancement.station() }
                    .semantics { contentDescription = "Écouter ma bande son" },
                contentAlignment = Alignment.Center,
            ) {
                if (chargement) {
                    Egaliseur(hauteur = 20.dp, libelle = "Chargement", couleur = p.base.compose)
                } else {
                    Icone(R.drawable.lucide_headphones, description = null, teinte = p.base.compose, taille = 30.dp)
                    Box(Modifier.size(26.dp).clip(CircleShape).background(p.base.compose), contentAlignment = Alignment.Center) {
                        Icone(R.drawable.lucide_play_plein, description = null, teinte = p.accent.compose, taille = 12.dp, modifier = Modifier.padding(start = 2.dp))
                    }
                }
            }
        }
        if (connecte) {
            // La photo en débord : elle personnalise la carte au premier coup d'œil.
            Box(
                Modifier
                    .offset(x = 20.dp, y = (-36).dp)
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(p.base.compose)
                    .padding(4.dp),
            ) {
                if (avatar != null) {
                    Pochette(avatar, Modifier.fillMaxSize(), CircleShape)
                } else {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(p.surface.compose), contentAlignment = Alignment.Center) {
                        Text(prenom.orEmpty().take(1).uppercase().ifEmpty { "?" }, style = Texte.titreSection, color = p.encreAttenuee.compose)
                    }
                }
            }
        }
    }
}

@Composable
private fun BlocSection(section: Section, lecture: EtatLecteur, lancement: Lancement, suivre: (String, String) -> Unit) {
    val p = LocalPalette.current
    val nav = navigation()
    val menus = LocalMenus.current
    val enCours = lecture.courant?.id
    when (section) {
        is Section.PourToi -> {
            EnTeteSection(section.titre)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(section.cartes, key = { it.id }) { carte -> CartePourToiVue(carte) { suivre("pour-toi-${carte.id}", carte.linkHref) } }
            }
        }
        is Section.Titres -> if (section.cle == "top_tracks") {
            // Le palmarès en classement numéroté, comme la colonne latérale du site.
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(p.rayon.dp))
                    .border(BorderStroke(1.dp, p.bordure.compose), RoundedCornerShape(p.rayon.dp))
                    .background(p.surface.compose)
                    .padding(12.dp),
            ) {
                EnTeteSection(section.titre, icone = R.drawable.lucide_trending_up, onVoirTout = { nav.classements() })
                section.titres.forEachIndexed { i, titre ->
                    LigneTitre(
                        titre, i + 1, titre.id == enCours, lecture.enLecture,
                        onClick = { lancement.titres(section.titres, i, section.titre) },
                        onAppuiLong = { menus.titre(titre) },
                    )
                }
            }
        } else {
            val voirTout: (() -> Unit)? = when {
                section.voirTout != null -> ({ nav.suivre(section.voirTout) })
                section.cle == "recently_played" -> null
                else -> ({ nav.titres() })
            }
            EnTeteSection(section.titre, SOUS_TITRES[section.cle], onVoirTout = voirTout)
            if (section.liste) {
                ListeParTrois(section, lecture, lancement)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(section.titres, key = { _, t -> t.id }) { i, titre ->
                        CarteTitre(
                            titre, titre.id == enCours, lecture.enLecture,
                            onClick = { lancement.titres(section.titres, i, section.titre) },
                            modifier = Modifier.width(150.dp),
                            onAppuiLong = { menus.titre(titre) },
                        )
                    }
                }
            }
        }
        is Section.Genres -> {
            EnTeteSection(section.titre, SOUS_TITRES[section.cle])
            TuilesGenres(section)
        }
        is Section.Albums -> {
            EnTeteSection(
                section.titre, SOUS_TITRES[section.cle],
                onVoirTout = section.voirTout?.let { v -> { nav.suivre(v); Unit } } ?: if (section.cle.startsWith("auto-")) null else ({ nav.classements("albums") }),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(section.albums, key = { it.id }) { album ->
                    CarteCollection(
                        album.title, album.artist?.stageName, album.coverUrl,
                        onClick = { nav.album(album.id) },
                        modifier = Modifier.width(150.dp),
                        verifie = album.artist?.verified == true,
                        badge = if (album.type == "podcast") R.drawable.lucide_podcast else R.drawable.lucide_disc_3,
                        pastille = { PastilleAlbum(album.id, album.title, album.coverUrl) },
                    )
                }
            }
        }
        is Section.Playlists -> {
            EnTeteSection(section.titre, SOUS_TITRES[section.cle])
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(section.playlists, key = { it.id }) { playlist ->
                    CarteCollection(
                        playlist.title, playlist.songsCount?.let { "$it titre${if (it > 1) "s" else ""}" }, playlist.coverUrl,
                        onClick = { nav.playlist(playlist.id) },
                        modifier = Modifier.width(150.dp),
                        badge = R.drawable.lucide_list_music,
                        pastille = { PastillePlaylist(playlist.id, playlist.title, playlist.coverUrl) },
                    )
                }
            }
        }
        is Section.Artistes -> {
            EnTeteSection(section.titre)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(if (section.grands) 20.dp else 16.dp)) {
                items(section.artistes, key = { it.id }) { artiste ->
                    CarteArtiste(
                        artiste.stageName, artiste.coverUrl, artiste.verified,
                        artiste.followersCount?.let { "$it abonné${if (it > 1) "s" else ""}" },
                        onClick = { nav.artiste(artiste.id) },
                        modifier = Modifier.width(if (section.grands) 150.dp else 96.dp),
                    )
                }
            }
        }
        is Section.Evenements -> {
            EnTeteSection(section.titre, icone = R.drawable.lucide_calendar_days, onVoirTout = { nav.evenements() })
            section.evenements.forEach { e ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(p.rayon.dp))
                        .border(BorderStroke(1.dp, p.bordure.compose), RoundedCornerShape(p.rayon.dp))
                        .background(p.surface.compose)
                        .pressable { nav.evenement(e.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pochette(e.coverUrl, Modifier.size(44.dp), RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        dateEvenement(e.date)?.let { Text(it, style = Texte.secondaire, color = p.encreAttenuee.compose) }
                    }
                }
            }
        }
        is Section.Collection -> {
            EnTeteSection(section.titre)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(section.elements, key = { it.href }) { e ->
                    val cle = "collection-${e.href}"
                    CarteCollection(
                        e.title, null, e.coverUrl,
                        onClick = { suivre(cle, e.href) },
                        modifier = Modifier.width(140.dp),
                        chargement = lancement.enCours == cle,
                    )
                }
            }
        }
    }
}

/**
 * Une section en lignes, groupées par trois en colonnes qui défilent de
 * côté : plus de titres sous les yeux qu'en cartes, sans allonger la page.
 * Chaque colonne laisse dépasser la suivante, pour dire qu'il y en a
 * d'autres.
 */
@Composable
private fun ListeParTrois(section: Section.Titres, lecture: EtatLecteur, lancement: Lancement) {
    val menus = LocalMenus.current
    val largeur = (LocalConfiguration.current.screenWidthDp * 0.86f).dp
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(section.titres.chunked(3), key = { i, _ -> "${section.cle}-$i" }) { colonne, trois ->
            Column(Modifier.width(largeur)) {
                trois.forEachIndexed { i, titre ->
                    LigneTitre(
                        titre, null, titre.id == lecture.courant?.id, lecture.enLecture,
                        onClick = { lancement.titres(section.titres, colonne * 3 + i, section.titre) },
                        onAppuiLong = { menus.titre(titre) },
                        avecDuree = false,
                    )
                }
            }
        }
    }
}

/** Les cartes « Pour vous » (ForYouCarousel.tsx) : image, voile sombre pour la lecture du texte, bouton de lecture. */
@Composable
private fun CartePourToiVue(carte: CartePourToi, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.width(256.dp).height(176.dp).clip(RoundedCornerShape(p.rayon.dp)).pressable(onClick = onClick)) {
        if (carte.coverUrl != null) {
            Pochette(carte.coverUrl, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.3f), Color.Black.copy(alpha = 0.85f)))))
        } else {
            Box(Modifier.fillMaxSize().background(p.surface.compose))
        }
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(carte.title, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = if (carte.coverUrl != null) Color.White else p.encre.compose)
                carte.badge?.let { Text(it, style = Texte.titreFiche.copy(fontSize = 30.sp, lineHeight = 34.sp), color = if (carte.coverUrl != null) Color.White else p.encre.compose) }
            }
            carte.subtitle?.let {
                Text(
                    it, style = Texte.secondaire, color = if (carte.coverUrl != null) Color.White.copy(alpha = 0.8f) else p.encreAttenuee.compose,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.8f),
                )
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(12.dp).size(36.dp).clip(CircleShape).background(p.encre.compose),
            contentAlignment = Alignment.Center,
        ) {
            Icone(R.drawable.lucide_play_plein, description = null, teinte = p.base.compose, taille = 14.dp, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

/**
 * Les couleurs des tuiles de genre du site (GenreTiles.tsx), attribuées par
 * position : des visuels décoratifs avec du texte blanc, lisibles en clair
 * comme en sombre.
 */
private val DEGRADES_GENRE = listOf(
    Color(0xFFF43F5E) to Color(0xFFDB2777),
    Color(0xFF0EA5E9) to Color(0xFF2563EB),
    Color(0xFFF59E0B) to Color(0xFFEA580C),
    Color(0xFF6366F1) to Color(0xFF7C3AED),
    Color(0xFF10B981) to Color(0xFF0D9488),
    Color(0xFFD946EF) to Color(0xFF9333EA),
    Color(0xFF06B6D4) to Color(0xFF0284C7),
    Color(0xFF84CC16) to Color(0xFF059669),
)

/** Une tuile ouvre les titres du genre, comme sur le site (GenreTiles.tsx). */
@Composable
private fun TuilesGenres(section: Section.Genres) {
    val p = LocalPalette.current
    val nav = navigation()
    val menus = LocalMenus.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        section.genres.chunked(2).forEachIndexed { ligne, paire ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                paire.forEachIndexed { colonne, g ->
                    val (debut, fin) = DEGRADES_GENRE[(ligne * 2 + colonne) % DEGRADES_GENRE.size]
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(16f / 10f)
                            .clip(RoundedCornerShape(p.rayon.dp))
                            .background(Brush.linearGradient(listOf(debut, fin)))
                            .pressable(role = Role.Button) { nav.titres(g.genre) }
                            .padding(14.dp),
                    ) {
                        Icone(
                            R.drawable.lucide_music_2, description = null, teinte = Color.White.copy(alpha = 0.15f), taille = 72.dp,
                            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 22.dp, y = 26.dp),
                        )
                        Text(g.genre, style = Texte.marque.copy(fontSize = 14.sp), color = Color.White, modifier = Modifier.align(Alignment.TopStart))
                        Text(
                            "${g.count} titre${if (g.count > 1) "s" else ""}",
                            style = Texte.secondaire.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.align(Alignment.BottomStart),
                        )
                    }
                }
                if (paire.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
