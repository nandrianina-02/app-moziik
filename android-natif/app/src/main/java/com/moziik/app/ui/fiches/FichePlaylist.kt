@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.moziik.app.ui.fiches

import androidx.compose.ui.platform.LocalContext
import com.moziik.app.ui.partager
import com.moziik.app.ui.composants.entree
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moziik.app.R
import com.moziik.app.donnees.catalogue.PlaylistDetail
import com.moziik.app.donnees.messagerie.PartageEnvoye
import com.moziik.app.donnees.catalogue.Resultat
import com.moziik.app.donnees.catalogue.Titre
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.lecteur.AlerteLecture
import com.moziik.app.theme.LocalPalette
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.ChampTexte
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.LigneTitre
import com.moziik.app.ui.composants.NomArtiste
import com.moziik.app.ui.composants.Pochette
import com.moziik.app.ui.conteneur
import com.moziik.app.ui.menus.ActionMenu
import com.moziik.app.ui.menus.Confirmation
import com.moziik.app.ui.menus.DialoguePlaylist
import com.moziik.app.ui.menus.Feuille
import com.moziik.app.ui.menus.LocalMenus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.moziik.app.ui.horsligne.BoutonTelechargerLot
import com.moziik.app.ui.social.FeuilleCollaboration
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.moziik.app.donnees.reseau.ErreurApi
import com.moziik.app.theme.Mouvement
import com.moziik.app.ui.menus.MenuCollection
import kotlinx.coroutines.Job

/**
 * La fiche d'une playlist (F7). Son propriétaire la modifie ici même
 * (F8 à F10) : titre, description, visibilité, titres ajoutés ou retirés,
 * suppression après confirmation. Une playlist collaborative laisse aussi
 * ses collaborateurs ajouter et retirer des titres.
 *
 * `jeton` : ouverte par un lien d'invitation, la playlist est d'abord
 * rejointe, puis relue avec les droits du collaborateur.
 */
@Composable
fun FichePlaylist(id: String, onRetour: () -> Unit, jeton: String? = null) {
    val c = conteneur()
    val modele: ModeleFiche<PlaylistDetail> = viewModel { ModeleFiche { c.catalogue.playlist(id) } }
    val etat by modele.etat.collectAsStateWithLifecycle()
    val session by c.session.etat.collectAsStateWithLifecycle()
    var invitation by rememberSaveable(id) { mutableStateOf(jeton) }
    val connecte = session is EtatSession.Connecte
    LaunchedEffect(invitation, connecte) {
        val j = invitation ?: return@LaunchedEffect
        if (!connecte) {
            c.alertes.signaler(AlerteLecture.Message("Connecte-toi pour rejoindre cette playlist collaborative."))
            return@LaunchedEffect
        }
        runCatching { c.social.rejoindre(id, j) }
            .onSuccess {
                c.alertes.signaler(AlerteLecture.Message("Tu participes à cette playlist.", succes = true))
                modele.recharger()
            }
            .onFailure { c.alertes.signaler(AlerteLecture.Message(messageErreur(it))) }
        invitation = null
    }
    ContenuFiche(etat, modele::recharger) { playlist -> CorpsPlaylist(playlist, onRetour, modele::recharger) }
}

