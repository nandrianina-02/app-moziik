package com.moziik.app.ui.coquille

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moziik.app.theme.Mouvement
import com.moziik.app.ui.composants.Icone
import kotlin.math.PI
import kotlin.math.sin

/**
 * L'icône d'un onglet de la barre du bas ou de la barre latérale. Sa teinte
 * suit l'onglet actif (fondu de couleur, posé par la barre) ; quand on la
 * touche, elle fait un geste qui dit sa destination : l'accueil se soulève,
 * la loupe s'incline, la bibliothèque et le compte grossissent un instant,
 * la bulle des messages enfle en montant. Les icônes Lucide du projet n'ont
 * pas de version pleine pour ces onglets : la forme ne change pas, seuls le
 * geste et la teinte bougent.
 *
 * Le geste ne se joue qu'au toucher ([touchers] augmente), jamais à
 * l'ouverture de l'app, au retour de la barre après le clavier ni quand
 * l'onglet s'allume par une navigation (lien, notification). Il suit
 * l'échelle d'animation du système : coupée, l'icône ne bouge pas.
 */
@Composable
internal fun IconeOnglet(destination: Destination, touchers: Int, teinte: Color, taille: Dp = 22.dp) {
    val geste = remember(destination) { GesteOnglet.de(destination) }
    // 1 : au repos. Le geste va de 0 à 1 ; la valeur n'est lue qu'au dessin (graphicsLayer).
    val avancement = remember { Animatable(1f) }
    // Tableau et non état : savoir si l'effet a déjà tourné ne doit pas recomposer.
    val premier = remember { booleanArrayOf(true) }
    LaunchedEffect(touchers) {
        if (premier[0]) {
            premier[0] = false
            return@LaunchedEffect
        }
        avancement.snapTo(0f)
        avancement.animateTo(1f, tween(geste.duree, easing = LinearEasing))
    }
    Icone(
        dessin = destination.icone,
        description = null,
        teinte = teinte,
        taille = taille,
        modifier = Modifier.graphicsLayer {
            val t = avancement.value
            // Cloche : 0 aux deux bouts, 1 au milieu ; le geste part du repos et y revient, sans dépasser.
            val cloche = sin(PI.toFloat() * t)
            when (geste) {
                GesteOnglet.SOULEVEMENT -> {
                    translationY = -3.dp.toPx() * cloche
                    val s = 1f + 0.04f * cloche
                    scaleX = s
                    scaleY = s
                }
                GesteOnglet.INCLINAISON -> {
                    // Seule rotation de l'interface, exception voulue par le propriétaire : la loupe
                    // penche à gauche puis un peu à droite et se repose, une oscillation amortie de
                    // 12 degrés au plus en 400 ms, sans rebond ni tour complet.
                    rotationZ = -12f * sin(2f * PI.toFloat() * t) * (1f - t)
                }
                GesteOnglet.GROSSISSEMENT -> {
                    val s = 1f + 0.12f * cloche
                    scaleX = s
                    scaleY = s
                }
                GesteOnglet.BULLE -> {
                    val s = 1f + 0.14f * cloche
                    scaleX = s
                    scaleY = s
                    translationY = -3.dp.toPx() * cloche
                }
            }
        },
    )
}

private enum class GesteOnglet(val duree: Int) {
    SOULEVEMENT(Mouvement.GESTE),
    INCLINAISON(400),
    GROSSISSEMENT(Mouvement.GESTE),
    BULLE(Mouvement.GESTE),
    ;

    companion object {
        fun de(destination: Destination) = when (destination) {
            Destination.ACCUEIL -> SOULEVEMENT
            Destination.RECHERCHE -> INCLINAISON
            Destination.MA_ZONE -> GROSSISSEMENT
            Destination.MESSAGES -> BULLE
            Destination.COMPTE -> GROSSISSEMENT
        }
    }
}
