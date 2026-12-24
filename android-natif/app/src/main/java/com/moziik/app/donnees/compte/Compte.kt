package com.moziik.app.donnees.compte

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.moziik.app.donnees.reseau.JsonMoziik
import com.moziik.app.donnees.reseau.MoziikApi
import com.moziik.app.theme.PreferenceTheme
import com.moziik.app.donnees.session.appel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException

// ------------------------------------------------------------ Formes de l'API

/** Le thème tel que le site le stocke (lib/theme.ts) : couleurs #RRGGBB, rayon en pixels. */
@Serializable
data class ThemeSite(
    val preset: String = "moziik",
    val mode: String = "dark",
    val accent: String = "#FF6B4A",
    val backgroundDark: String = "#0D0F1A",
    val backgroundLight: String = "#FBF9F4",
    val secondary: String = "#3DDC97",
    val warning: String = "#FBBF24",
    val radius: Int = 12,
)

/** Le thème du site dans la forme de la palette de l'app (theme/Palette.kt, portage de lib/theme.ts). */
fun ThemeSite.versPreference() = PreferenceTheme(
    preset = preset,
    mode = when (mode) {
        "light" -> com.moziik.app.theme.ChoixMode.CLAIR
        "system" -> com.moziik.app.theme.ChoixMode.SYSTEME
        else -> com.moziik.app.theme.ChoixMode.SOMBRE
    },
    accent = accent,
    fondSombre = backgroundDark,
    fondClair = backgroundLight,
    secondaire = secondary,
    alerte = warning,
    rayon = radius,
)

fun themeDepuisJson(json: String): PreferenceTheme? =
    runCatching { JsonMoziik.decodeFromString(ThemeSite.serializer(), json).versPreference() }.getOrNull()

@Serializable
data class ConfigurationTheme(val theme: ThemeSite? = null)

@Serializable
data class ThemesCompte(val theme: ThemeSite? = null, val siteTheme: ThemeSite? = null, val hasPremium: Boolean = false)

@Serializable
data class Abonnement(
    val plan: String = "free",
    val amount: Double? = null,
    val currency: String? = null,
    val paymentMethod: String? = null,
    val status: String = "active",
    val startedAt: String? = null,
    val currentPeriodEnd: String? = null,
)

@Serializable
data class EtatAbonnement(val subscription: Abonnement? = null, val hasPremium: Boolean = false)

@Serializable
data class Appareil(val id: String, val device: String = "Appareil inconnu", val createdAt: String? = null, val expiresAt: String? = null)

@Serializable
data class Appareils(val devices: List<Appareil> = emptyList())

@Serializable
data class ChangementMotDePasse(val currentPassword: String? = null, val newPassword: String)

/** `phone` : une chaîne vide retire le numéro (app/api/me/profile du site). Absent, il n'est pas touché. */
@Serializable
data class ModificationProfil(val name: String? = null, val username: String? = null, val avatarUrl: String? = null, val phone: String? = null)

/**
 * Une entrée de l'historique d'activité (lib/activite.ts du site). Valeurs par
 * défaut partout : une entrée incomplète s'affiche sans faire tomber la page.
 */
@Serializable
data class EntreeActivite(
    @SerialName("_id") val id: String = "",
    /** ecoute, commentaire, playlist, publication, evenement, abonnement, connexion, support. */
    val type: String = "",
    /** Date ISO : elle ordonne le fil et sert de curseur pour la page suivante. */
    val at: String = "",
    val titre: String = "",
    val detail: String? = null,
    /** Chemin du site (/son/…, /playlist/…, /evenements/…), absent si le contenu a disparu. */
    val href: String? = null,
    val coverUrl: String? = null,
)

@Serializable
data class PageActivite(val entrees: List<EntreeActivite> = emptyList(), val encore: Boolean = false)

@Serializable
data class ChoixUnivers(val univers: String)

@Serializable
data class ChoixMode(val mode: String)

@Serializable
data class ModeCourant(val mode: String? = null)

// ------------------------------------------------------------ Le compte

/**
 * Les réglages du compte connecté (domaines A, B et C) : préférences,
 * sécurité, abonnement. `premium` est lu une fois et partagé ; une panne
 * réseau le laisse à faux (C1).
 */
