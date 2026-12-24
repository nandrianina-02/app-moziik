package com.moziik.app.donnees.notifications

import com.moziik.app.donnees.reseau.MoziikApi
import com.moziik.app.donnees.session.appel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Une notification du site (models/Notification.ts). */
@Serializable
data class Avis(
    @SerialName("_id") val id: String,
    /** new_song, new_follower, like, comment, event, payment, message ou system. */
    val type: String = "system",
    val title: String = "",
    val message: String = "",
    /** Chemin du site : /son/…, /evenements/…, /artiste/… */
    val link: String? = null,
    val imageUrl: String? = null,
    val read: Boolean = false,
    val createdAt: String? = null,
    /** « riche » : annonce de la plateforme, mise en forme (AnnonceTexte). */
    val format: String? = null,
) {
    val riche: Boolean get() = format == "riche"
}

@Serializable
data class PageAvis(
    val notifications: List<Avis> = emptyList(),
    val hasMore: Boolean = false,
    /** Toutes les non lues du compte, pas seulement celles de la page ; absent d'un site plus ancien. */
    val unreadCount: Int? = null,
)

/**
 * Les notifications du compte (H, NotificationsProvider.tsx) : la liste,
 * paginée par date, et le nombre de non lues pour la cloche. Le site n'a
 * pas de temps réel : la coquille relit la première page chaque minute
 * tant que l'app est à l'écran.
 */
class Notifications(private val api: MoziikApi) {
    private val _liste = MutableStateFlow<List<Avis>?>(null)
    /** Null tant que rien n'est chargé. */
    val liste: StateFlow<List<Avis>?> = _liste.asStateFlow()

    private val _encore = MutableStateFlow(false)
    val encore: StateFlow<Boolean> = _encore.asStateFlow()

    private val _nonLues = MutableStateFlow(0)
    /**
     * Le compte de la cloche : le total donné par le site quand il le donne,
     * sinon les non lues parmi les pages chargées (site plus ancien).
     */
    val nonLues: StateFlow<Int> = _nonLues.asStateFlow()

    /**
     * Le total des non lues lu au site (`unreadCount`), tenu à jour entre deux
     * relectures par les gestes faits ici. Null quand le site ne le donne pas :
     * on retombe alors sur le compte des pages chargées.
     */
    @Volatile private var totalSite: Int? = null

    private fun recompter() {
        _nonLues.value = totalSite ?: _liste.value.orEmpty().count { !it.read }
    }

    private fun publier(liste: List<Avis>) {
        _liste.value = liste
        recompter()
    }

    /** Une non lue de moins dans le total du site, s'il est connu. */
    private fun retirerDuTotal() {
        totalSite = totalSite?.let { (it - 1).coerceAtLeast(0) }
    }

    /**
     * Relit la première page ; une panne garde la dernière liste connue.
     * Les pages plus anciennes déjà chargées restent à la suite : sinon la
     * relecture de chaque minute, ou le retour d'une fiche, ramenait la liste
     * à vingt avis et faisait perdre la place de qui était descendu plus bas.
     */
    suspend fun actualiser(): Result<Unit> = appel { api.notifications(null) }.map {
        val page = it.notifications
        val frontiere = page.lastOrNull()?.createdAt
        val anciennes = if (it.hasMore && frontiere != null) {
            _liste.value.orEmpty().filter { a -> (a.createdAt ?: "") < frontiere && page.none { n -> n.id == a.id } }
        } else {
            emptyList()
        }
        totalSite = it.unreadCount
        publier(page + anciennes)
        // Avec des pages anciennes gardées, « encore » est celui de la dernière d'entre elles.
        if (anciennes.isEmpty()) _encore.value = it.hasMore
    }

    /** La page suivante, à partir de la plus ancienne déjà chargée. */
    suspend fun suite(): Result<Unit> {
        val avant = _liste.value?.lastOrNull()?.createdAt ?: return Result.success(Unit)
        return appel { api.notifications(avant) }.map { page ->
            totalSite = page.unreadCount
            publier(_liste.value.orEmpty() + page.notifications.filter { n -> _liste.value.orEmpty().none { it.id == n.id } })
            _encore.value = page.hasMore
        }
    }

    /** Lue dès qu'on l'ouvre : affichée tout de suite, confirmée au site ensuite. */
    /*
     * Liste pas encore chargée : rien à corriger à l'écran. Publier une liste
     * vide aurait fait passer « en chargement » pour « aucune notification ».
     */
    suspend fun marquerLue(id: String) {
        val connue = _liste.value?.firstOrNull { it.id == id }
        if (connue?.read == false) retirerDuTotal()
        _liste.value?.let { liste -> publier(liste.map { if (it.id == id) it.copy(read = true) else it }) }
        val reponse = appel { api.notificationLue(id) }
        // Touchée depuis un push avant que la liste ne la montre : on ne savait
        // pas si elle comptait parmi les non lues ; le site redonne le compte juste.
        if (connue == null && reponse.isSuccess) actualiser()
    }

    suspend fun toutMarquerLu(): Result<Unit> {
        val avant = _liste.value
        val totalAvant = totalSite
        if (totalSite != null) totalSite = 0
        avant?.let { liste -> publier(liste.map { it.copy(read = true) }) } ?: recompter()
        return appel { api.notificationsToutesLues() }.onFailure {
            totalSite = totalAvant
            avant?.let(::publier) ?: recompter()
        }
    }

    suspend fun supprimer(id: String): Result<Unit> {
        val avant = _liste.value
        val totalAvant = totalSite
        if (avant?.firstOrNull { it.id == id }?.read == false) retirerDuTotal()
        avant?.let { liste -> publier(liste.filter { it.id != id }) }
        return appel { api.supprimerNotification(id) }.onFailure {
            totalSite = totalAvant
            avant?.let(::publier)
        }
    }

    suspend fun toutSupprimer(): Result<Unit> {
        val avant = _liste.value
        val totalAvant = totalSite
        if (totalSite != null) totalSite = 0
        publier(emptyList())
        _encore.update { false }
        return appel { api.supprimerNotifications() }.onFailure {
            totalSite = totalAvant
            avant?.let(::publier) ?: recompter()
        }
    }

    /** Déconnexion : rien du compte précédent ne reste affiché. */
    fun oublier() {
        _liste.value = null
        totalSite = null
        _nonLues.value = 0
        _encore.value = false
    }
}