@Composable
private fun CorpsPlaylist(playlist: PlaylistDetail, onRetour: () -> Unit, onRecharger: () -> Unit) {
    val c = conteneur()
    val p = LocalPalette.current
    val menus = LocalMenus.current
    val contexte = LocalContext.current
    val portee = rememberCoroutineScope()
    val lecture by c.lecteur.etat.collectAsStateWithLifecycle()
    val session by c.session.etat.collectAsStateWithLifecycle()
    // L'ordre affiché : celui du site, puis celui que la personne compose en mode « Réordonner ».
    // Chaque ligne garde une clé propre, même si un titre figurait deux fois dans la playlist.
    val places = remember(playlist) { playlist.songs.mapIndexed { i, t -> PlaceTitre("$i-${t.id}", t) }.toMutableStateList() }
    val titres = places.map { it.titre }
    val proprietaire = playlist.owner?.name
    // La gestion est réservée au propriétaire ; le site le vérifie aussi (403).
    val moi = (session as? EtatSession.Connecte)?.utilisateur?.id
    val aMoi = moi != null && playlist.owner?.id == moi
    val collaborateur = moi != null && playlist.collaborateurs.any { it.id == moi }
    // Les titres : propriétaire, ou collaborateur tant que la collaboration est active.
    val peutTitres = aMoi || (collaborateur && playlist.collaborative)
    var collaboration by remember { mutableStateOf(false) }
    var edition by remember { mutableStateOf(false) }
    var suppression by remember { mutableStateOf(false) }
    var ajout by remember { mutableStateOf(false) }
    var menuOuvert by remember { mutableStateOf(false) }

    val changee: () -> Unit = {
        menus.bibliothequeChangee()
        onRecharger()
    }

    val liste = rememberLazyListState()

    // ---- Réordonner : non nul pendant le mode, l'ordre de départ, rétabli si l'enregistrement échoue.
    var ordreDeDepart by remember(playlist) { mutableStateOf<List<PlaceTitre>?>(null) }
    val reordonner = ordreDeDepart != null
    var enregistrement by remember { mutableStateOf(false) }
    // La ligne tenue par la poignée, et l'écart entre le doigt et sa place actuelle.
    var glisse by remember { mutableStateOf<String?>(null) }
    var decalage by remember { mutableFloatStateOf(0f) }
    var retourEnPlace by remember { mutableStateOf<Job?>(null) }
    val hauteurLigne = with(LocalDensity.current) { HAUTEUR_REORDRE.toPx() }
    // Revenues du mode « Réordonner », les lignes sont recomposées : leur entrée ne doit pas se rejouer.
    var sansEntree by remember { mutableStateOf(false) }
    val poignees by animateFloatAsState(if (reordonner) 1f else 0f, tween(Mouvement.BREF), label = "poignees")

    fun deplacer(de: Int, vers: Int) {
        if (de == vers || de !in places.indices || vers !in places.indices) return
        // La liste suit d'ordinaire sa première ligne visible par sa clé : déplacée, cette ligne
        // ferait défiler l'écran sous le doigt. On garde la position par rang.
        liste.requestScrollToItem(liste.firstVisibleItemIndex, liste.firstVisibleItemScrollOffset)
        places.add(vers, places.removeAt(de))
    }

    val annuler: () -> Unit = {
        ordreDeDepart?.let {
            places.clear()
            places.addAll(it)
        }
        ordreDeDepart = null
    }

    // L'envoi vit dans la portée de l'app : quitter la fiche pendant l'enregistrement ne l'interrompt pas.
    val enregistrer: () -> Unit = enregistrer@{
        val depart = ordreDeDepart ?: return@enregistrer
        if (enregistrement) return@enregistrer
        val ids = places.map { it.titre.id }
        if (ids == depart.map { it.titre.id }) {
            ordreDeDepart = null
            return@enregistrer
        }
        enregistrement = true
        c.portee.launch {
            runCatching { c.bibliotheque.reordonner(playlist.id, ids) }
                .onSuccess {
                    ordreDeDepart = null
                    c.alertes.signaler(AlerteLecture.Message("Nouvel ordre enregistré.", succes = true))
                    menus.bibliothequeChangee()
                }
                .onFailure { e ->
                    places.clear()
                    places.addAll(depart)
                    ordreDeDepart = null
                    if ((e as? ErreurApi)?.statut == 409) {
                        // Un titre ajouté ou retiré par un collaborateur entre-temps : la playlist est relue.
                        c.alertes.signaler(AlerteLecture.Message("La playlist a changé entre-temps : la voici à jour, tu peux recommencer."))
                        onRecharger()
                    } else {
                        c.alertes.signaler(AlerteLecture.Message(messageErreur(e)))
                    }
                }
            enregistrement = false
        }
    }

    // Quitter la fiche en plein réordonnancement n'abandonne pas l'ordre composé : il est enregistré en partant.
    DisposableEffect(playlist) {
        onDispose {
            val depart = ordreDeDepart
            val ids = places.map { it.titre.id }
            if (depart != null && !enregistrement && ids != depart.map { it.titre.id }) {
                c.portee.launch {
                    runCatching { c.bibliotheque.reordonner(playlist.id, ids) }
                        .onSuccess {
                            menus.bibliothequeChangee()
                            onRecharger()
                        }
                        .onFailure { c.alertes.signaler(AlerteLecture.Message(messageErreur(it))) }
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste, contentPadding = PaddingValues(bottom = 32.dp)) {
        stickyHeader(key = "retour") { BarreCollante(onRetour, playlist.title, liste) }
        item(key = "entete") {
            EnTeteFiche(
                pochette = playlist.coverUrl ?: titres.firstOrNull()?.coverUrl,
                banniere = playlist.coverUrl ?: titres.firstOrNull()?.coverUrl,
                type = "Playlist",
                titre = playlist.title,
                sousTitre = if (proprietaire != null) ({
                    val autres = playlist.collaborateurs.size
                    Text(
                        "par $proprietaire" + if (autres > 0) " et ${nombre(autres, "collaborateur")}" else "",
                        style = Texte.corps, color = p.encreAttenuee.compose,
                    )
                }) else null,
                pastilles = listOfNotNull(
                    nombre(titres.size, "titre"),
                    titres.sumOf { it.duration }.takeIf { it > 0 }?.let(::dureeTotale),
                    if (aMoi) (if (playlist.isPublic) "Publique" else "Privée") else null,
                    if (playlist.collaborative) "Collaborative" else null,
                ),
            ) {
                if (titres.isNotEmpty()) {
                    BoutonFiche(R.drawable.lucide_play_plein, "Tout écouter", onClick = { c.lecteur.lire(titres, 0, playlist.title) }, principal = true)
                    BoutonFiche(R.drawable.lucide_shuffle, null, onClick = { c.lecteur.lire(titres.shuffled(), 0, playlist.title) }, description = "Lecture aléatoire")
                    BoutonTelechargerLot(titres, "playlist", playlist.title)
                }
                // La file d'attente et le partage dans un même menu, comme sur la fiche album.
                if (titres.isNotEmpty() || playlist.isPublic) {
                    BoutonFiche(R.drawable.lucide_ellipsis_vertical, null, onClick = { menuOuvert = true }, description = "Plus d'options")
                }
            }
        }
        // Pendant « Réordonner », les autres modifications attendent : elles rechargeraient la fiche.
        if ((aMoi || collaborateur) && !reordonner) {
            item(key = "gestion") {
                Row(
                    Modifier.animateItem().fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    if (peutTitres) BoutonFiche(R.drawable.lucide_list_plus, "Ajouter", onClick = { ajout = true })
                    if (aMoi) BoutonFiche(R.drawable.lucide_pencil, "Modifier", onClick = { edition = true })
                    BoutonFiche(R.drawable.lucide_users, null, onClick = { collaboration = true }, description = "Playlist collaborative")
                    if (aMoi) BoutonFiche(R.drawable.lucide_trash_2, null, onClick = { suppression = true }, description = "Supprimer la playlist")
                }
            }
        }
        playlist.description?.takeIf { it.isNotBlank() }?.let { texte ->
            item(key = "description") {
                Text(
                    texte, style = Texte.corps, color = p.encreAttenuee.compose, textAlign = TextAlign.Center,
                    modifier = Modifier.animateItem().padding(start = 24.dp, end = 24.dp, top = 16.dp),
                )
            }
        }
        if (titres.isEmpty()) {
            item(key = "vide") {
                Text(
                    if (peutTitres) "Cette playlist est vide. Ajoute des titres avec « Ajouter »." else "Cette playlist est vide pour le moment.",
                    style = Texte.corps, color = p.encreAttenuee.compose, modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            item(key = "titres") {
                Column(Modifier.animateItem().fillMaxWidth().padding(top = 28.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Titres", style = Texte.titreSection, color = p.encre.compose, modifier = Modifier.weight(1f))
                        if (peutTitres && places.size > 1) {
                            when {
                                !reordonner -> ActionTitres("Réordonner", R.drawable.lucide_grip_vertical) {
                                    sansEntree = true
                                    ordreDeDepart = places.toList()
                                }
                                enregistrement -> Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Egaliseur(hauteur = 14.dp, libelle = "Enregistrement") }
                                else -> {
                                    ActionTitres("Annuler", null, accent = false, onClick = annuler)
                                    ActionTitres("Terminer", R.drawable.lucide_check, onClick = enregistrer)
                                }
                            }
                        }
                    }
                    if (reordonner) {
                        Text(
                            "Fais glisser un titre par sa poignée pour le déplacer.",
                            style = Texte.secondaire, color = p.encreAttenuee.compose,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                        )
                    }
                }
            }
        }
        if (reordonner) {
            itemsIndexed(places, key = { _, place -> place.cle }) { i, place ->
                val enGlisse = glisse == place.cle
                LigneAReordonner(
                    titre = place.titre,
                    rang = i,
                    total = places.size,
                    enGlisse = enGlisse,
                    decalage = { decalage },
                    poignee = { poignees },
                    // La ligne tenue suit le doigt, pas l'animation de placement : elle ne doit pas flotter.
                    modifier = (if (enGlisse) Modifier else Modifier.animateItem()).padding(horizontal = 12.dp),
                    onDebut = {
                        retourEnPlace?.cancel()
                        glisse = place.cle
                        decalage = 0f
                    },
                    onGlisser = { dy ->
                        decalage += dy
                        var rang = places.indexOfFirst { it.cle == place.cle }
                        while (decalage > hauteurLigne / 2 && rang in 0 until places.lastIndex) {
                            deplacer(rang, rang + 1)
                            rang++
                            decalage -= hauteurLigne
                        }
                        while (decalage < -hauteurLigne / 2 && rang > 0) {
                            deplacer(rang, rang - 1)
                            rang--
                            decalage += hauteurLigne
                        }
                    },
                    onFin = {
                        // La ligne lâchée rejoint sa place en glissant, sans saut.
                        retourEnPlace = portee.launch {
                            animate(decalage, 0f, animationSpec = tween(Mouvement.BREF)) { v, _ -> decalage = v }
                            glisse = null
                        }
                    },
                    onMonter = { deplacer(i, i - 1) },
                    onDescendre = { deplacer(i, i + 1) },
                )
            }
        }
        if (!reordonner) itemsIndexed(places, key = { _, place -> place.cle }) { i, place ->
            val titre = place.titre
            val extras = if (peutTitres) {
                listOf(
                    ActionMenu("Retirer de la playlist", R.drawable.lucide_trash_2) {
                        portee.launch {
                            runCatching { c.bibliotheque.retirer(playlist.id, titre.id) }
                                .onSuccess {
                                    c.alertes.signaler(AlerteLecture.Message("Retiré de « ${playlist.title} ».", succes = true))
                                    changee()
                                }
                                .onFailure { c.alertes.signaler(AlerteLecture.Message(messageErreur(it))) }
                        }
                    },
                )
            } else {
                emptyList()
            }
            LigneTitre(
                titre, i + 1, titre.id == lecture.courant?.id, lecture.enLecture,
                onClick = { c.lecteur.lire(titres, i, playlist.title) },
                modifier = Modifier.animateItem().padding(horizontal = 12.dp).then(if (sansEntree) Modifier else Modifier.entree(i)),
                onAppuiLong = { menus.titre(titre, playlist.title, extras) },
            )
        }
    }

    if (menuOuvert) {
        MenuCollection(
            nom = playlist.title,
            pochette = playlist.coverUrl ?: titres.firstOrNull()?.coverUrl,
            titres = titres,
            onFermer = { menuOuvert = false },
            // Une playlist privée ne se partage pas : son lien ne s'ouvrirait chez personne.
            onPartager = if (playlist.isPublic) ({ partager(contexte, "playlist/${playlist.id}", playlist.title) }) else null,
            envoi = if (playlist.isPublic) PartageEnvoye("playlist", playlist.id) else null,
        )
    }
    if (edition) {
        DialoguePlaylist(
            entete = "Modifier la playlist",
            action = "Enregistrer",
            titreInitial = playlist.title,
            descriptionInitiale = playlist.description.orEmpty(),
            publiqueInitiale = playlist.isPublic,
            onFermer = { edition = false },
            onValider = { titre, description, publique ->
                c.bibliotheque.modifier(playlist.id, titre, description, publique)
                c.alertes.signaler(AlerteLecture.Message("Playlist enregistrée.", succes = true))
                edition = false
                changee()
            },
        )
    }
    if (suppression) {
        Confirmation(
            titre = "Supprimer « ${playlist.title} » ?",
            texte = "La playlist disparaît définitivement, pour toi comme pour ceux qui l'écoutaient. Les titres, eux, restent sur Moziik.",
            action = "Supprimer",
            onFermer = { suppression = false },
            onConfirmer = {
                suppression = false
                portee.launch {
                    runCatching { c.bibliotheque.supprimer(playlist.id) }
                        .onSuccess {
                            c.alertes.signaler(AlerteLecture.Message("Playlist supprimée.", succes = true))
                            menus.bibliothequeChangee()
                            onRetour()
                        }
                        .onFailure { c.alertes.signaler(AlerteLecture.Message(messageErreur(it))) }
                }
            },
        )
    }
    if (collaboration) {
        FeuilleCollaboration(
            playlist = playlist,
            estProprietaire = aMoi,
            onFermer = { collaboration = false },
            onChangee = changee,
            onQuittee = {
                collaboration = false
                menus.bibliothequeChangee()
                // Privée, la playlist n'est plus lisible pour qui vient de la quitter.
                if (playlist.isPublic) onRecharger() else onRetour()
            },
        )
    }
    if (ajout) {
        AjoutTitres(playlist, onFermer = {
            ajout = false
            changee()
        })
    }
}

/** Une ligne de la playlist : sa clé reste la même quand elle change de place. */
private data class PlaceTitre(val cle: String, val titre: Titre)

/** La hauteur d'une ligne de titre : le pas d'un déplacement à la poignée. */
private val HAUTEUR_REORDRE = 56.dp

/** Une action du bandeau « Titres » : un lien d'accent, ou atténué pour « Annuler ». */
@Composable
private fun ActionTitres(libelle: String, icone: Int?, accent: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    val couleur = if (accent) p.accent.compose else p.encreAttenuee.compose
    Row(
        Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icone != null) {
            Icone(icone, description = null, teinte = couleur, taille = 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(libelle, style = Texte.secondaire.copy(fontWeight = FontWeight.Medium), color = couleur)
    }
}

/**
 * Une ligne en mode « Réordonner » : la poignée la déplace au doigt, et les
 * lecteurs d'écran ont « Monter » et « Descendre ». `decalage` et `poignee`
 * sont lus au dessin : le suivi du doigt ne recompose pas la ligne.
 */
@Composable
private fun LigneAReordonner(
    titre: Titre,
    rang: Int,
    total: Int,
    enGlisse: Boolean,
    decalage: () -> Float,
    poignee: () -> Float,
    modifier: Modifier,
    onDebut: () -> Unit,
    onGlisser: (Float) -> Unit,
    onFin: () -> Unit,
    onMonter: () -> Unit,
    onDescendre: () -> Unit,
) {
    val p = LocalPalette.current
    // Le geste est posé une fois pour toutes : il doit appeler les actions du moment, pas celles de sa création.
    val auDebut by rememberUpdatedState(onDebut)
    val auGlisser by rememberUpdatedState(onGlisser)
    val aLaFin by rememberUpdatedState(onFin)
    Row(
        modifier
            .zIndex(if (enGlisse) 1f else 0f)
            .graphicsLayer { translationY = if (enGlisse) decalage() else 0f }
            .fillMaxWidth()
            .height(HAUTEUR_REORDRE)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enGlisse) p.surface.compose else p.base.compose)
            .semantics(mergeDescendants = true) {
                customActions = buildList {
                    if (rang > 0) add(CustomAccessibilityAction("Monter") { onMonter(); true })
                    if (rang < total - 1) add(CustomAccessibilityAction("Descendre") { onDescendre(); true })
                }
            }
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (rang + 1).toString().padStart(2, '0'),
            style = Texte.secondaire.copy(fontFeatureSettings = "tnum"),
            color = p.encreAttenuee.compose,
            modifier = Modifier.width(26.dp),
        )
        Pochette(titre.coverUrl, Modifier.size(44.dp), RoundedCornerShape(8.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titre.title, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
            NomArtiste(titre.artist?.stageName, titre.artist?.verified == true)
        }
        Box(
            Modifier
                .size(48.dp)
                .graphicsLayer { alpha = poignee() }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { auDebut() },
                        onDragEnd = { aLaFin() },
                        onDragCancel = { aLaFin() },
                        onDrag = { change, ecart ->
                            change.consume()
                            auGlisser(ecart.y)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icone(R.drawable.lucide_grip_vertical, description = null, teinte = if (enGlisse) p.accent.compose else p.encreAttenuee.compose, taille = 20.dp)
        }
    }
}

/**
 * Ajouter des titres à sa playlist (F9) : une recherche, ou à défaut les
 * titres populaires. Les titres déjà présents sont marqués et ne
 * s'ajoutent pas deux fois.
 */
@Composable
private fun AjoutTitres(playlist: PlaylistDetail, onFermer: () -> Unit) {
    val c = conteneur()
    val p = LocalPalette.current
    val portee = rememberCoroutineScope()
    var terme by rememberSaveable { mutableStateOf("") }
    var resultats by remember { mutableStateOf<List<Titre>?>(null) }
    val presents = remember { mutableStateListOf<String>().apply { addAll(playlist.songs.map { it.id }) } }
    var enCours by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(terme) {
        val t = terme.trim()
        resultats = null
        resultats = try {
            if (t.length < 2) {
                c.catalogue.populaires()
            } else {
                delay(420)
                c.catalogue.recherche(t, "songs", 1).sections.flatMap { s -> s.resultats.filterIsInstance<Resultat.DeTitre>().map { it.titre } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            c.alertes.signaler(AlerteLecture.Message(messageErreur(e)))
            emptyList()
        }
    }

    Feuille(onFermer) {
        Text("Ajouter à « ${playlist.title} »", style = Texte.titreSection, color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
        ChampTexte(terme, { terme = it }, "Rechercher un titre", R.drawable.lucide_search, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), indication = "Titre ou artiste")
        val liste = resultats
        if (liste == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Egaliseur(hauteur = 18.dp) }
        } else if (liste.isEmpty()) {
            Text("Aucun titre trouvé.", style = Texte.corps, color = p.encreAttenuee.compose, modifier = Modifier.padding(20.dp))
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(liste, key = { it.id }) { t ->
                    val deja = t.id in presents
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !deja && enCours == null, role = Role.Button) {
                                enCours = t.id
                                portee.launch {
                                    runCatching { c.bibliotheque.ajouter(playlist.id, listOf(t.id)) }
                                        .onSuccess { presents += t.id }
                                        .onFailure { c.alertes.signaler(AlerteLecture.Message(messageErreur(it))) }
                                    enCours = null
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Pochette(t.coverUrl, Modifier.size(44.dp), RoundedCornerShape(8.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = p.encre.compose, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            NomArtiste(t.artist?.stageName, t.artist?.verified == true)
                        }
                        when {
                            enCours == t.id -> Egaliseur(hauteur = 12.dp)
                            deja -> Text("Déjà présent", style = Texte.secondaire, color = p.encreAttenuee.compose)
                            else -> Icone(R.drawable.lucide_plus, description = "Ajouter", teinte = p.accent.compose, taille = 20.dp)
                        }
                    }
                }
            }
        }
    }
}
