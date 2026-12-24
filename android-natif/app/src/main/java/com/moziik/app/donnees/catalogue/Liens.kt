package com.moziik.app.donnees.catalogue

import java.net.URLDecoder

/**
 * Où mène un lien venu des données du site (`linkHref`, `href`, `link`) :
 * ce sont des chemins du site, que l'app traduit vers ses propres écrans ou
 * vers une lecture (routeur interne, spécification K4).
 */
sealed interface Cible {
    data class DeTitre(val id: String) : Cible
    data class DAlbum(val id: String) : Cible
    /** `jeton` : le lien d'invitation d'une playlist collaborative (/playlist/<id>/rejoindre?jeton=…). */
    data class DePlaylist(val id: String, val jeton: String? = null) : Cible
    data class DArtiste(val id: String) : Cible
    /** Lancer la station d'un genre (vignettes de la page Radio). */
    data class DeGenre(val genre: String) : Cible
    data class DeRecherche(val terme: String) : Cible
    /** Tous les titres, filtrés ou non par genre (`/titres?genre=`). */
    data class Titres(val genre: String?) : Cible
    data class Classements(val type: String?, val periode: String?) : Cible
    data class Radio(val station: String?) : Cible
    data object Evenements : Cible
    data class DEvenement(val id: String) : Cible
    data class DeMembre(val username: String) : Cible
    data class DeBlend(val username: String) : Cible
    data object Amis : Cible
    /**
     * La messagerie : une conversation (`/messages?c=<id>`, forme des notifications de
     * message du site, ou `/messages/<id>`), ou la liste des conversations si `conversation` est null.
     */
    data class Messages(val conversation: String?) : Cible
    /** `#recommendations` : une section de l'accueil. */
    data class Ancre(val cle: String) : Cible
    data class Externe(val adresse: String) : Cible
    /** Une page que l'app n'a pas encore : le lien est ignoré plutôt que de mener à un écran vide. */
    data object Inconnue : Cible
}

private val OBJECT_ID = Regex("[0-9a-fA-F]{24}")

fun cibleDe(lien: String, site: String): Cible {
    val texte = lien.trim()
    if (texte.startsWith("#")) return texte.drop(1).takeIf { it.isNotEmpty() }?.let { Cible.Ancre(it) } ?: Cible.Inconnue
    val origine = site.trimEnd('/')
    val chemin = when {
        texte.startsWith(origine) -> texte.removePrefix(origine).ifEmpty { "/" }
        texte.startsWith("http://") || texte.startsWith("https://") -> return Cible.Externe(texte)
        texte.startsWith("/") -> texte
        else -> return Cible.Inconnue
    }
    val (route, requete) = chemin.substringBefore('#').let { it.substringBefore('?') to it.substringAfter('?', "") }
    // Un « % » isolé (« ?q=100% ») fait lever URLDecoder : la valeur est alors gardée telle quelle,
    // plutôt que de faire tomber l'écran qui suit le lien.
    val parametres = requete.split('&').filter { '=' in it }.associate {
        val brut = it.substringAfter('=')
        it.substringBefore('=') to (runCatching { URLDecoder.decode(brut, "UTF-8") }.getOrNull() ?: brut)
    }
    val segments = route.trim('/').split('/').filter { it.isNotEmpty() }
    val id = segments.getOrNull(1)?.takeIf { OBJECT_ID.matches(it) && segments.size == 2 }
    return when (segments.firstOrNull()) {
        "son" -> id?.let { Cible.DeTitre(it) }
        "album" -> id?.let { Cible.DAlbum(it) }
        "playlist" -> id?.let { Cible.DePlaylist(it) }
            ?: segments.getOrNull(1)?.takeIf { OBJECT_ID.matches(it) && segments.size == 3 && segments[2] == "rejoindre" }
                ?.let { Cible.DePlaylist(it, parametres["jeton"]?.takeIf { j -> j.isNotBlank() }) }
        // /artiste/gestion et les autres pages de l'espace artiste ne sont pas des fiches : l'identifiant est vérifié.
        "artiste" -> id?.let { Cible.DArtiste(it) }
        "titres" -> Cible.Titres(parametres["genre"]?.takeIf { it.isNotBlank() })
        "recherche" -> parametres["q"]?.takeIf { it.isNotBlank() }?.let { Cible.DeRecherche(it) }
        "classements" -> Cible.Classements(parametres["type"], parametres["period"])
        "radio" -> Cible.Radio(parametres["station"]?.takeIf { it.isNotBlank() })
        "evenements" -> if (segments.size == 1) Cible.Evenements else id?.let { Cible.DEvenement(it) }
        "membre" -> segments.getOrNull(1)?.takeIf { segments.size == 2 }?.let { Cible.DeMembre(it) }
        "blend" -> segments.getOrNull(1)?.takeIf { segments.size == 2 }?.let { Cible.DeBlend(it) }
        "amis" -> Cible.Amis.takeIf { segments.size == 1 }
        // Un identifiant de conversation illisible mène à la liste plutôt qu'à un écran vide.
        "messages" -> when (segments.size) {
            1 -> Cible.Messages(parametres["c"]?.takeIf { OBJECT_ID.matches(it) })
            else -> id?.let { Cible.Messages(it) }
        }
        else -> null
    } ?: Cible.Inconnue
}