class Compte(private val api: MoziikApi) {
    private val _premium = MutableStateFlow(false)
    val premium: StateFlow<Boolean> = _premium.asStateFlow()

    suspend fun abonnement(): EtatAbonnement = appel { api.abonnement() }.getOrThrow().also { _premium.value = it.hasPremium }

    suspend fun actualiserPremium() {
        appel { api.abonnement().hasPremium }.onSuccess { _premium.value = it }.onFailure { _premium.value = false }
    }

    fun oublierPremium() {
        _premium.value = false
    }

    suspend fun appareils(): List<Appareil> = appel { api.appareils().devices }.getOrThrow()

    suspend fun deconnecterAppareil(id: String) {
        appel { api.deconnecterAppareil(id) }.getOrThrow()
    }

    /** Ferme toutes les sessions, y compris celle-ci (B12). */
    suspend fun toutFermer() {
        appel { api.fermerToutesLesSessions() }.getOrThrow()
    }

    suspend fun changerMotDePasse(actuel: String?, nouveau: String) {
        appel { api.changerMotDePasse(ChangementMotDePasse(actuel?.ifEmpty { null }, nouveau)) }.getOrThrow()
    }

    /** `telephone` : null le laisse tel quel, une chaîne vide le retire. */
    suspend fun modifierProfil(nom: String?, nomUtilisateur: String?, telephone: String? = null) {
        appel { api.modifierProfil(ModificationProfil(nom?.trim(), nomUtilisateur?.trim()?.lowercase(), phone = telephone?.trim())) }.getOrThrow()
    }

    /**
     * Supprime le compte et tout ce qui lui appartient (DELETE /api/me). Le site
     * refuse en 409 tant qu'un abonnement par carte court : la suppression
     * n'arrêterait pas le prélèvement.
     */
    suspend fun supprimerCompte() {
        appel { api.supprimerCompte() }.getOrThrow()
    }

    /**
     * La copie des données du compte, en JSON (GET /api/me/export), telle que le
     * site l'écrit. Un corps qui n'est pas du JSON (portail Wi-Fi, page d'erreur
     * rendue en 200) est refusé plutôt qu'enregistré comme s'il était l'export.
     */
    suspend fun exporterDonnees(): ByteArray {
        val corps = appel { api.exporterDonnees() }.getOrThrow()
        return withContext(Dispatchers.IO) {
            corps.use { c ->
                val json = c.contentType()?.toString().orEmpty().contains("json")
                val octets = c.bytes()
                val debut = octets.firstOrNull { it > ' '.code.toByte() }
                if (!json || debut != '{'.code.toByte()) throw SerializationException("Export illisible")
                octets
            }
        }
    }

    /** Une page de l'historique d'activité, du plus récent au plus ancien ; `avant` : date de la dernière entrée déjà lue. */
    suspend fun activite(avant: String?, type: String?, limite: Int = 30): PageActivite =
        appel { api.activite(avant, type, limite) }.getOrThrow()

    /** `adresse` : `/media/<fichierId>` d'une photo déjà envoyée (dossier avatars). */
    suspend fun changerPhoto(adresse: String) {
        appel { api.modifierProfil(ModificationProfil(avatarUrl = adresse)) }.getOrThrow()
    }

    suspend fun changerUnivers(univers: String) {
        appel { api.changerUnivers(ChoixUnivers(univers)) }.getOrThrow()
    }

    suspend fun mode(): String? = appel { api.mode().mode }.getOrNull()

    suspend fun changerMode(mode: String) {
        appel { api.changerMode(ChoixMode(mode)) }.getOrThrow()
    }

    /** Le thème appliqué : le thème personnel d'un abonné s'il en a un, sinon celui du site (A5). */
    suspend fun themeApplique(connecte: Boolean): ThemeSite? {
        if (connecte) {
            appel { api.themes() }.getOrNull()?.let { t -> return if (t.hasPremium && t.theme != null) t.theme else t.siteTheme }
        }
        return appel { api.themeDuSite().theme }.getOrNull()
    }
}

// ------------------------------------------------------------ Export des données

