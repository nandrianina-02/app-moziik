package com.moziik.app.ui.fiches

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.LienSocial
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.ouvrirLien

/** Un réseau de l'artiste, prêt à afficher : son nom, son pictogramme, une adresse ouvrable. */
data class ReseauArtiste(val nom: String, val icone: Int, val adresse: String)

/** Les noms du site (SocialLinksEditor, lib/socialPlatforms.ts). */
private val NOMS_RESEAUX = mapOf(
    "facebook" to "Facebook", "instagram" to "Instagram", "youtube" to "YouTube", "tiktok" to "TikTok",
    "x" to "X", "twitter" to "X", "linkedin" to "LinkedIn", "whatsapp" to "WhatsApp", "telegram" to "Telegram",
    "website" to "Site web",
)

/**
 * Les liens ouvrables, dans l'ordre de l'artiste, un par adresse. L'app n'a pas les
 * logos des marques : le site web prend le globe, TikTok la note (comme sur le site),
 * les autres un lien générique, toujours accompagné du nom du réseau.
 */
fun reseauxLisibles(liens: List<LienSocial>): List<ReseauArtiste> = liens.mapNotNull { lien ->
    val brut = lien.url.trim()
    val adresse = when {
        brut.startsWith("https://", ignoreCase = true) || brut.startsWith("http://", ignoreCase = true) -> brut
        // « instagram.com/nom » saisi sans protocole : on le complète plutôt que d'écarter le lien.
        brut.isNotEmpty() && ' ' !in brut && '.' in brut -> "https://$brut"
        else -> return@mapNotNull null
    }
    val cle = lien.platform.trim().lowercase()
    val nom = NOMS_RESEAUX[cle] ?: lien.platform.trim().replaceFirstChar(Char::uppercase).ifEmpty { "Lien" }
    val icone = when (cle) {
        "website" -> R.drawable.lucide_globe
        "tiktok" -> R.drawable.lucide_music_2
        else -> R.drawable.lucide_external_link
    }
    ReseauArtiste(nom, icone, adresse)
}.distinctBy { it.adresse }

/** Une rangée de liens bordés qui s'ouvrent dans le navigateur, défilable si elle déborde. */
@Composable
fun RangeeReseaux(reseaux: List<ReseauArtiste>, contenu: PaddingValues = PaddingValues(horizontal = 16.dp)) {
    val p = LocalPalette.current
    val contexte = LocalContext.current
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(contenu),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        reseaux.forEach { r ->
            Row(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .border(BorderStroke(1.dp, p.bordure.compose), CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Ouvrir ${r.nom}") { ouvrirLien(contexte, r.adresse, p.base.enArgb().toInt()) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icone(r.icone, description = null, teinte = p.encreAttenuee.compose, taille = 15.dp)
                Spacer(Modifier.width(8.dp))
                Text(r.nom, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose)
            }
        }
    }
}
