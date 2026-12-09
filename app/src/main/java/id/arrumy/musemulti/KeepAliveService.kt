package id.arrumy.musemulti

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * Keep-alive (§3.3): foreground service + partial WakeLock + notifikasi tetap.
 *
 * SATU fungsi: menjaga proses slot tetap hidup supaya sesi tidak mati dan tidak
 * perlu login ulang. TIDAK mengirim pesan, TIDAK membaca pesan, TIDAK menyentuh
 * halaman, TIDAK ada timer/polling/loop — service ini hanya memegang WakeLock
 * dan menampilkan notifikasi. Bisa dimatikan dari Pengaturan; bila mati, slot
 * berperilaku seperti peramban biasa (sesi bisa mati bila sistem membunuh
 * prosesnya, tapi cookie tersimpan per slot jadi login tetap terjaga).
 *
 * Catatan jujur: service ini berjalan di proses utama. Ia menaikkan prioritas
 * SELURUH aplikasi di mata sistem (termasuk proses-proses slot :slotN), jadi
 * sistem lebih enggan membunuh proses slot — tapi ia tidak bisa "mengunci"
 * satu proses tertentu supaya tidak pernah mati. Itu batas Android, bukan
 * kekurangan implementasi.
 */
class KeepAliveService : Service() {

    companion object {
        const val ACTION_UPDATE = "id.arrumy.musemulti.KEEP_ALIVE_UPDATE"
        const val ACTION_STOP = "id.arrumy.musemulti.KEEP_ALIVE_STOP"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "keep_alive"
        /** Slot dianggap aktif bila terakhir terlihat kurang dari 10 menit lalu. */
        private const val ACTIVE_FRESH_MS = 10 * 60 * 1000L

        fun start(context: Context) {
            if (!SlotStore.isKeepAliveEnabled(context)) return
            if (!SlotStore.isNotificationsEnabled(context)) return
            try {
                val intent = Intent(context, KeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Mis. sistem menolak start saat aplikasi di latar — abaikan saja;
                // keep-alive jalan lagi saat aplikasi dibuka.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, KeepAliveService::class.java))
            } catch (_: Exception) {
            }
        }

        /**
         * Perbarui teks notifikasi (hitungan akun aktif). Hanya jalan bila
         * keep-alive dihidupkan; bila service belum jalan, ini memulainya.
         */
        fun updateNotification(context: Context) {
            if (!SlotStore.isKeepAliveEnabled(context)) return
            if (!SlotStore.isNotificationsEnabled(context)) return
            try {
                val intent = Intent(context, KeepAliveService::class.java)
                    .setAction(ACTION_UPDATE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MuseMultiAkun:KeepAlive"
        ).apply {
            try {
                acquire()
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val now = System.currentTimeMillis()
        var activeCount = 0
        for (slotId in SlotStore.getSlotIds(this)) {
            val state = SlotStore.readState(this, slotId)
            if (state.activeNow && now - state.lastActiveAt < ACTIVE_FRESH_MS) activeCount++
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Muse Multi Akun")
            .setContentText("Slot Muse tetap hidup — $activeCount akun aktif")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Slot tetap hidup",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notifikasi tetap selama keep-alive slot Muse dihidupkan."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        wakeLock?.let {
            try {
                if (it.isHeld) it.release()
            } catch (_: Exception) {
            }
        }
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