/** Où l'export a fini. */
sealed interface ExportEnregistre {
    /** Dans le dossier Téléchargements du téléphone, sous ce nom (Android le renomme s'il existe déjà). */
    data class Telechargements(val nom: String) : ExportEnregistre
    /** Avant Android 10 : écrit dans le cache, prêté au partage système pour que la personne choisisse où le garder. */
    data class APartager(val uri: Uri) : ExportEnregistre
}

/**
 * Range l'export. Android 10 et plus : MediaStore, dans Téléchargements, sans
 * aucune autorisation. Avant, écrire dans Téléchargements demanderait l'accès
 * à tout le stockage : le fichier passe plutôt par le dossier de partage du
 * cache (FileProvider `.partage`, déjà déclaré pour les cartes de partage).
 */
suspend fun enregistrerExport(contexte: Context, octets: ByteArray, nom: String): ExportEnregistre = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolveur = contexte.contentResolver
        val valeurs = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nom)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // Caché aux autres applications tant qu'il n'est pas écrit en entier.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolveur.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valeurs) ?: throw IOException("Téléchargements inaccessible")
        try {
            val flux = resolveur.openOutputStream(uri) ?: throw IOException("Écriture impossible")
            flux.use { it.write(octets) }
            resolveur.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // Pas de fichier à moitié écrit laissé dans Téléchargements.
            runCatching { resolveur.delete(uri, null, null) }
            throw e
        }
        val reel = runCatching {
            resolveur.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        ExportEnregistre.Telechargements(reel ?: nom)
    } else {
        val dossier = File(contexte.cacheDir, "partage").apply { mkdirs() }
        // Un export précédent ne reste pas dans le cache : ce sont des données personnelles.
        dossier.listFiles()?.filter { it.name.startsWith("moziik-donnees-") }?.forEach { it.delete() }
        val fichier = File(dossier, nom)
        fichier.writeBytes(octets)
        ExportEnregistre.APartager(FileProvider.getUriForFile(contexte, "${contexte.packageName}.partage", fichier))
    }
}

// ------------------------------------------------------------ Réglages de l'appareil

/**
 * Ce qui se règle sur l'appareil seulement, sans le compte : qualité
 * d'écoute, économie de données, mode clair ou sombre, et le dernier thème
 * connu pour un affichage immédiat au lancement (spécification 5.7, A5).
 */
class ReglagesAppareil(private val contexte: Context) {
    private val preferences = contexte.getSharedPreferences("reglages", Context.MODE_PRIVATE)

    private val _qualite = MutableStateFlow(preferences.getString("qualite", "high") ?: "high")
    /** low, medium ou high : un souhait, plafonné par le site selon l'abonnement. */
    val qualite: StateFlow<String> = _qualite.asStateFlow()

    private val _economie = MutableStateFlow(preferences.getString("economie", "auto") ?: "auto")
    /** auto, toujours ou jamais. */
    val economie: StateFlow<String> = _economie.asStateFlow()

    private val _apparence = MutableStateFlow(preferences.getString("apparence", null))
    /** clair, sombre, systeme, ou null pour suivre le thème du site. */
    val apparence: StateFlow<String?> = _apparence.asStateFlow()

    fun choisirQualite(q: String) = ecrire("qualite", q).also { _qualite.value = q }
    fun choisirEconomie(e: String) = ecrire("economie", e).also { _economie.value = e }
    fun choisirApparence(a: String?) = ecrire("apparence", a).also { _apparence.value = a }

    private val _noirProfond = MutableStateFlow(preferences.getBoolean("noirProfond", false))
    /** Fond noir pur en mode sombre (écrans OLED). */
    val noirProfond: StateFlow<Boolean> = _noirProfond.asStateFlow()

    fun choisirNoirProfond(oui: Boolean) {
        preferences.edit().putBoolean("noirProfond", oui).apply()
        _noirProfond.value = oui
    }

    private val _suite = MutableStateFlow(preferences.getString("suite", "ambiance") ?: "ambiance")
    /** Ce qui suit une file finie : ambiance, rythme, artiste, decouverte, populaires ou arret (lecteur/Prolongement.kt). */
    val suite: StateFlow<String> = _suite.asStateFlow()

    fun choisirSuite(cle: String) = ecrire("suite", cle).also { _suite.value = cle }

