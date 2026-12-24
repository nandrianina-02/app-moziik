@file:OptIn(ExperimentalFoundationApi::class)

package com.moziik.app.ui.compte

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moziik.app.BuildConfig
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.Cible
import com.moziik.app.donnees.catalogue.cibleDe
import com.moziik.app.donnees.compte.Compte
import com.moziik.app.donnees.compte.EntreeActivite
import com.moziik.app.donnees.reseau.ErreurApi
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.LienTexte
import com.moziik.app.ui.composants.Pochette
import com.moziik.app.ui.composants.Puce
import com.moziik.app.ui.composants.SqueletteListe
import com.moziik.app.ui.composants.apparitionUneFois
import com.moziik.app.ui.composants.entree
import com.moziik.app.ui.composants.heure
import com.moziik.app.ui.composants.instantIso
import com.moziik.app.ui.composants.pressable
import com.moziik.app.ui.composants.rememberVus
import com.moziik.app.ui.conteneur
import com.moziik.app.ui.fiches.BarreCollante
import com.moziik.app.ui.fiches.changementFiltre
import com.moziik.app.ui.fiches.rememberChangementFiltre
import com.moziik.app.ui.navigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Les filtres du site (FILTRES_ACTIVITE de lib/activite.ts), dans le même ordre ; null : tout. */
private val FILTRES: List<Pair<String?, String>> = listOf(
    null to "Tout",
    "ecoute" to "Écoutes",
    "commentaire" to "Commentaires",
    "playlist" to "Playlists",
    "publication" to "Publications",
    "evenement" to "Évènements",
    "abonnement" to "Abonnement",
    "connexion" to "Connexions",
    "support" to "Support",
)

/** Le pictogramme d'une entrée par nature, au plus près de ceux du site parmi les icônes de l'app. */
private fun iconeDe(type: String): Int = when (type) {
    "ecoute" -> R.drawable.lucide_headphones
    "commentaire" -> R.drawable.lucide_message_circle
    "playlist" -> R.drawable.lucide_list_music
    "publication" -> R.drawable.lucide_music_2
    "evenement" -> R.drawable.lucide_calendar_days
    "abonnement" -> R.drawable.lucide_crown
    "connexion" -> R.drawable.lucide_smartphone
    "support" -> R.drawable.lucide_messages_square
    else -> R.drawable.lucide_history
}

data class EtatActivite(
    /** Le filtre choisi ; null : tout. */
    val filtre: String? = null,
    /** Les entrées affichées ; null tant que rien n'est arrivé, ou après un échec. */
    val entrees: List<EntreeActivite>? = null,
    /** Le filtre des entrées affichées, qui peut retarder sur `filtre` pendant un chargement. */
    val filtreAffiche: String? = null,
    val encore: Boolean = false,
    val chargement: Boolean = true,
    val suite: Boolean = false,
    val erreur: String? = null,
    /** La page suivante a échoué : on ne la redemande qu'à la demande, pas à chaque défilement. */
    val erreurSuite: Boolean = false,
)

/**
 * L'historique d'activité (page /compte/activite du site). La pagination suit
 * un curseur de date, la date de la dernière entrée reçue, comme sur le site :
 * le fil mêle plusieurs sources, et une écoute ajoutée pendant la lecture
 * décalerait une numérotation de pages.
 */
class ModeleActivite(private val compte: Compte) : ViewModel() {
    private val _etat = MutableStateFlow(EtatActivite())
    val etat: StateFlow<EtatActivite> = _etat.asStateFlow()

    /** Le chargement en cours : changer deux fois de filtre vite ne laisse pas la réponse la plus lente gagner. */
    private var travail: Job? = null

    init {
        charger()
    }

    fun choisir(filtre: String?) {
        val e = _etat.value
        if (filtre == e.filtre && e.erreur == null) return
        _etat.update { it.copy(filtre = filtre) }
        charger()
    }

