package com.moziik.app.ui.compte

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moziik.app.donnees.Conteneur
import com.moziik.app.donnees.reseau.ErreurApi
import com.moziik.app.donnees.reseau.Profil
import com.moziik.app.donnees.reseau.messageErreur
import com.moziik.app.donnees.session.EmailNonConfirme
import com.moziik.app.donnees.session.Session
import com.moziik.app.donnees.session.appel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * L'état des écrans du compte, gardé hors de l'écran : une rotation ou un
 * passage en arrière-plan n'interrompt pas une connexion en cours.
 */
data class EtatFormulaire(
    val enCours: Boolean = false,
    val erreur: String? = null,
    /** Adresse refusée faute de confirmation : on propose de renvoyer le lien. */
    val aConfirmer: String? = null,
    /** Message de réussite (lien envoyé, compte créé). */
    val confirmation: String? = null,
)

class ConnexionModele(private val session: Session) : ViewModel() {
    private val _etat = MutableStateFlow(EtatFormulaire())
    val etat: StateFlow<EtatFormulaire> = _etat.asStateFlow()

    fun connexion(email: String, motDePasse: String) {
        // La touche « OK » du clavier contourne le bouton désactivé : un second envoi est ignoré ici.
        if (_etat.value.enCours) return
        if (email.isBlank() || motDePasse.isEmpty()) {
            _etat.value = EtatFormulaire(erreur = "Indique ton email et ton mot de passe.")
            return
        }
        _etat.value = EtatFormulaire(enCours = true)
        viewModelScope.launch {
            _etat.value = try {
                session.connexion(email, motDePasse)
                EtatFormulaire()
            } catch (e: EmailNonConfirme) {
                EtatFormulaire(erreur = "Ton adresse email n'est pas encore confirmée.", aConfirmer = e.email)
            } catch (e: Exception) {
                EtatFormulaire(erreur = messageErreur(e))
            }
        }
    }

    fun renvoyerConfirmation() {
        val email = _etat.value.aConfirmer ?: return
        if (_etat.value.enCours) return
        _etat.update { it.copy(enCours = true) }
        viewModelScope.launch {
            _etat.value = try {
                EtatFormulaire(confirmation = session.renvoyerConfirmation(email))
            } catch (e: Exception) {
                EtatFormulaire(erreur = messageErreur(e), aConfirmer = email)
            }
        }
    }
}

class InscriptionModele(private val session: Session) : ViewModel() {
    private val _etat = MutableStateFlow(EtatFormulaire())
    val etat: StateFlow<EtatFormulaire> = _etat.asStateFlow()

    /** Adresse du compte créé : l'écran passe à « Vérifie ta boîte mail ». */
    private val _cree = MutableStateFlow<String?>(null)
    val cree: StateFlow<String?> = _cree.asStateFlow()

    fun inscription(nom: String, email: String, motDePasse: String) {
        if (_etat.value.enCours) return
        // Mêmes bornes que le site (registerSchema) : on les dit avant d'envoyer.
        val erreur = when {
            nom.trim().length < 2 -> "Ton nom doit faire au moins 2 caractères."
            !emailValide(email) -> "Adresse email invalide."
            motDePasse.length < 8 -> "Ton mot de passe doit faire au moins 8 caractères."
            else -> null
        }
        if (erreur != null) {
            _etat.value = EtatFormulaire(erreur = erreur)
            return
        }
        _etat.value = EtatFormulaire(enCours = true)
        viewModelScope.launch {
            try {
                session.inscription(nom, email, motDePasse)
                _cree.value = email.trim().lowercase()
                _etat.value = EtatFormulaire()
            } catch (e: Exception) {
                _etat.value = EtatFormulaire(erreur = messageErreur(e))
            }
        }
    }

    fun renvoyer() {
        val email = _cree.value ?: return
        if (_etat.value.enCours) return
        _etat.value = EtatFormulaire(enCours = true)
        viewModelScope.launch {
            _etat.value = try {
                EtatFormulaire(confirmation = session.renvoyerConfirmation(email))
            } catch (e: Exception) {
                EtatFormulaire(erreur = messageErreur(e))
            }
        }
    }
}

class MotDePasseModele(private val session: Session) : ViewModel() {
    private val _etat = MutableStateFlow(EtatFormulaire())
    val etat: StateFlow<EtatFormulaire> = _etat.asStateFlow()

