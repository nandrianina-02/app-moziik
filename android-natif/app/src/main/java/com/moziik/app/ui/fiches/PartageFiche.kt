package com.moziik.app.ui.fiches

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moziik.app.R
import com.moziik.app.donnees.messagerie.PartageEnvoye
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.lecteur.AlerteLecture
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.conteneur
import com.moziik.app.ui.menus.Feuille
import com.moziik.app.ui.menus.LocalMenus
import com.moziik.app.ui.partager

/**
 * Le bouton Partager d'une fiche (ShareModal du site). Il ouvre une feuille qui
 * propose d'abord l'envoi dans un message : il reste dans Moziik et arrive en carte
 * jouable. Le lien, confié aux autres applications du téléphone, vient ensuite.
 * Un bouton de plus dans la rangée d'actions ne tiendrait pas sur un téléphone étroit.
 *
 * `onLienPartage` : appelé quand le lien part (le compteur de partages d'un titre).
 */
@Composable
fun BoutonPartageFiche(partage: PartageEnvoye, chemin: String, titre: String, onLienPartage: () -> Unit = {}) {
    val c = conteneur()
    val p = LocalPalette.current
    val menus = LocalMenus.current
    val contexte = LocalContext.current
    var ouvert by remember { mutableStateOf(false) }
    BoutonFiche(R.drawable.lucide_share_2, null, onClick = { ouvert = true }, description = "Partager")
    if (ouvert) {
        Feuille({ ouvert = false }) {
            Text(
                "Partager « $titre »",
                style = Texte.titreSection, color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
            LignePartage(R.drawable.lucide_send_horizontal, "Envoyer dans un message", "À une personne ou à un groupe, en carte jouable.") {
                ouvert = false
                if (c.session.etat.value is EtatSession.Connecte) {
                    menus.envoyerDansUnMessage(partage)
                } else {
                    c.alertes.signaler(AlerteLecture.Message("Connecte-toi pour écrire aux autres membres."))
                }
            }
            LignePartage(R.drawable.lucide_share_2, "Partager le lien", "Par une autre application du téléphone.") {
                ouvert = false
                partager(contexte, chemin, titre)
                onLienPartage()
            }
        }
    }
}

@Composable
private fun LignePartage(icone: Int, libelle: String, detail: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icone(icone, description = null, teinte = p.encreAttenuee.compose, taille = 20.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(libelle, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose)
            Text(detail, style = Texte.secondaire, color = p.encreAttenuee.compose)
        }
    }
}