    // Une app déjà utilisée (thème du site déjà gardé) ne repasse pas par l'accueil guidé après une mise à jour.
    private val _accueilFait = MutableStateFlow(preferences.getBoolean("accueilFait", false) || preferences.contains("theme"))
    /** Le premier lancement guidé est passé (univers et genres choisis, ou passé). */
    val accueilFait: StateFlow<Boolean> = _accueilFait.asStateFlow()

    fun terminerAccueil() {
        preferences.edit().putBoolean("accueilFait", true).apply()
        _accueilFait.value = true
    }

    private val _genresPreferes = MutableStateFlow(preferences.getStringSet("genresPreferes", emptySet())?.toSet() ?: emptySet())
    /** Les genres choisis par l'auditeur : leurs sélections passent en tête de l'accueil. */
    val genresPreferes: StateFlow<Set<String>> = _genresPreferes.asStateFlow()

    fun choisirGenres(genres: Set<String>) {
        preferences.edit().putStringSet("genresPreferes", genres).apply()
        _genresPreferes.value = genres
    }

    /** L'univers choisi sans compte : le site le garde dans un cookie, que l'app n'a pas. */
    var universVisiteur: String?
        get() = preferences.getString("universVisiteur", null)
        set(v) = ecrire("universVisiteur", v)

    private val _universSuitEcoute = MutableStateFlow(preferences.getBoolean("universSuitEcoute", true))
    /** L'univers bascule de lui-même vers celui des titres qu'on écoute vraiment. */
    val universSuitEcoute: StateFlow<Boolean> = _universSuitEcoute.asStateFlow()

    fun choisirUniversSuitEcoute(oui: Boolean) {
        preferences.edit().putBoolean("universSuitEcoute", oui).apply()
        _universSuitEcoute.value = oui
    }

    private val _basses = MutableStateFlow(preferences.getString("basses", "off") ?: "off")
    /** Le niveau du Bass Boost (lecteur/BassBoost.kt), propre à l'appareil comme sur le site. */
    val basses: StateFlow<String> = _basses.asStateFlow()

    fun choisirBasses(cle: String) = ecrire("basses", cle).also { _basses.value = cle }

    private val _bassesPuissance = MutableStateFlow(preferences.getFloat("bassesPuissance", 9f))
    /** Le niveau Personnalisé : puissance du grave, de 0 à 14 dB. */
    val bassesPuissance: StateFlow<Float> = _bassesPuissance.asStateFlow()

    private val _bassesHarmoniques = MutableStateFlow(preferences.getFloat("bassesHarmoniques", 0.25f))
    /** Le niveau Personnalisé : part des harmoniques de basse, de 0 à 1. */
    val bassesHarmoniques: StateFlow<Float> = _bassesHarmoniques.asStateFlow()

    fun choisirBassesPerso(puissance: Float, harmoniques: Float) {
        preferences.edit().putFloat("bassesPuissance", puissance).putFloat("bassesHarmoniques", harmoniques).apply()
        _bassesPuissance.value = puissance
        _bassesHarmoniques.value = harmoniques
    }

    private val _volumeEgal = MutableStateFlow(preferences.getBoolean("volumeEgal", true))
    /** Les titres forts sont ramenés au niveau des autres (lecteur/Volume.kt). */
    val volumeEgal: StateFlow<Boolean> = _volumeEgal.asStateFlow()

    fun choisirVolumeEgal(oui: Boolean) {
        preferences.edit().putBoolean("volumeEgal", oui).apply()
        _volumeEgal.value = oui
    }

    private val _fondu = MutableStateFlow(preferences.getInt("fondu", 0))
    /** Durée du fondu entre deux titres, en secondes (0 : aucun). */
    val fondu: StateFlow<Int> = _fondu.asStateFlow()

    fun choisirFondu(secondes: Int) {
        preferences.edit().putInt("fondu", secondes).apply()
        _fondu.value = secondes
    }

    private val _mixHebdo = MutableStateFlow(preferences.getBoolean("mixHebdo", false))
    /** Une sélection « Pour toi » téléchargée chaque semaine en Wi-Fi (Premium). */
    val mixHebdo: StateFlow<Boolean> = _mixHebdo.asStateFlow()

