package com.moziik.app.donnees.reseau

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.serialization.SerializationException

/**
 * Une réponse d'erreur du site. Toutes ses routes passent par withApiErrors
 * (lib/apiError.ts) et répondent `{ "error": "<message en français>" }` :
 * le message est prêt à afficher, sauf les codes techniques (EMAIL_NOT_VERIFIED).
 */
class ErreurApi(val statut: Int, val code: String?) : Exception(code)

private val lecteur = Json { ignoreUnknownKeys = true }

/** Le message `error` d'un corps de réponse, s'il y en a un. */
fun messageDuCorps(corps: String?): String? = try {
    corps?.let { lecteur.parseToJsonElement(it).jsonObject["error"]?.jsonPrimitive?.content }
} catch (e: Exception) {
    null
}

/** Ramène une erreur de Retrofit à une ErreurApi lisible ; les autres passent telles quelles. */
fun versErreurApi(e: Throwable): Throwable = when (e) {
    is HttpException -> ErreurApi(e.code(), messageDuCorps(e.response()?.errorBody()?.string()))
    else -> e
}

/**
 * Un code technique (« EMAIL_NOT_VERIFIED », « Unauthorized ») plutôt qu'une
 * phrase : il ne s'affiche pas tel quel. Les messages du site sont des
 * phrases en français, avec au moins une espace.
 */
private fun lisible(code: String?): String? = code?.trim()?.takeIf { it.isNotEmpty() && it.contains(' ') && it.length <= 300 }

/** Le texte à montrer pour une erreur, quelle qu'elle soit. */
fun messageErreur(e: Throwable): String = when (e) {
    is ErreurApi -> when {
        e.statut == 429 -> lisible(e.code) ?: "Trop de tentatives. Réessaie dans quelques minutes."
        e.statut >= 500 -> "Moziik ne répond pas pour le moment. Réessaie dans un instant."
        else -> lisible(e.code) ?: when (e.statut) {
            401 -> "Ta session a expiré. Reconnecte-toi pour continuer."
            403 -> "Tu n'as pas accès à ce contenu."
            404 -> "Ce contenu n'existe plus ou a été retiré."
            413 -> "Ce fichier est trop volumineux."
            else -> "Une erreur est survenue. Réessaie dans un instant."
        }
    }
    // Avant IOException, dont elle hérite : le réseau répond, mais trop lentement.
    is SocketTimeoutException -> "Moziik met trop de temps à répondre. Réessaie dans un instant."
    is IOException -> "Connexion impossible. Vérifie ton réseau et réessaie."
    // Une réponse qui n'est pas celle attendue (page HTML d'un portail Wi-Fi, corps vide).
    is SerializationException -> "Réponse inattendue de Moziik. Réessaie dans un instant."
    else -> "Une erreur inattendue est survenue."
}
