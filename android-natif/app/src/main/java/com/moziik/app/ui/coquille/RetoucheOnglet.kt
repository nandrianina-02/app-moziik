package com.moziik.app.ui.coquille

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

/**
 * Les onglets retouchés alors qu'ils montrent déjà leur page de départ : un
 * événement par toucher, que la page de l'onglet suit pour remonter sa liste
 * en haut, comme toute barre d'onglets. Hors de la coquille (aperçus), le
 * flux est vide et rien ne se passe.
 */
val LocalRetoucheOnglet = staticCompositionLocalOf<SharedFlow<Destination>> { MutableSharedFlow() }

/** Le flux émis par la coquille : un tampon d'un élément, pour qu'un toucher ne bloque jamais l'appelant. */
internal fun fluxRetoucheOnglet() = MutableSharedFlow<Destination>(extraBufferCapacity = 1)

/**
 * Appelle `remonter` chaque fois que l'onglet `onglet` est retouché sur sa
 * page de départ. `remonter` est une fonction de suspension : un
 * `animateScrollToItem(0)` ou `animateScrollTo(0)` s'y joue en entier, et un
 * nouveau toucher pendant la course la reprend.
 */
@Composable
fun RetoucheOnglet(onglet: Destination, remonter: suspend () -> Unit) {
    val flux = LocalRetoucheOnglet.current
    val action by rememberUpdatedState(remonter)
    LaunchedEffect(flux, onglet) {
        flux.filter { it == onglet }.collectLatest { action() }
    }
}
