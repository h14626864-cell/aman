package com.example.adb

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Pairs without leaving the system's "Pair device with pairing code" dialog.
 *
 * While that dialog is on screen the user cannot switch back to Aman without losing it on
 * many builds, so Aman posts an ongoing notification that carries a text field: the six
 * digits are typed straight into the notification, and pairing runs with the host and the
 * pairing port the app already holds. Same pattern Shizuku uses for its code entry.
 */
object AdbPairingNotifier {
    const val CHANNEL_ID = "aman_adb_pairing"
    const val NOTIFICATION_ID = 4211
    const val ACTION_REPLY = "com.example.adb.action.PAIRING_REPLY"
    const val KEY_CODE = "aman_pairing_code"

    private fun channel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "إقران أمان",
                // HIGH so the code entry pops up as a heads-up: the user is on the system's
                // pairing dialog and must not have to hunt for it in the shade.
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "إدخال كود إقران تصحيح الأخطاء اللاسلكي"
                setShowBadge(false)
            }
        )
    }

    private fun replyPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, AdbPairingReplyReceiver::class.java).setAction(ACTION_REPLY)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, 1, intent, flags)
    }

    /** Keeps the host and the pairing port so the notification's code has somewhere to go. */
    /** True when the app may post notifications at all (Android 13+ needs the permission). */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun start(context: Context, host: String, pairingPort: Int, connectPort: Int): Boolean {
        AdbBridge.rememberPending(context, host, pairingPort, connectPort)
        channel(context)

        val remoteInput = RemoteInput.Builder(KEY_CODE)
            .setLabel("كود الإقران (6 أرقام)")
            .setAllowFreeFormInput(true)
            .build()
        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_launcher_foreground,
            "اكتب الكود هنا",
            replyPendingIntent(context)
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("أمان: إقران الجهاز")
            .setContentText("اكتب كود الإقران (6 أرقام) من بوب-أب التصحيح اللاسلكي هنا — الإقران هيكمل لوحده.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "اكتب كود الإقران (6 أرقام) من بوب-أب «إقران الجهاز بكود إقران» هنا. " +
                        "الإقران هيكمل على العنوان والمنفذ اللي في شاشة أمان، ومش محتاج تخرج من البوب-أب."
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPendingIntent(context))
            .addAction(replyAction)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted; the in-app field is the fallback.
            false
        }
    }

    /** Replaces the notification with the result of the attempt. */
    fun finish(context: Context, status: AdbStatus) {
        channel(context)
        val title = when (status.state) {
            AdbLinkState.PAIRED -> if (status.reachable) "تم الإقران ✓" else "تم الإقران — الاتصال واقف"
            AdbLinkState.ERROR -> "فشل الإقران"
            AdbLinkState.NOT_PAIRED -> "الإقران اتوقف"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("أمان: $title")
            .setContentText(status.detail.ifBlank { title })
            .setStyle(NotificationCompat.BigTextStyle().bigText(status.detail.ifBlank { title }))
            .setOngoing(false)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppPendingIntent(context))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }
}

/** Receives the six digits typed into the notification and runs the pairing. */
class AdbPairingReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AdbPairingNotifier.ACTION_REPLY) return
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val code = results.getCharSequence(AdbPairingNotifier.KEY_CODE)?.toString()?.trim().orEmpty()
        if (code.length != 6 || code.any { !it.isDigit() }) {
            AdbPairingNotifier.finish(
                context,
                AdbStatus(AdbLinkState.ERROR, "الكود لازم يكون 6 أرقام — جرّب تاني من الإشعار")
            )
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val status = try {
                AdbBridge.pairPending(context, code)
            } catch (t: Throwable) {
                AdbStatus(AdbLinkState.ERROR, "${t.javaClass.simpleName}: ${t.message ?: ""}")
            }
            AdbPairingNotifier.finish(context, status)
            pending.finish()
        }
    }
}
