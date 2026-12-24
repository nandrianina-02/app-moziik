package com.moziik.app.donnees.compte

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.moziik.app.BuildConfig
import com.moziik.app.MainActivity
import com.moziik.app.R
import com.moziik.app.donnees.push.EXTRA_LIEN
import com.moziik.app.ui.LIEN_MISE_A_JOUR
import com.moziik.app.ui.LIEN_MISE_A_JOUR_PRETE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Où en est le téléchargement de la nouvelle version, tel que l'interface l'affiche. */
sealed interface EtatMiseAJour {
    data object Repos : EtatMiseAJour

    /** `avancement` de 0 à 1, ou -1 tant que la taille est inconnue. */
    data class EnCours(val version: String, val avancement: Float) : EtatMiseAJour

    data class Prete(val version: String, val fichier: File) : EtatMiseAJour

    data class Echec(val version: String, val adresse: String, val tailleMo: Double?) : EtatMiseAJour
}

/** Le canal des téléchargements de titres (AvisTelechargement) : discret, sans son. */
private const val CANAL_AVANCEMENT = "moziik_telechargements"
/** Le canal « Mises à jour » de VerificationMiseAJour : la version prête s'y annonce. */
private const val CANAL_PRETE = "moziik_mises_a_jour"
private const val NOTIF_AVANCEMENT = 4_202
private const val NOTIF_PRETE = 4_201
// Codes distincts des PendingIntent : à code égal, Android les confond et garde le dernier lien.
private const val INTENTION_ECHEC = 4_203
private const val INTENTION_PRETE = 4_204
private const val TRAVAIL = "telechargement-mise-a-jour"
private const val CLE_ADRESSE = "adresse"
private const val CLE_VERSION = "version"
private const val CLE_TAILLE = "taille"
/** Trois essais en tout : au-delà, la coupure n'est plus passagère et la personne est prévenue. */
private const val ESSAIS = 3

/**
 * La mise à jour téléchargée dans l'app, comme dans Finday, au lieu d'être confiée au
 * navigateur : le fichier arrive en arrière-plan, avec une notification d'avancement,
 * puis Android propose de l'installer. Le téléchargement est un travail WorkManager au
 * premier plan : il continue l'écran éteint ou l'app fermée, et reprend là où il s'était
 * arrêté (en-tête Range) après une coupure.
 *
 * L'installation reste un geste de la personne : Android affiche sa propre confirmation.
 */
object InstallationMiseAJour {
    private val _etat = MutableStateFlow<EtatMiseAJour>(EtatMiseAJour.Repos)
    val etat: StateFlow<EtatMiseAJour> = _etat.asStateFlow()

    internal fun publier(e: EtatMiseAJour) {
        _etat.value = e
    }

    private fun dossier(contexte: Context) = File(contexte.cacheDir, "maj").apply { mkdirs() }

    /** Un fichier par version : une version déjà téléchargée ne l'est jamais deux fois. */
    internal fun fichier(contexte: Context, version: String) = File(dossier(contexte), "moziik-$version.apk")

    internal fun partiel(contexte: Context, version: String) = File(dossier(contexte), "moziik-$version.apk.part")

    /**
     * Le fichier de cette version, complet et lisible, ou null. Android le relit : même
     * paquet que l'app et même version, sinon il ne compte pas (tronqué, ou autre version).
     */
    fun apkPret(contexte: Context, version: String): File? {
        val f = fichier(contexte, version)
        if (!f.isFile || f.length() == 0L) return null
        val info = runCatching { contexte.packageManager.getPackageArchiveInfo(f.path, 0) }.getOrNull() ?: return null
        return f.takeIf { info.packageName == contexte.packageName && info.versionName == version }
    }

    /**
     * Au lancement : les fichiers d'une version déjà installée (ou plus ancienne) ne servent
     * plus ; celui d'une version plus récente, complet, redevient « prête à installer ».
     */
    fun reprendre(contexte: Context) {
        runCatching {
            dossier(contexte).listFiles()?.forEach { f ->
                val version = Regex("^moziik-(.+)\\.apk(\\.part)?$").find(f.name)?.groupValues?.get(1) ?: return@forEach
                if (!plusRecente(version, BuildConfig.VERSION_NAME)) {
                    f.delete()
                } else if (!f.name.endsWith(".part") && _etat.value == EtatMiseAJour.Repos) {
                    apkPret(contexte, version)?.let { _etat.value = EtatMiseAJour.Prete(version, it) }
                }
            }
        }
    }

