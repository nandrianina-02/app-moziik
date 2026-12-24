package com.moziik.app.ui.fiches

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.Titre
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.instantIso
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Une ligne de crédit ; `artiste` : le nom mène à sa fiche. */
private data class LigneCredit(val libelle: String, val valeur: String, val artiste: String? = null, val enAttente: Boolean = false)

/**
 * Ce que la fiche sait du titre au-delà de l'en-tête (CreditsPanel et InfoPanel du
 * site) : seules les lignes renseignées, un titre sans crédit n'a pas de section.
 */
private fun lignesCredits(titre: Titre): List<LigneCredit> = buildList {
    titre.invites.forEach { invite ->
        val artiste = invite.artist ?: return@forEach
        // Un crédit pas encore accepté est dit tel quel, ni caché ni présenté comme acquis.
        add(LigneCredit("Featuring", artiste.stageName.orEmpty(), artiste = artiste.id, enAttente = !invite.confirmed))
    }
    titre.composer?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Composition", it.trim())) }
    titre.producer?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Production", it.trim())) }
    titre.musicalKey?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Tonalité", it.trim())) }
    titre.bpm?.takeIf { it > 0 }?.let { add(LigneCredit("Tempo", "${it.roundToInt()} BPM")) }
    titre.language?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Langue", it.trim().replaceFirstChar(Char::uppercase))) }
    instantIso(titre.releaseDate)?.let { add(LigneCredit("Sortie", SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(it))) }
    titre.isrc?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Code ISRC", it.trim())) }
    titre.copyright?.takeIf { it.isNotBlank() }?.let { add(LigneCredit("Droits", it.trim())) }
}

/** Vrai si la fiche a au moins un crédit à montrer. */
fun aDesCredits(titre: Titre): Boolean = lignesCredits(titre).isNotEmpty()

/** Les crédits en liste à filets : le rôle à gauche, la personne ou la valeur à droite. */
@Composable
fun CreditsTitre(titre: Titre, onArtiste: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val lignes = lignesCredits(titre)
    Column(modifier.fillMaxWidth()) {
        lignes.forEachIndexed { i, ligne ->
            if (i > 0) HorizontalDivider(color = p.bordure.compose)
            val artiste = ligne.artiste
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (artiste != null) Modifier.clickable(role = Role.Button, onClickLabel = "Voir l'artiste") { onArtiste(artiste) } else Modifier)
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ligne.libelle, style = Texte.secondaire, color = p.encreAttenuee.compose, modifier = Modifier.width(104.dp))
                Text(
                    ligne.valeur,
                    style = Texte.corps.copy(fontWeight = if (artiste != null) FontWeight.Medium else FontWeight.Normal),
                    color = p.encre.compose,
                    modifier = Modifier.weight(1f),
                )
                if (ligne.enAttente) {
                    Spacer(Modifier.width(8.dp))
                    Text("En attente", style = Texte.secondaire, color = p.encreAttenuee.compose)
                }
                if (artiste != null) {
                    Spacer(Modifier.width(6.dp))
                    Icone(R.drawable.lucide_chevron_right, description = null, teinte = p.encreAttenuee.compose, taille = 16.dp)
                }
            }
        }
    }
}