    fun charger() {
        travail?.cancel()
        val filtre = _etat.value.filtre
        _etat.update { it.copy(chargement = true, suite = false, erreur = null, erreurSuite = false) }
        travail = viewModelScope.launch {
            try {
                val page = compte.activite(null, filtre)
                _etat.update { it.copy(entrees = page.entrees.uniques(), filtreAffiche = filtre, encore = page.encore, chargement = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Pas d'anciennes entrées sous un autre filtre que celui des pastilles : l'erreur prend la place.
                _etat.update { it.copy(entrees = null, chargement = false, erreur = messageActivite(e)) }
            }
        }
    }

    /** La page plus ancienne ; `relance` : la personne a touché Réessayer après un échec. */
    fun suite(relance: Boolean = false) {
        val e = _etat.value
        val entrees = e.entrees ?: return
        if (!e.encore || e.suite || e.chargement || (e.erreurSuite && !relance)) return
        val avant = entrees.lastOrNull()?.at?.takeIf { it.isNotBlank() } ?: return
        val filtre = e.filtreAffiche
        _etat.update { it.copy(suite = true, erreurSuite = false) }
        travail = viewModelScope.launch {
            try {
                val page = compte.activite(avant, filtre)
                _etat.update { it.copy(entrees = (it.entrees.orEmpty() + page.entrees).uniques(), encore = page.encore, suite = false) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                _etat.update { it.copy(suite = false, erreurSuite = true) }
            }
        }
    }
}

/** Une entrée par nature et identifiant : la liste s'en sert de clé, un doublon la ferait tomber. */
private fun List<EntreeActivite>.uniques() = distinctBy { "${it.type}-${it.id}-${it.at}" }

/** Un site qui ne connaît pas encore l'historique répond 404 : on le dit sans erreur technique. */
private fun messageActivite(e: Throwable): String =
    if (e is ErreurApi && e.statut == 404 && e.code == null) "L'historique d'activité n'est pas encore disponible." else messageErreur(e)

/** « Aujourd'hui », « Hier », sinon le jour en toutes lettres, l'année seulement si ce n'est pas celle-ci (libelleJourActivite du site). */
private fun jourDe(iso: String, maintenant: Calendar): String {
    val date = instantIso(iso) ?: return "Date inconnue"
    val jour = Calendar.getInstance().apply { time = date }
    val hier = (maintenant.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun memeJour(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return when {
        memeJour(jour, maintenant) -> "Aujourd'hui"
        memeJour(jour, hier) -> "Hier"
        else -> {
            val motif = if (jour.get(Calendar.YEAR) == maintenant.get(Calendar.YEAR)) "EEEE d MMMM" else "EEEE d MMMM yyyy"
            SimpleDateFormat(motif, Locale.FRANCE).format(date).replaceFirstChar { it.titlecase(Locale.FRANCE) }
        }
    }
}

/**
 * Ce que le compte a fait sur Moziik, du plus récent au plus ancien : groupé
 * par jour, filtrable par nature, complété en bas de liste. Une entrée dont le
 * contenu existe encore ouvre sa fiche.
 */
@Composable
fun EcranActivite(onRetour: () -> Unit) {
    val c = conteneur()
    val p = LocalPalette.current
    val nav = navigation()
    val modele: ModeleActivite = viewModel { ModeleActivite(c.compte) }
    val etat by modele.etat.collectAsStateWithLifecycle()
    val vus = rememberVus()
    val liste = rememberLazyListState()
    val entrees = etat.entrees
    // Clé non nulle seulement quand un contenu est là : « Tout » a la sienne, pour que le fondu joue aussi en y revenant.
    val changement = rememberChangementFiltre(if (entrees != null) etat.filtreAffiche ?: "tout" else null)
    val groupes = remember(entrees) {
        val maintenant = Calendar.getInstance()
        entrees.orEmpty().withIndex().groupBy { jourDe(it.value.at, maintenant) }.toList()
    }

    // Près du bas : la page plus ancienne, une seule demande à la fois.
    val presDuBas by remember {
        derivedStateOf {
            val dernier = liste.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            dernier >= liste.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(presDuBas, etat.encore, entrees?.size) {
        if (presDuBas) modele.suite()
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste, contentPadding = PaddingValues(bottom = 32.dp)) {
        stickyHeader(key = "retour") { BarreCollante(onRetour, "Activité", liste) }
        item(key = "titre") {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp).apparitionUneFois("titre", 0, vus)) {
                Text("Historique d'activité", style = Texte.titreFiche, color = p.encre.compose)
                Text(
                    "Ce que ton compte a fait sur Moziik, du plus récent au plus ancien.",
                    style = Texte.secondaire, color = p.encreAttenuee.compose, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        // Les pastilles restent sous la barre : on change de nature sans remonter en haut du fil.
        stickyHeader(key = "filtres") {
            LazyRow(
                Modifier.fillMaxWidth().background(p.base.compose).padding(top = 14.dp, bottom = 10.dp).apparitionUneFois("filtres", 1, vus),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(FILTRES, key = { it.first ?: "tout" }) { (cle, libelle) ->
                    Puce(libelle, etat.filtre == cle) { modele.choisir(cle) }
                }
            }
        }
        val erreur = etat.erreur
        when {
            entrees == null && erreur != null -> item(key = "erreur") {
                Vide(R.drawable.lucide_circle_alert, erreur, null) {
                    LienTexte("Réessayer", modele::charger, Modifier.padding(top = 10.dp))
                }
            }
            entrees == null -> item(key = "attente") {
                SqueletteListe(6, Modifier.padding(top = 8.dp), cote = 44.dp)
            }
            entrees.isEmpty() -> item(key = "vide") {
                Vide(
                    R.drawable.lucide_history,
                    if (etat.filtreAffiche == null) "Aucune activité enregistrée pour l'instant." else "Rien de ce type dans ton historique.",
                    "Écoute un titre, crée une playlist ou laisse un commentaire : tout apparaîtra ici.",
                    Modifier.changementFiltre(changement),
                )
            }
            else -> {
                // Un autre filtre est demandé : le fil affiché reste en place jusqu'à la réponse, qui entre en fondu.
                if (etat.chargement) {
                    item(key = "rechargement") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Egaliseur(hauteur = 14.dp) }
                    }
                }
                groupes.forEach { (jour, lignes) ->
                    item(key = "jour-$jour") {
                        Text(
                            jour,
                            style = Texte.secondaire.copy(fontWeight = FontWeight.SemiBold),
                            color = p.encreAttenuee.compose,
                            modifier = Modifier.changementFiltre(changement).padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
                        )
                    }
                    items(lignes, key = { (_, e) -> "${e.type}-${e.id}-${e.at}" }) { (rang, e) ->
                        // La cascade n'accompagne que la première page ; un changement de filtre fait entrer
                        // tout le fil d'un même fondu, plutôt que ligne par ligne.
                        val mouvement = if (changement.aChange) Modifier.changementFiltre(changement) else Modifier.entree(rang).changementFiltre(changement)
                        LigneActivite(e, mouvement) { cible -> nav.suivre(cible) }
                    }
                }
                item(key = "pied") {
                    Box(Modifier.fillMaxWidth().padding(top = 20.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.Center) {
                        when {
                            etat.suite -> Egaliseur(hauteur = 16.dp, libelle = "Chargement")
                            etat.erreurSuite -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("La suite de l'historique n'a pas pu être chargée.", style = Texte.secondaire, color = p.encreAttenuee.compose, textAlign = TextAlign.Center)
                                LienTexte("Réessayer", { modele.suite(relance = true) }, Modifier.padding(top = 4.dp))
                            }
                            !etat.encore -> Text("C'est le début de ton historique.", style = Texte.secondaire, color = p.encreAttenuee.compose)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Une ligne du fil : la pochette quand il y en a une, marquée de la nature,
 * sinon la nature seule ; le titre, la précision, l'heure. Le contenu disparu
 * depuis (titre supprimé) laisse sa ligne, sans lien.
 */
@Composable
private fun LigneActivite(e: EntreeActivite, modifier: Modifier, onOuvrir: (Cible) -> Unit) {
    val p = LocalPalette.current
    // Seuls les liens vers un écran de l'app rendent la ligne touchable ; une page que l'app n'a pas ne mène nulle part.
    val cible = remember(e.href) {
        e.href?.let { cibleDe(it, BuildConfig.SITE) }
            ?.takeIf { it !is Cible.Inconnue && it !is Cible.Externe && it !is Cible.Ancre && it !is Cible.DeGenre }
    }
    Row(
        modifier
            .fillMaxWidth()
            .then(if (cible != null) Modifier.pressable { onOuvrir(cible) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp)) {
            if (e.coverUrl != null) {
                Pochette(e.coverUrl, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 4.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(p.surface.compose)
                        .border(BorderStroke(2.dp, p.base.compose), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icone(iconeDe(e.type), description = null, teinte = p.accent.compose, taille = 11.dp)
                }
            } else {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(p.accent.compose.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icone(iconeDe(e.type), description = null, teinte = p.accent.compose, taille = 18.dp)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.titre.ifBlank { "Activité" }, style = Texte.corps, color = p.encre.compose, maxLines = 2, overflow = TextOverflow.Ellipsis)
            e.detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Texte.secondaire, color = p.encreAttenuee.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(heure(e.at), style = Texte.secondaire, color = p.encreAttenuee.compose)
    }
}

@Composable
private fun Vide(icone: Int, texte: String, detail: String?, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(p.accent.compose.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icone(icone, description = null, teinte = p.accent.compose, taille = 24.dp)
        }
        Spacer(Modifier.height(14.dp))
        Text(texte, style = Texte.corps, color = p.encre.compose, textAlign = TextAlign.Center)
        if (detail != null) {
            Text(detail, style = Texte.secondaire, color = p.encreAttenuee.compose, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
        action()
    }
}