    /** Lance (ou laisse continuer) le téléchargement de [v] en arrière-plan. */
    fun lancer(contexte: Context, v: VersionDisponible) {
        apkPret(contexte, v.version)?.let {
            _etat.value = EtatMiseAJour.Prete(v.version, it)
            return
        }
        val deja = _etat.value
        if (deja is EtatMiseAJour.EnCours && deja.version == v.version) return
        _etat.value = EtatMiseAJour.EnCours(v.version, -1f)
        val requete = OneTimeWorkRequestBuilder<TravailMiseAJour>()
            .setInputData(workDataOf(CLE_ADRESSE to v.adresse, CLE_VERSION to v.version, CLE_TAILLE to (v.tailleMo ?: -1.0)))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // REPLACE : une version plus récente remplace un téléchargement resté sur l'ancienne.
        WorkManager.getInstance(contexte).enqueueUniqueWork(TRAVAIL, ExistingWorkPolicy.REPLACE, requete)
    }

    /** Arrête le téléchargement et efface ce qui était déjà reçu. */
    fun annuler(contexte: Context) {
        WorkManager.getInstance(contexte).cancelUniqueWork(TRAVAIL)
        (_etat.value as? EtatMiseAJour.EnCours)?.let { partiel(contexte, it.version).delete() }
        _etat.value = EtatMiseAJour.Repos
        NotificationManagerCompat.from(contexte).cancel(NOTIF_AVANCEMENT)
    }

