package com.moziik.app.ui.lecteur

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moziik.app.R
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Mouvement
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.BoutonPrincipal
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.LienTexte

/** Les marques dont la surcouche arrête les apps en arrière-plan, et où trouver le réglage qui l'en empêche. */
private enum class Marque(val nom: String, val reperes: List<String>, val conseil: String) {
    XIAOMI(
        "Xiaomi, Redmi, Poco",
        listOf("xiaomi", "redmi", "poco"),
        "Réglages de l'app Moziik : Économiseur de batterie sur « Aucune restriction », et Démarrage automatique activé. " +
            "Dans les apps récentes, verrouille aussi Moziik (appui long sur sa carte).",
    ),
    HUAWEI(
        "Huawei, Honor",
        listOf("huawei", "honor"),
        "Batterie, puis Lancement d'applications : Moziik en gestion manuelle, les trois interrupteurs activés.",
    ),
    SAMSUNG(
        "Samsung",
        listOf("samsung"),
        "Réglages de l'app Moziik, Batterie : « Non restreinte ». Vérifie aussi que Moziik n'est pas dans les applications en veille " +
            "(Batterie, Limites d'utilisation en arrière-plan).",
    ),
    OPPO(
        "Oppo, Realme, OnePlus",
        listOf("oppo", "realme", "oneplus"),
        "Réglages de l'app Moziik, Utilisation de la batterie : autorise l'activité en arrière-plan et le démarrage automatique.",
    ),
    VIVO(
        "Vivo, iQOO",
        listOf("vivo", "iqoo"),
        "Batterie, Consommation élevée en arrière-plan : autorise Moziik.",
    ),
    AUTRE(
        "Autres téléphones",
        emptyList(),
        "Réglages de l'app Moziik, Batterie : « Non restreinte » ou « Aucune restriction ».",
    ),
    ;

    companion object {
        /** La marque du téléphone, d'après le fabricant et la marque déclarés par Android. */
        fun actuelle(): Marque {
            val declare = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
            return entries.firstOrNull { m -> m.reperes.any { it in declare } } ?: AUTRE
        }
    }
}

/**
 * Android 6 et plus : l'app échappe-t-elle à l'optimisation de la batterie ?
 * Avant Android 6, cette optimisation n'existe pas : rien ne limite la lecture.
 */
private fun exclueDeLOptimisation(contexte: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val energie = contexte.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return energie.isIgnoringBatteryOptimizations(contexte.packageName)
}

/**
 * La rubrique « Lecture en arrière-plan » des réglages de lecture. La lecture
 * tourne dans un service de premier plan, ce qui suffit sur Android tel que
 * Google le livre ; plusieurs surcouches de fabricant arrêtent pourtant les apps
 * en arrière-plan au bout de quelques minutes. La rubrique dit où en est Moziik,
 * propose de la retirer de l'optimisation de la batterie, et indique le réglage
 * propre à chaque marque, que les apps ne peuvent pas ouvrir directement.
 */
@Composable
fun ReglageArrierePlan() {
    val contexte = LocalContext.current
    val p = LocalPalette.current
    var exclue by remember { mutableStateOf(exclueDeLOptimisation(contexte)) }
    // Au retour des réglages d'Android, l'état est relu : il a pu changer, ou non.
    val reglages = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exclue = exclueDeLOptimisation(contexte)
    }
    val paquet = Uri.parse("package:${contexte.packageName}")
    val ouvrir: (List<Intent>) -> Unit = { intentions ->
        // Certaines surcouches n'ont pas la fenêtre de demande : on passe au réglage suivant qui existe.
        intentions.firstOrNull { runCatching { reglages.launch(it) }.isSuccess }
    }
    val detailsApp = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, paquet)
    val marque = remember { Marque.actuelle() }

    Column(Modifier.fillMaxWidth()) {
        Text("Lecture en arrière-plan", style = Texte.titreSection, color = p.encre.compose, modifier = Modifier.padding(top = 20.dp))
        Text(
            "La musique continue écran éteint et app fermée. Certains téléphones arrêtent pourtant les apps en arrière-plan pour " +
                "économiser la batterie : la lecture se coupe alors au bout de quelques minutes.",
            style = Texte.secondaire,
            color = p.encreAttenuee.compose,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(12.dp))

        // L'état change au retour des réglages d'Android : un fondu bref le montre.
        Crossfade(exclue, animationSpec = tween(Mouvement.VOILE, easing = Mouvement.standard), label = "optimisation") { libre ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icone(
                    if (libre) R.drawable.lucide_circle_check else R.drawable.lucide_circle_alert,
                    description = null,
                    teinte = if (libre) p.accent.compose else p.alerte.compose,
                    taille = 18.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (libre) "Moziik n'est pas limitée par l'économie de batterie d'Android." else "Moziik est soumise à l'économie de batterie d'Android.",
                    style = Texte.corps.copy(fontWeight = FontWeight.Medium),
                    color = p.encre.compose,
                )
            }
        }
        if (!exclue && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Spacer(Modifier.height(10.dp))
            BoutonPrincipal("Ne plus limiter Moziik", onClick = {
                ouvrir(
                    listOf(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, paquet),
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                        detailsApp,
                    ),
                )
            })
        }
        LienTexte("Ouvrir les réglages de l'app Moziik", onClick = { ouvrir(listOf(detailsApp)) }, modifier = Modifier.padding(top = 8.dp))

        // Le réglage du fabricant compte autant que celui d'Android : celui de ce téléphone d'abord.
        Text(
            "Selon la marque",
            style = Texte.corps.copy(fontWeight = FontWeight.SemiBold),
            color = p.encre.compose,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        val ordre = listOf(marque) + Marque.entries.filter { it != marque }
        ordre.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = p.bordure.compose)
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Text(
                    if (m == marque && m != Marque.AUTRE) "${m.nom} · ce téléphone" else m.nom,
                    style = Texte.corps.copy(fontWeight = FontWeight.Medium),
                    color = if (m == marque && m != Marque.AUTRE) p.accent.compose else p.encre.compose,
                )
                Text(m.conseil, style = Texte.secondaire, color = p.encreAttenuee.compose, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Text(
            "Les noms des menus varient selon la version du téléphone.",
            style = Texte.secondaire,
            color = p.encreAttenuee.compose,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
