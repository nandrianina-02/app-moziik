package com.moziik.app.ui.coquille

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Mouvement
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose

/**
 * La pastille de compteur d'un onglet (messages non lus). Elle apparaît en
 * grossissant et s'efface en rétrécissant ; quand le nombre change, le
 * chiffre glisse vers le haut s'il monte (un message vient d'arriver), vers
 * le bas s'il baisse (une conversation lue). Rien ne bouge à l'ouverture de
 * l'app : un compteur déjà là s'affiche tel quel.
 *
 * `description` : ce que lit un lecteur d'écran pour ce nombre.
 */
@Composable
internal fun PastilleCompteur(compteur: Int, description: (Int) -> String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    // Dernière valeur non nulle : la pastille qui s'efface garde son chiffre au lieu d'afficher 0.
    val dernier = remember { intArrayOf(compteur) }
    if (compteur > 0) dernier[0] = compteur
    val entree = tween<Float>(Mouvement.VOILE, easing = Mouvement.sortieDouce)
    val sortie = tween<Float>(Mouvement.BREF, easing = FastOutLinearInEasing)
    AnimatedVisibility(
        visible = compteur > 0,
        modifier = modifier,
        enter = scaleIn(entree) + fadeIn(entree),
        exit = scaleOut(sortie) + fadeOut(sortie),
    ) {
        AnimatedContent(
            targetState = dernier[0],
            transitionSpec = {
                val monte = targetState > initialState
                // Le nouveau chiffre arrive du côté où va le compte ; l'ancien part de l'autre.
                val arrivee = slideInVertically(tween(Mouvement.VOILE, easing = Mouvement.sortieDouce)) { h -> if (monte) h else -h } +
                    fadeIn(tween(Mouvement.VOILE))
                val depart = slideOutVertically(tween(Mouvement.BREF, easing = FastOutLinearInEasing)) { h -> if (monte) -h else h } +
                    fadeOut(tween(Mouvement.BREF))
                (arrivee togetherWith depart).using(SizeTransform(clip = true))
            },
            modifier = Modifier
                .clip(CircleShape)
                .background(p.accent.compose)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            label = "compteur",
        ) { n ->
            Text(
                if (n > 99) "99+" else "$n",
                style = Texte.pastille,
                color = p.base.compose,
                modifier = Modifier.semantics { contentDescription = description(n) },
            )
        }
    }
}