    /** Android demande, une seule fois, d'autoriser Moziik à installer des applications. */
    fun peutInstaller(contexte: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || contexte.packageManager.canRequestPackageInstalls()

    fun ouvrirAutorisation(contexte: Context) {
        runCatching {
            contexte.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${contexte.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /**
     * Ouvre l'installateur d'Android sur le fichier. Faux si l'autorisation manque (la page
     * des réglages s'ouvre alors) ou si aucun installateur ne répond.
     */
    fun installer(contexte: Context, apk: File): Boolean {
        if (!peutInstaller(contexte)) {
            ouvrirAutorisation(contexte)
            return false
        }
        val uri = FileProvider.getUriForFile(contexte, "${contexte.packageName}.partage", apk)
        return runCatching {
            contexte.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }

    internal fun ouvrirApp(contexte: Context, lien: String, code: Int): PendingIntent = PendingIntent.getActivity(
        contexte,
        code,
        Intent(contexte, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_LIEN, lien),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    internal fun notificationsAutorisees(contexte: Context): Boolean =
        (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(contexte, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) && NotificationManagerCompat.from(contexte).areNotificationsEnabled()

    internal fun canaux(contexte: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val gestion = contexte.getSystemService(NotificationManager::class.java) ?: return
        if (gestion.getNotificationChannel(CANAL_AVANCEMENT) == null) {
            gestion.createNotificationChannel(
                NotificationChannel(CANAL_AVANCEMENT, contexte.getString(R.string.canal_telechargements), NotificationManager.IMPORTANCE_LOW),
            )
        }
        if (gestion.getNotificationChannel(CANAL_PRETE) == null) {
            gestion.createNotificationChannel(
                NotificationChannel(CANAL_PRETE, contexte.getString(R.string.canal_mises_a_jour), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }
}

/**
 * Le téléchargement lui-même. Au premier plan (type dataSync) : Android ne l'arrête pas
 * quand l'app passe en arrière-plan, et sa notification montre l'avancement.
 */
class TravailMiseAJour(contexte: Context, parametres: WorkerParameters) : CoroutineWorker(contexte, parametres) {
    private val version = inputData.getString(CLE_VERSION).orEmpty()
    private val adresse = inputData.getString(CLE_ADRESSE).orEmpty()
    private val tailleMo = inputData.getDouble(CLE_TAILLE, -1.0).takeIf { it > 0 }

    override suspend fun getForegroundInfo(): ForegroundInfo = infos(-1f)

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (version.isBlank() || adresse.isBlank()) return Result.failure()
        InstallationMiseAJour.canaux(ctx)
        // Refusé par Android (lancé depuis l'arrière-plan, Android 12 et plus) : le travail
        // continue sans notification d'avancement, il n'échoue pas pour autant.
        runCatching { setForeground(infos(-1f)) }
        InstallationMiseAJour.publier(EtatMiseAJour.EnCours(version, -1f))
        val fichier = try {
            telecharger(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Coupure passagère : WorkManager relance avec un délai croissant, le morceau
            // déjà reçu est gardé et la reprise demande seulement la suite.
            if (runAttemptCount + 1 < ESSAIS) return Result.retry()
            null
        }
        NotificationManagerCompat.from(ctx).cancel(NOTIF_AVANCEMENT)
        if (fichier == null) {
            InstallationMiseAJour.publier(EtatMiseAJour.Echec(version, adresse, tailleMo))
            annoncer(
                ctx,
                "Le téléchargement de Moziik $version a échoué",
                "Touche pour réessayer.",
                InstallationMiseAJour.ouvrirApp(ctx, LIEN_MISE_A_JOUR, INTENTION_ECHEC),
            )
            return Result.failure()
        }
        InstallationMiseAJour.publier(EtatMiseAJour.Prete(version, fichier))
        annoncer(
            ctx,
            "Moziik $version est prête",
            "Touche pour l'installer. Ton compte et tes téléchargements sont gardés.",
            InstallationMiseAJour.ouvrirApp(ctx, LIEN_MISE_A_JOUR_PRETE, INTENTION_PRETE),
        )
        return Result.success()
    }

    /** Le fichier complet et vérifié, null s'il est illisible ; IOException sur une coupure. */
    private suspend fun telecharger(ctx: Context): File? = withContext(Dispatchers.IO) {
        InstallationMiseAJour.apkPret(ctx, version)?.let { return@withContext it }
        val cible = InstallationMiseAJour.fichier(ctx, version)
        val partiel = InstallationMiseAJour.partiel(ctx, version)
        val deja = if (partiel.isFile) partiel.length() else 0L
        val c = (URL(adresse).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Moziik")
            if (deja > 0) setRequestProperty("Range", "bytes=$deja-")
        }
        try {
            val code = c.responseCode
            // 416 : le morceau gardé n'est plus repris (fichier remplacé entre-temps). Sans
            // l'effacer, chaque essai redemanderait la même plage et resterait bloqué.
            if (code == 416) {
                partiel.delete()
                throw IOException("plage refusée")
            }
            if (code !in 200..299) return@withContext null
            // 206 : le serveur reprend ; 200 : il renvoie tout, on repart de zéro.
            val reprise = code == 206 && deja > 0
            val longueur = c.contentLengthLong
            val total = if (longueur > 0) longueur + (if (reprise) deja else 0L) else -1L
            var lu = if (reprise) deja else 0L
            var dernier = 0L
            c.inputStream.use { entree ->
                FileOutputStream(partiel, reprise).use { sortie ->
                    val tampon = ByteArray(64 * 1024)
                    while (true) {
                        if (isStopped) throw CancellationException("arrêté")
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n)
                        lu += n
                        val maintenant = System.currentTimeMillis()
                        // Une mise à jour par demi-seconde : la notification ne clignote pas.
                        if (maintenant - dernier > 500) {
                            dernier = maintenant
                            val avancement = if (total > 0) lu.toFloat() / total else -1f
                            InstallationMiseAJour.publier(EtatMiseAJour.EnCours(version, avancement))
                            runCatching { setForeground(infos(avancement)) }
                        }
                    }
                }
            }
            if (total > 0 && lu != total) throw IOException("fichier incomplet")
            cible.delete()
            if (!partiel.renameTo(cible)) return@withContext null
            // Complet mais illisible (autre version que celle annoncée) : écarté.
            InstallationMiseAJour.apkPret(ctx, version) ?: run {
                cible.delete()
                null
            }
        } finally {
            c.disconnect()
        }
    }

    private fun infos(avancement: Float): ForegroundInfo {
        val ctx = applicationContext
        InstallationMiseAJour.canaux(ctx)
        val pourcent = (avancement * 100).toInt()
        val avis = NotificationCompat.Builder(ctx, CANAL_AVANCEMENT)
            .setSmallIcon(R.drawable.ic_stat_moziik)
            .setContentTitle("Téléchargement de Moziik $version")
            .setContentText(if (avancement >= 0f) "$pourcent %" else "Préparation…")
            .setProgress(100, pourcent.coerceIn(0, 100), avancement < 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(InstallationMiseAJour.ouvrirApp(ctx, LIEN_MISE_A_JOUR, NOTIF_AVANCEMENT))
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_AVANCEMENT, avis, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_AVANCEMENT, avis)
        }
    }

    // L'autorisation est vérifiée juste avant : lint ne suit pas la vérification à travers la fonction.
    @SuppressLint("MissingPermission")
    private fun annoncer(ctx: Context, titre: String, texte: String, ouvrir: PendingIntent) {
        if (!InstallationMiseAJour.notificationsAutorisees(ctx)) return
        val avis = NotificationCompat.Builder(ctx, CANAL_PRETE)
            .setSmallIcon(R.drawable.ic_stat_moziik)
            .setContentTitle(titre)
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIF_PRETE, avis) }
    }
}
