package com.moziik.app.ui.fiches

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moziik.app.R
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.theme.LocalPalette
import com.moziik.app.ui.composants.entree
import androidx.compose.animation.togetherWith
import com.moziik.app.theme.Mouvement
import com.moziik.app.theme.Texte
import com.moziik.app.theme.compose
import com.moziik.app.ui.composants.BoutonPrincipal
import com.moziik.app.ui.composants.Egaliseur
import com.moziik.app.ui.composants.Icone
import com.moziik.app.ui.composants.Pochette
import com.moziik.app.ui.composants.pressable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.moziik.app.ui.composants.LogoMoziik
import com.moziik.app.ui.composants.SqueletteFiche
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.moziik.app.ui.composants.pulsation
import kotlinx.coroutines.Job

sealed interface EtatFiche<out T> {
    data object Chargement : EtatFiche<Nothing>
    data class Erreur(val message: String) : EtatFiche<Nothing>
    data class Prete<T>(val donnees: T) : EtatFiche<T>
}

/** Le chargement d'une fiche, gardé d'une rotation à l'autre. */
class ModeleFiche<T>(private val charger: suspend () -> T) : ViewModel() {
    private val _etat = MutableStateFlow<EtatFiche<T>>(EtatFiche.Chargement)
    val etat: StateFlow<EtatFiche<T>> = _etat.asStateFlow()
    private var tache: Job? = null

    init {
        recharger()
    }

    fun recharger() {
        // Un double appui sur « Réessayer » ou un rechargement pendant le premier : seul le dernier
        // chargement compte, sinon le plus lent des deux écrasait la fiche avec une réponse périmée.
        tache?.cancel()
        _etat.value = EtatFiche.Chargement
        tache = viewModelScope.launch {
            _etat.value = try {
                EtatFiche.Prete(charger())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EtatFiche.Erreur(messageErreur(e))
            }
        }
    }
}

/**
 * La barre de retour qui reste en haut pendant le défilement : une fois
 * l'en-tête de la page passé, elle prend un fond, un filet, et le nom de
 * ce qu'on regarde, pour ne pas perdre le fil au milieu d'une longue liste.
 */
@Composable
fun BarreCollante(onRetour: () -> Unit, titre: String, liste: LazyListState) {
    val p = LocalPalette.current
    val defile by remember(liste) { derivedStateOf { liste.firstVisibleItemIndex >= 2 || (liste.firstVisibleItemIndex == 1 && liste.firstVisibleItemScrollOffset > 120) } }
    val opacite by animateFloatAsState(if (defile) 1f else 0f, tween(180), label = "barre")
    val filet = p.bordure.compose
    Row(
        Modifier
            .fillMaxWidth()
            .background(p.base.compose.copy(alpha = opacite))
            .drawBehind { if (opacite > 0f) drawLine(filet.copy(alpha = opacite), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarreRetour(onRetour)
        Text(
            titre,
            style = Texte.corpsFort,
            color = p.encre.compose,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp, top = 4.dp).graphicsLayer { alpha = opacite },
        )
    }
}

/** Retour : la fiche se superpose à la liste d'où elle vient, l'en-tête de l'app ne porte pas de flèche. */
@Composable
fun BarreRetour(onRetour: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .padding(start = 8.dp, top = 4.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onRetour)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icone(R.drawable.lucide_arrow_left, description = null, teinte = p.encreAttenuee.compose, taille = 18.dp)
        Spacer(Modifier.width(6.dp))
        Text("Retour", style = Texte.corps, color = p.encreAttenuee.compose)
    }
}

/**
 * Chargement, erreur avec nouvel essai, ou le contenu. Le passage de l'un
 * à l'autre est un fondu : le squelette ne cède pas la place d'un coup.
 */
@Composable
fun <T> ContenuFiche(etat: EtatFiche<T>, onReessayer: () -> Unit, contenu: @Composable (T) -> Unit) {
    androidx.compose.animation.AnimatedContent(
        targetState = etat,
        // Une même fiche rechargée garde son contenu à l'écran : seul le changement d'état anime.
        contentKey = { it::class },
        transitionSpec = {
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Mouvement.ENTREE_PAGE)) togetherWith
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Mouvement.ENTREE_PAGE / 2))
        },
        label = "fiche",
    ) { e -> EtatDeFiche(e, onReessayer, contenu) }
}

