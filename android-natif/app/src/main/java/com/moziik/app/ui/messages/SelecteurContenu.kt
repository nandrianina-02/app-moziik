package com.moziik.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moziik.app.R
import com.moziik.app.donnees.messagerie.Partage
import com.moziik.app.donnees.reseau.ErreurApi
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.ChampTexte
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.Pochette
import com.moziik.app.ui.composants.Puce
import com.moziik.app.ui.fiches.changementFiltre
import com.moziik.app.ui.fiches.rememberChangementFiltre
import com.moziik.app.ui.menus.Feuille
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Les familles partageables, dans l'ordre du site (TYPES_PARTAGE de lib/messagerie.ts). */
internal val TYPES_PARTAGE = listOf("song", "album", "podcast", "playlist", "artist", "event", "radio")

/** LIBELLES_PARTAGE du site. */
internal val LIBELLES_PARTAGE = mapOf(
    "song" to "Titre", "album" to "Album", "podcast" to "Podcast", "playlist" to "Playlist",
    "artist" to "Artiste", "event" to "Évènement", "radio" to "Radio",
)

/** Les filtres du sélecteur, au pluriel : ce sont des rayons, pas un contenu. */
private val FILTRES = mapOf(
    "song" to "Titres", "album" to "Albums", "podcast" to "Podcasts", "playlist" to "Playlists",
    "artist" to "Artistes", "event" to "Évènements", "radio" to "Radios",
)

/** ICONES_PARTAGE du site, avec les pictogrammes que l'app a déjà. */
internal fun iconePartage(type: String): Int = when (type) {
    "album" -> R.drawable.lucide_disc_3
    "podcast" -> R.drawable.lucide_podcast
    "playlist" -> R.drawable.lucide_list_music
    "artist" -> R.drawable.lucide_mic_vocal
    "event" -> R.drawable.lucide_calendar_days
    "radio" -> R.drawable.lucide_radio
    else -> R.drawable.lucide_music_2
}

/** Attente après la dernière frappe avant de chercher, comme sur le site. */
private const val ATTENTE_RECHERCHE_MS = 300L

/**
 * La vignette d'un contenu partagé : sa pochette, ronde pour un artiste ; sans image (une
 * radio, un évènement sans affiche), le pictogramme de sa famille plutôt qu'une note de
 * musique qui laisserait croire à un titre.
 */
@Composable
internal fun VignettePartage(partage: Partage, taille: Dp, surAccent: Boolean = false) {
    val p = LocalPalette.current
    val forme = if (partage.type == "artist") CircleShape else RoundedCornerShape(8.dp)
    if (partage.imageUrl.isNullOrBlank()) {
        Box(
            Modifier.size(taille).clip(forme).background(if (surAccent) Color.White.copy(alpha = 0.15f) else p.surface.compose),
            contentAlignment = Alignment.Center,
        ) {
            Icone(iconePartage(partage.type), description = null, teinte = if (surAccent) Color.White else p.encreAttenuee.compose, taille = taille * 0.42f)
        }
    } else {
        Pochette(partage.imageUrl, Modifier.size(taille), forme)
    }
}

/**
 * Choisir un contenu du catalogue à joindre à un message (SelecteurContenu.tsx).
 * La recherche porte sur toutes les familles à la fois : qui tape « Mandigny » ne
 * sait pas si c'est un album ou un titre. Les filtres ne font que restreindre
 * après coup. Sans recherche, les nouveautés de chaque famille : un sélecteur vide
 * laisserait croire que rien n'est partageable.
 */
@Composable
fun SelecteurContenu(onChoisir: (Partage) -> Unit, onFermer: () -> Unit) {
    val c = com.moziik.app.ui.conteneur()
    val p = LocalPalette.current
    var terme by rememberSaveable { mutableStateOf("") }
    var famille by rememberSaveable { mutableStateOf<String?>(null) }
    var resultats by remember { mutableStateOf<List<Partage>?>(null) }
    // Ce que représentent les résultats affichés : le fondu joue quand ils changent, pas à la frappe.
    var affiches by remember { mutableStateOf<String?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var chargement by remember { mutableStateOf(true) }
    // Relancé à chaque changement : la requête précédente est annulée, une réponse lente
    // ne peut donc pas écraser celle de la dernière saisie.
    LaunchedEffect(terme, famille) {
        if (terme.isNotBlank()) delay(ATTENTE_RECHERCHE_MS)
        chargement = true
        try {
            resultats = c.messagerie.partageables(terme, famille)
            affiches = "${famille.orEmpty()}|${terme.trim()}"
            erreur = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Un site qui n'a pas encore la route répond 404 : on le dit simplement.
            erreur = if (e is ErreurApi && e.statut == 404) "Le partage de contenus n'est pas encore disponible." else messageErreur(e)
        }
        chargement = false
    }
    val changement = rememberChangementFiltre(affiches)

    Feuille(onFermer) {
        Text("Partager un contenu", style = Texte.titreSection, color = p.encre.compose, modifier = Modifier.padding(horizontal = 20.dp))
        ChampTexte(
            terme, { terme = it.take(80) }, "Rechercher dans le catalogue", R.drawable.lucide_search,
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            indication = "Titre, album, artiste, évènement…",
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Puce("Tout", famille == null) { famille = null }
            TYPES_PARTAGE.forEach { t -> Puce(FILTRES.getValue(t), famille == t) { famille = t } }
        }
        Spacer(Modifier.size(8.dp))
        val liste = resultats
        when {
            liste == null && erreur == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Egaliseur(hauteur = 18.dp) }
            erreur != null && liste.isNullOrEmpty() -> Text(erreur.orEmpty(), style = Texte.corps, color = p.encreAttenuee.compose, modifier = Modifier.padding(20.dp))
            liste.isNullOrEmpty() -> Text(
                if (terme.isBlank()) "Rien à partager pour le moment." else "Rien ne correspond à « ${terme.trim()} ».",
                style = Texte.corps, color = p.encreAttenuee.compose, modifier = Modifier.padding(20.dp),
            )
            else -> {
                // Groupés par famille, dans l'ordre du site.
                val groupes = TYPES_PARTAGE.mapNotNull { t -> liste.orEmpty().filter { it.type == t }.takeIf { it.isNotEmpty() }?.let { t to it } }
                LazyColumn(Modifier.heightIn(max = 460.dp).changementFiltre(changement)) {
                    groupes.forEach { (type, contenus) ->
                        item(key = "famille-$type") {
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(FILTRES.getValue(type), style = Texte.secondaire.copy(fontWeight = FontWeight.SemiBold), color = p.encreAttenuee.compose, modifier = Modifier.weight(1f))
                                // Une nouvelle recherche part : l'ancienne liste reste lisible, l'attente se voit ici.
                                if (chargement && type == groupes.first().first) Egaliseur(hauteur = 10.dp)
                            }
                        }
                        items(contenus, key = { "${it.type}-${it.refId}" }) { contenu -> LigneContenu(contenu) { onChoisir(contenu) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun LigneContenu(contenu: Partage, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Joindre au message", onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VignettePartage(contenu, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(contenu.titre, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
            contenu.sousTitre?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Texte.secondaire, color = p.encreAttenuee.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
