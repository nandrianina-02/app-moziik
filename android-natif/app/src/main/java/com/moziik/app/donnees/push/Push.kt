package com.moziik.app.donnees.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.moziik.app.BuildConfig
import com.moziik.app.donnees.reseau.MoziikApi
import com.moziik.app.donnees.session.EtatSession
import com.moziik.app.donnees.session.Session
import com.moziik.app.donnees.session.appel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.Serializable

@Serializable
data class AppareilPush(val jeton: String, val plateforme: String = "android")

@Serializable
data class JetonPush(val jeton: String)

/**
 * Les notifications push (H14, Firebase Cloud Messaging) : ce téléphone
 * s'inscrit auprès du site pour le compte connecté, et s'en retire à la
 * déconnexion. Sans configuration Firebase (firebase.properties), tout
 * reste inactif : l'app fonctionne comme avant, la cloche reste relue
 * chaque minute.
 */
class Push(private val contexte: Context, private val api: MoziikApi, private val session: Session, private val portee: CoroutineScope) {
    /** Vrai si l'app a été construite avec les identifiants du projet Firebase. */
    val actif: Boolean = BuildConfig.FIREBASE_APP.isNotBlank() && BuildConfig.FIREBASE_PROJET.isNotBlank()

    /** À appeler au démarrage du processus, avant tout usage de Firebase (pas de google-services.json). */
    fun initialiser() {
        if (!actif || FirebaseApp.getApps(contexte).isNotEmpty()) return
        FirebaseApp.initializeApp(
            contexte,
            FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP)
                .setApiKey(BuildConfig.FIREBASE_CLE)
                .setProjectId(BuildConfig.FIREBASE_PROJET)
                .setGcmSenderId(BuildConfig.FIREBASE_EXPEDITEUR)
                .build(),
        )
        // Le canal existe dès le lancement : on peut le régler dans les paramètres du téléphone
        // avant même la première notification reçue.
        creerCanalNotifications(contexte)
    }

    /** Chaque connexion (et chaque lancement connecté) inscrit ce téléphone : le site met à jour la date de dernière vue. */
    fun suivreSession() {
        if (!actif) return
        portee.launch {
            session.etat.distinctUntilChanged { a, b -> (a as? EtatSession.Connecte)?.utilisateur?.id == (b as? EtatSession.Connecte)?.utilisateur?.id }
                .collect { if (it is EtatSession.Connecte) inscrire() }
        }
    }

    private suspend fun jeton(): String? = try {
        FirebaseMessaging.getInstance().token.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * Inscrit ce téléphone pour le compte connecté. Un échec (pas de réseau au
     * lancement, jeton changé hors connexion) est retenté quelques fois : sinon
     * le site garderait l'ancien jeton jusqu'au prochain lancement, et les
     * notifications n'arriveraient plus. Le jeton n'est jamais écrit dans un journal.
     */
    suspend fun inscrire(jeton: String? = null) {
        if (!actif) return
        val compte = (session.etat.value as? EtatSession.Connecte)?.utilisateur?.id ?: return
        val j = jeton ?: jeton() ?: return
        repeat(ESSAIS) { essai ->
            if (appel { api.inscrireAppareil(AppareilPush(j)) }.isSuccess || essai == ESSAIS - 1) return
            delay(ATTENTE_ESSAI_MS shl essai)
            // Entre-temps déconnecté, ou un autre compte : l'inscription n'a plus lieu d'être.
            if ((session.etat.value as? EtatSession.Connecte)?.utilisateur?.id != compte) return
        }
    }

    /** Firebase a changé le jeton de ce téléphone. */
    fun nouveauJeton(jeton: String) {
        portee.launch { inscrire(jeton) }
    }

    /** Avant la déconnexion, tant que le jeton d'accès vaut encore : ce téléphone ne sonne plus pour ce compte. */
    suspend fun retirer() {
        if (!actif || session.etat.value !is EtatSession.Connecte) return
        val j = jeton() ?: return
        appel { api.retirerAppareil(JetonPush(j)) }
    }

    private companion object {
        const val ESSAIS = 3
        /** 30 secondes, puis 1 minute : le temps qu'un réseau revienne. */
        const val ATTENTE_ESSAI_MS = 30_000L
    }
}