    fun envoyer(email: String) {
        if (_etat.value.enCours) return
        if (!emailValide(email)) {
            _etat.value = EtatFormulaire(erreur = "Adresse email invalide.")
            return
        }
        _etat.value = EtatFormulaire(enCours = true)
        viewModelScope.launch {
            _etat.value = try {
                // Réponse identique qu'un compte existe ou non (le site ne le révèle pas).
                EtatFormulaire(confirmation = session.motDePasseOublie(email))
            } catch (e: Exception) {
                EtatFormulaire(erreur = messageErreur(e))
            }
        }
    }
}

sealed interface EtatProfil {
    data object Chargement : EtatProfil
    data class Pret(val profil: Profil) : EtatProfil
    data class Echec(val message: String) : EtatProfil
}

class CompteModele(private val c: Conteneur) : ViewModel() {
    private val _profil = MutableStateFlow<EtatProfil>(EtatProfil.Chargement)
    val profil: StateFlow<EtatProfil> = _profil.asStateFlow()

    private val _deconnexion = MutableStateFlow(false)
    val deconnexion: StateFlow<Boolean> = _deconnexion.asStateFlow()

    init {
        charger()
    }

    fun charger() {
        _profil.value = EtatProfil.Chargement
        viewModelScope.launch {
            appel { c.reseau.api.profil() }
                .onSuccess { _profil.value = EtatProfil.Pret(it) }
                .onFailure { e ->
                    // 401 : session révoquée ailleurs, le réseau l'a déjà oubliée ; l'écran repasse à la connexion.
                    if (!(e is ErreurApi && e.statut == 401)) _profil.value = EtatProfil.Echec(messageErreur(e))
                }
        }
    }

    /**
     * Par défaut, les données du compte restent sur le téléphone et
     * reviennent à la reconnexion ; `effacer` les retire, à la demande.
     */
    fun seDeconnecter(effacer: Boolean) {
        if (_deconnexion.value) return
        _deconnexion.value = true
        // Portée de l'app : quitter l'écran pendant l'effacement ne doit pas laisser une
        // déconnexion à moitié faite (données effacées mais session toujours ouverte).
        c.portee.launch {
            try {
                deconnexionComplete(c, effacer)
            } finally {
                _deconnexion.value = false
            }
        }
    }
}

/**
 * Une adresse plausible : quelque chose, une arobase, un domaine avec un point. Le site
 * vérifie le reste ; on évite seulement un aller-retour pour une faute de frappe évidente.
 */
internal fun emailValide(email: String): Boolean = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email.trim())

/**
 * La déconnexion complète, commune à « Se déconnecter », à « Fermer toutes les
 * sessions » et à la suppression du compte : rien du compte ne doit rester actif
 * derrière la personne. `serveur` faux : le compte n'existe plus sur le site.
 */
suspend fun deconnexionComplete(c: Conteneur, effacer: Boolean, serveur: Boolean = true) {
    // Un titre téléchargé tient au compte (Premium) : sa lecture s'arrête avec la session.
    // Un titre écouté en ligne continue, dans la limite d'écoute des visiteurs.
    val lecture = c.lecteur.etat.value
    val courant = lecture.courant?.id
    val arrete = courant != null && c.horsLigne.telechargements.estTelecharge(courant)
    if (arrete) c.lecteur.mettreEnLecture(false)
    if (effacer) {
        // La file du compte quitté ne doit pas revenir au lancement suivant. Une écoute en
        // cours continue, avec sa file ; sinon la file est vidée, et le service oublie la
        // reprise quand il la voit vide. Le fichier est aussi supprimé tout de suite, pour le
        // cas où le service ne tourne pas.
        if (arrete || !(lecture.enLecture || lecture.attente)) c.lecteur.viderLaFile()
        c.lecteur.oublierReprise()
        // Un échec d'effacement (disque) ne doit pas empêcher la déconnexion demandée.
        runCatching { c.horsLigne.effacerDonneesDuCompte() }
        // Les dernières recherches ne sont pas rangées par compte : effacer les données de
        // ce compte, c'est aussi ne pas les laisser au suivant.
        c.historiqueRecherche.effacer()
    }
    c.session.deconnexion(serveur)
    // Sinon le prochain compte connecté hériterait de l'état Premium du précédent (téléchargements).
    c.compte.oublierPremium()
}