@Composable
private fun <T> EtatDeFiche(etat: EtatFiche<T>, onReessayer: () -> Unit, contenu: @Composable (T) -> Unit) {
    val p = LocalPalette.current
    when (etat) {
        EtatFiche.Chargement -> SqueletteFiche()
        is EtatFiche.Erreur -> Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icone(R.drawable.lucide_circle_alert, description = null, teinte = p.encreAttenuee.compose, taille = 32.dp)
            Spacer(Modifier.height(12.dp))
            Text(etat.message, style = Texte.corps, color = p.encreAttenuee.compose, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            BoutonPrincipal("Réessayer", onReessayer, Modifier.width(180.dp))
        }
        is EtatFiche.Prete -> contenu(etat.donnees)
    }
}

/**
 * L'en-tête commun des fiches (AlbumHero.tsx, ArtistHero, PlaylistHero) :
 * bannière voilée vers la surface, pochette posée à cheval, type, titre,
 * ligne secondaire, pastilles d'informations, puis les actions.
 */
@Composable
fun EnTeteFiche(
    pochette: String?,
    banniere: String?,
    type: String,
    titre: String,
    modifier: Modifier = Modifier,
    forme: Shape = RoundedCornerShape(LocalPalette.current.rayon.dp),
    sousTitre: (@Composable () -> Unit)? = null,
    pastilles: List<String> = emptyList(),
    /** Une pochette dessinée (sélection personnelle) à la place de l'image `pochette`. */
    pochetteDessinee: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = LocalPalette.current
    val surface = p.base.compose
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // La pochette chevauche le bas de la bannière : posées dans la même boîte, sans décalage
        // qui laisserait un vide sous elles.
        Box(Modifier.fillMaxWidth().entree(0)) {
            Box(Modifier.fillMaxWidth().height(150.dp)) {
                if (banniere != null) {
                    Pochette(banniere, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                } else {
                    Box(Modifier.fillMaxSize().background(p.surface.compose))
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to surface)))
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 74.dp)
                    .size(152.dp)
                    .clip(forme)
                    .background(surface)
                    .padding(4.dp),
            ) {
                if (pochetteDessinee != null) pochetteDessinee() else Pochette(pochette, Modifier.fillMaxSize(), forme)
            }
        }
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp).entree(1),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                type,
                style = Texte.secondaire.copy(fontWeight = FontWeight.Medium),
                color = p.accent.compose,
                modifier = Modifier.clip(CircleShape).background(p.accent.compose.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(titre, style = Texte.titreFiche, color = p.encre.compose, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (sousTitre != null) {
                Spacer(Modifier.height(6.dp))
                sousTitre()
            }
            if (pastilles.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pastilles.forEach { Pastille(it) }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.entree(2), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
fun Pastille(texte: String) {
    val p = LocalPalette.current
    Text(
        texte,
        style = Texte.secondaire,
        color = p.encreAttenuee.compose,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).border(BorderStroke(1.dp, p.bordure.compose), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * Une action de fiche. La principale (Tout écouter) porte l'accent ;
 * les autres sont bordées, et leur état actif (Ajouté, Abonné) passe à
 * l'accent sans changer de forme.
 */
@Composable
fun BoutonFiche(
    icone: Int,
    libelle: String?,
    onClick: () -> Unit,
    principal: Boolean = false,
    actif: Boolean = false,
    chargement: Boolean = false,
    description: String? = libelle,
    /**
     * Vrai quand la personne vient de faire passer le bouton à l'état actif (aimé, abonné,
     * ajouté) : l'icône grossit brièvement. Jamais vrai pour un état lu au chargement.
     */
    pulsation: Boolean = false,
) {
    val p = LocalPalette.current
    val forme = RoundedCornerShape(12.dp)
    val fond = if (principal) p.accent.compose else Color.Transparent
    val encre = when {
        principal -> p.base.compose
        actif -> p.accent.compose
        else -> p.encreAttenuee.compose
    }
    Row(
        Modifier
            .heightIn(min = 42.dp)
            .clip(forme)
            .background(fond)
            .then(if (principal) Modifier else Modifier.border(BorderStroke(1.dp, if (actif) p.accent.compose else p.bordure.compose), forme))
            .pressable(onClick = onClick)
            .padding(horizontal = if (libelle == null) 11.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // La pulsation est posée sur une boîte qui reste en place : l'icône, elle, est remplacée par
        // l'égaliseur pendant l'envoi, et revenue avec l'état déjà vrai elle ne pulserait pas.
        Box(Modifier.pulsation(pulsation), contentAlignment = Alignment.Center) {
            if (chargement) {
                Egaliseur(hauteur = 14.dp, libelle = "Chargement", couleur = encre)
            } else {
                Icone(icone, description = if (libelle == null) description else null, teinte = encre, taille = 17.dp)
            }
        }
        if (libelle != null) {
            Spacer(Modifier.width(8.dp))
            Text(libelle, style = Texte.corps.copy(fontWeight = FontWeight.Medium), color = encre)
        }
    }
}

/** Une section de fiche : un titre et son contenu, séparés du bloc précédent par un filet. */
@Composable
fun SectionFiche(titre: String, modifier: Modifier = Modifier, contenu: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(top = 28.dp)) {
        Text(titre, style = Texte.titreSection, color = p.encre.compose, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(12.dp))
        contenu()
    }
}

/** Le lien vers l'artiste d'une fiche, avec son badge vérifié. */
@Composable
fun LienArtiste(nom: String?, verifie: Boolean, onClick: (() -> Unit)?) {
    val p = LocalPalette.current
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(nom ?: "Artiste supprimé", style = Texte.corps, color = p.encreAttenuee.compose)
        if (verifie) {
            Spacer(Modifier.width(4.dp))
            Icone(R.drawable.lucide_badge_check, description = "Artiste vérifié", teinte = p.verifie.compose, taille = 14.dp)
        }
    }
}

/** « 2024 » depuis une date ISO, ou null. */
fun annee(iso: String?): String? = iso?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }

/** « 42 min » ou « 1 h 05 » : la durée totale d'une liste de titres. */
fun dureeTotale(secondes: Double): String {
    val minutes = (secondes / 60).toInt()
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}"
}

/** Accord simple : « 1 titre », « 12 titres ». */
fun nombre(n: Int, mot: String): String = "$n $mot${if (n > 1) "s" else ""}"

/**
 * Le passage d'un filtre à l'autre (type de recherche, période d'un classement, sorte de
 * contenu de l'accueil), repris du filtre des conversations de Finday : le nouveau contenu
 * se pose en fondu en montant de 8 dp, au lieu de remplacer l'ancien d'un coup.
 */
class ChangementFiltre internal constructor(
    internal val avancement: Animatable<Float, AnimationVector1D>,
    private val change: MutableState<Boolean>,
) {
    /**
     * Vrai dès qu'un filtre a changé sur l'écran, et gardé au retour : les lignes qui arrivent
     * ensuite n'ont plus d'entrée en cascade, le fondu du contenu en tient lieu.
     */
    val aChange: Boolean get() = change.value
}

/**
 * Suit [cle], ce que le contenu affiché représente (le filtre des données affichées, pas
 * celui qu'on vient de toucher : sinon le fondu jouerait sur l'ancien contenu, avant que le
 * nouveau n'arrive). Rien au premier affichage ni au retour sur l'écran ; rien non plus quand
 * le contenu apparaît ou disparaît (clé nulle), qui a ses propres entrées.
 */
@Composable
fun rememberChangementFiltre(cle: Any?): ChangementFiltre {
    val avancement = remember { Animatable(1f) }
    val change = rememberSaveable { mutableStateOf(false) }
    // Tableau et non état : la clé précédente ne sert qu'à comparer, elle ne doit pas recomposer.
    val precedente = remember { arrayOf<Any?>(cle) }
    LaunchedEffect(cle) {
        val avant = precedente[0]
        precedente[0] = cle
        if (cle == null || avant == null || avant == cle) return@LaunchedEffect
        change.value = true
        avancement.snapTo(0f)
        avancement.animateTo(1f, tween(Mouvement.ENTREE_PAGE, easing = Mouvement.sortieDouce))
    }
    return remember { ChangementFiltre(avancement, change) }
}

/** Applique le fondu de [changement] ; lu au dessin, il ne recompose pas le contenu. */
fun Modifier.changementFiltre(changement: ChangementFiltre): Modifier = graphicsLayer {
    val t = changement.avancement.value
    alpha = t
    translationY = (1f - t) * 8.dp.toPx()
}
