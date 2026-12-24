package com.moziik.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavController
import com.moziik.app.BuildConfig
import com.moziik.app.donnees.catalogue.Cible

/** Les fiches, empilées sur l'onglet d'où on les ouvre : Retour ramène à la liste de départ. */
object Fiches {
    const val ALBUM = "album/{id}"
    const val ARTISTE = "artiste/{id}"
    const val PLAYLIST = "playlist/{id}?jeton={jeton}"
    const val SELECTION = "selection/{cle}"
    const val TITRE = "titre/{id}"
    const val CLASSEMENTS = "classements?type={type}&periode={periode}"
    const val RADIO = "radio?station={station}"
    const val TITRES = "titres?genre={genre}"
    const val EVENEMENTS = "evenements"
    const val CONVERSATION = "conversation/{id}"
    const val EVENEMENT = "evenement/{id}"
    const val NOTIFICATIONS = "notifications"
    const val PARAMETRES = "parametres"
    const val BLIND_TEST = "blind-test"
    const val MEMBRE = "membre/{username}"
    const val AMIS = "amis"
    const val BLEND = "blend/{username}"
}

/**
 * Ouvrir une fiche depuis n'importe quel écran, y compris le lecteur plein
 * écran, qui se ferme alors : il couvrait la fiche qu'on vient de demander.
 */
class Navigation(
    private val controleur: NavController,
    private val onRechercher: (String) -> Unit,
    private val onAvantNavigation: () -> Unit,
    /** L'onglet Messages : c'est un onglet, pas une fiche, seule la coquille sait y mener. */
    private val onMessages: () -> Unit,
) {
    fun album(id: String) = aller("album/$id")
    fun artiste(id: String) = aller("artiste/$id")
    fun playlist(id: String, jeton: String? = null) = aller(if (jeton == null) "playlist/$id" else "playlist/$id?jeton=${Uri.encode(jeton)}")
    fun selection(cle: String) = aller("selection/$cle")
    fun titre(id: String) = aller("titre/$id")
    fun classements(type: String? = null, periode: String? = null) =
        aller("classements?type=${Uri.encode(type.orEmpty())}&periode=${Uri.encode(periode.orEmpty())}")
    fun radio(station: String? = null) = aller("radio?station=${Uri.encode(station.orEmpty())}")
    fun titres(genre: String? = null) = aller("titres?genre=${Uri.encode(genre.orEmpty())}")
    fun evenements() = aller("evenements")
    fun conversation(id: String) = aller("conversation/$id")
    fun evenement(id: String) = aller("evenement/$id")
    fun notifications() = aller("notifications")
    fun parametres() = aller("parametres")
    fun blindTest() = aller("blind-test")
    fun membre(username: String) = aller("membre/${Uri.encode(username)}")
    fun amis() = aller("amis")
    fun blend(username: String) = aller("blend/${Uri.encode(username)}")
    /** L'écran Abonnement de l'onglet Compte : là où mène une fonction réservée à Premium. */
    fun abonnement() = aller("compte/abonnement")
    fun messages() {
        onAvantNavigation()
        onMessages()
    }
    fun rechercher(terme: String) {
        onAvantNavigation()
        onRechercher(terme)
    }

    /** Suit un lien du site vers un écran de l'app ; faux si ce lien ne mène pas à un écran. */
    fun suivre(cible: Cible): Boolean {
        when (cible) {
            is Cible.DAlbum -> album(cible.id)
            is Cible.DArtiste -> artiste(cible.id)
            is Cible.DePlaylist -> playlist(cible.id, cible.jeton)
            is Cible.DeTitre -> titre(cible.id)
            is Cible.DeRecherche -> rechercher(cible.terme)
            is Cible.Titres -> titres(cible.genre)
            is Cible.Classements -> classements(cible.type, cible.periode)
            is Cible.Radio -> radio(cible.station)
            Cible.Evenements -> evenements()
            is Cible.DEvenement -> evenement(cible.id)
            is Cible.DeMembre -> membre(cible.username)
            is Cible.DeBlend -> blend(cible.username)
            Cible.Amis -> amis()
            is Cible.Messages -> cible.conversation?.let { conversation(it) } ?: messages()
            else -> return false
        }
        return true
    }

    /*
     * `launchSingleTop` ne compare que le gabarit de la route : un album
     * ouvert depuis un autre album prenait sa place, et Retour sautait la
     * fiche d'où l'on venait. On ne réutilise donc la fiche du dessus que si
     * c'est exactement la même (deux appuis rapides) ; toute autre s'empile.
     */
    private fun aller(route: String) {
        onAvantNavigation()
        if (routeActuelle() == normaliser(route)) return
        controleur.navigate(route)
    }

    /** La route concrète de l'écran du dessus, gabarit rempli par ses arguments. */
    private fun routeActuelle(): String? {
        val entree = controleur.currentBackStackEntry ?: return null
        val gabarit = entree.destination.route ?: return null
        val arguments = entree.arguments
        return normaliser(PARAMETRE.replace(gabarit) { m -> arguments?.getString(m.groupValues[1]).orEmpty() })
    }
}

private val PARAMETRE = Regex("\\{([^}]+)\\}")

/** Décodée, sans les paramètres facultatifs vides : « playlist/x?jeton= » vaut « playlist/x ». */
private fun normaliser(route: String): String {
    val decodee = Uri.decode(route)
    val chemin = decodee.substringBefore('?')
    val requete = decodee.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.endsWith("=") }.sorted()
    return if (requete.isEmpty()) chemin else "$chemin?${requete.joinToString("&")}"
}

val LocalNavigation = staticCompositionLocalOf<Navigation> { error("Navigation absente : l'écran doit être dans la coquille.") }

@Composable
fun navigation(): Navigation = LocalNavigation.current

/**
 * Partage par la feuille du système. L'adresse est celle du site, pour
 * garder l'aperçu (titre, pochette) dans les messageries (D10).
 *
 * Sous /app/ : un lien partagé depuis l'application ouvre l'application
 * chez qui l'a (lien vérifié, voir le manifeste), et le site chez les
 * autres, qui le redirige vers la page. Un lien partagé depuis le site,
 * sans /app/, reste au site.
 */
const val PREFIXE_LIEN_APP = "app/"

fun lienPartage(chemin: String): String = "${BuildConfig.SITE}$PREFIXE_LIEN_APP$chemin"

fun partager(contexte: Context, chemin: String, titre: String) {
    val texte = "$titre\n${lienPartage(chemin)}"
    val envoi = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texte)
    runCatching { contexte.startActivity(Intent.createChooser(envoi, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
