package com.moziik.app.donnees.catalogue

import org.junit.Assert.assertEquals
import org.junit.Test

/** La radio d'un artiste : un de ses titres pour deux découvertes. */
class RadioArtisteTest {
    private fun t(id: String, artiste: String) = Titre(id = id, title = id, artist = ArtisteCourt(artiste, artiste))

    @Test
    fun alterne_un_titre_de_l_artiste_pour_deux_proches() {
        val siens = listOf(t("a1", "A"), t("a2", "A"))
        val proches = listOf(t("b1", "B"), t("b2", "B"), t("c1", "C"), t("c2", "C"))
        assertEquals(listOf("a1", "b1", "b2", "a2", "c1", "c2"), entrelacerRadio(siens, proches).map { it.id })
    }

    @Test
    fun ecarte_l_artiste_des_proches_et_les_doublons() {
        val siens = listOf(t("a1", "A"))
        val proches = listOf(t("a1", "A"), t("a9", "A"), t("b1", "B"), t("b1", "B"))
        assertEquals(listOf("a1", "b1"), entrelacerRadio(siens, proches).map { it.id })
    }

    @Test
    fun une_liste_epuisee_laisse_l_autre_continuer_dans_la_limite() {
        val siens = (1..10).map { t("a$it", "A") }
        assertEquals(4, entrelacerRadio(siens, emptyList(), taille = 4).size)
        assertEquals(listOf("a1", "a2", "a3"), entrelacerRadio(siens.take(3), emptyList()).map { it.id })
    }

    @Test
    fun la_radio_d_un_titre_commence_par_lui_sans_doublon_ni_brouillon() {
        val depart = t("x", "A")
        val brouillon = Titre(id = "d", title = "d", artist = ArtisteCourt("C", "C"), status = "draft")
        val radio = composerRadioTitre(depart, listOf(t("x", "A"), t("b1", "B"), brouillon), listOf(t("b1", "B"), t("c1", "C")))
        assertEquals(listOf("x", "b1", "c1"), radio.map { it.id })
    }

    @Test
    fun la_radio_d_un_titre_borne_un_meme_artiste() {
        val proches = (1..8).map { t("a$it", "A") } + t("b1", "B")
        val radio = composerRadioTitre(t("a0", "A"), proches, emptyList())
        assertEquals(RADIO_TITRE_PAR_ARTISTE, radio.count { it.artist?.id == "A" })
        assertEquals("a0", radio.first().id)
        assertEquals("b1", radio.last().id)
    }
}