    fun choisirMixHebdo(oui: Boolean) {
        preferences.edit().putBoolean("mixHebdo", oui).apply()
        _mixHebdo.value = oui
    }

    // Le réveil musical (lecteur/Reveil.kt).
    private val _reveilActif = MutableStateFlow(preferences.getBoolean("reveilActif", false))
    val reveilActif: StateFlow<Boolean> = _reveilActif.asStateFlow()
    private val _reveilMinutes = MutableStateFlow(preferences.getInt("reveilMinutes", 7 * 60))
    /** L'heure du réveil, en minutes depuis minuit. */
    val reveilMinutes: StateFlow<Int> = _reveilMinutes.asStateFlow()
    private val _reveilJours = MutableStateFlow(
        preferences.getStringSet("reveilJours", setOf("1", "2", "3", "4", "5"))?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet(),
    )
    /** Les jours du réveil, lundi = 1 … dimanche = 7. */
    val reveilJours: StateFlow<Set<Int>> = _reveilJours.asStateFlow()
    private val _reveilSource = MutableStateFlow(preferences.getString("reveilSource", "bande-son") ?: "bande-son")
    /** bande-son, aimes ou telechargements. */
    val reveilSource: StateFlow<String> = _reveilSource.asStateFlow()

    fun choisirReveil(actif: Boolean, minutes: Int, jours: Set<Int>, source: String) {
        preferences.edit()
            .putBoolean("reveilActif", actif)
            .putInt("reveilMinutes", minutes)
            .putStringSet("reveilJours", jours.map { it.toString() }.toSet())
            .putString("reveilSource", source)
            .apply()
        _reveilActif.value = actif
        _reveilMinutes.value = minutes
        _reveilJours.value = jours
        _reveilSource.value = source
    }

    private val _autoAimes = MutableStateFlow(preferences.getBoolean("autoAimes", false))
    /** Garder d'office hors connexion les titres aimés, en Wi-Fi seulement (Premium). */
    val autoAimes: StateFlow<Boolean> = _autoAimes.asStateFlow()

    fun choisirAutoAimes(oui: Boolean) {
        preferences.edit().putBoolean("autoAimes", oui).apply()
        _autoAimes.value = oui
    }

    private val _wifiSeulement = MutableStateFlow(preferences.getBoolean("wifiSeulement", false))
    /** Les téléchargements attendent un réseau non facturé (spécification 6.2). */
    val wifiSeulement: StateFlow<Boolean> = _wifiSeulement.asStateFlow()

    fun choisirWifiSeulement(oui: Boolean) {
        preferences.edit().putBoolean("wifiSeulement", oui).apply()
        _wifiSeulement.value = oui
    }

    var themeGarde: String?
        get() = preferences.getString("theme", null)
        set(valeur) = ecrire("theme", valeur)

    private fun ecrire(cle: String, valeur: String?) {
        preferences.edit().putString(cle, valeur).apply()
    }

    /**
     * La qualité réellement demandée : 64 kb/s quand l'économie s'applique,
     * c'est-à-dire toujours, ou en automatique sur un réseau facturé à la
     * consommation ou avec l'économiseur de données d'Android. Un réseau
     * inconnu n'est jamais traité comme mobile (5.7).
     */
    fun qualiteEffective(): String {
        val economise = when (_economie.value) {
            "toujours" -> true
            "jamais" -> false
            else -> reseauFacture()
        }
        return if (economise) "low" else _qualite.value
    }

    fun economieActive(): Boolean = qualiteEffective() == "low" && _qualite.value != "low"

    /** Un réseau joignable, quel qu'il soit. */
    fun reseauDisponible(): Boolean {
        val connectivite = contexte.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            return connectivite.activeNetworkInfo?.isConnected == true
        }
        val capacites = connectivite.getNetworkCapabilities(connectivite.activeNetwork ?: return false) ?: return false
        return capacites.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun reseauFacture(): Boolean {
        val connectivite = contexte.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            connectivite.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        ) {
            return true
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return connectivite.isActiveNetworkMetered
        val capacites = connectivite.getNetworkCapabilities(connectivite.activeNetwork ?: return false) ?: return false
        return capacites.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            !capacites.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
