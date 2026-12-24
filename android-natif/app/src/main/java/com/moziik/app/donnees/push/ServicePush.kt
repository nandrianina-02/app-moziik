package com.moziik.app.donnees.push

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.moziik.app.MainActivity
import com.moziik.app.MoziikApplication
import com.moziik.app.R
import kotlinx.coroutines.launch

/** Canal à part : on règle les notifications du compte sans toucher à celles de la lecture ni des téléchargements. */
private const val CANAL = "moziik_notifications"

/** L'extra de l'intention qui ouvre l'app sur la page dont parle la notification. */
const val EXTRA_LIEN = "com.moziik.app.LIEN"

/** L'identifiant en base de la notification touchée (`notificationId` du push), pour la marquer lue. */
const val EXTRA_NOTIFICATION = "com.moziik.app.NOTIFICATION"

/** Le canal des notifications du compte, créé une fois ; le recréer ne change pas les réglages de la personne. */
fun creerCanalNotifications(contexte: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val gestion = contexte.getSystemService(NotificationManager::class.java) ?: return
    if (gestion.getNotificationChannel(CANAL) == null) {
        gestion.createNotificationChannel(NotificationChannel(CANAL, contexte.getString(R.string.canal_notifications), NotificationManager.IMPORTANCE_DEFAULT))
    }
}

/**
 * Les messages push du site (lib/push.ts) : des données seules, que l'app
 * affiche elle-même, avec son canal, son icône et le lien à ouvrir.
 */
class ServicePush : FirebaseMessagingService() {
    private val conteneur get() = (application as MoziikApplication).conteneur

    override fun onNewToken(token: String) {
        conteneur.push.nouveauJeton(token)
    }

    // L'autorisation d'Android 13 est vérifiée juste avant : lint ne suit pas la vérification.
    @SuppressLint("MissingPermission")
    override fun onMessageReceived(message: RemoteMessage) {
        val donnees = message.data
        val titre = donnees["titre"].orEmpty().ifBlank { "Moziik" }
        val texte = donnees["message"].orEmpty()
        val lien = donnees["lien"].orEmpty()
        // Absent d'un site plus ancien : toucher le push ouvre alors le lien sans rien marquer.
        val notificationId = donnees["notificationId"]?.takeIf { it.isNotBlank() }
        // La cloche de l'en-tête et le compteur des messages suivent, si l'app est ouverte.
        conteneur.portee.launch {
            conteneur.notifications.actualiser()
            conteneur.messagerie.actualiserNonLus()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        creerCanalNotifications(this)
        // Un code par notification quand le site la nomme : deux push vers le même lien
        // (deux mentions « J'aime » d'un même titre) partageaient sinon la même intention,
        // et FLAG_UPDATE_CURRENT donnait au premier l'identifiant du second.
        val ouvrir = PendingIntent.getActivity(
            this,
            (notificationId ?: lien).hashCode(),
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_LIEN, lien)
                .apply { if (notificationId != null) putExtra(EXTRA_NOTIFICATION, notificationId) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val avis = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_stat_moziik)
            .setContentTitle(titre)
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify((titre + texte + lien).hashCode(), avis)
    }
}
