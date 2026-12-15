package com.openage.android.engine.assets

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
import androidx.core.content.ContextCompat
import com.openage.android.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Shared process-wide provider so MainActivity and AssetDownloadService observe
 * the exact same AssetRepository StateFlow across background/foreground transitions.
 */
object AssetRepositoryProvider {
    @Volatile
    private var instance: AssetRepository? = null

    fun get(context: Context): AssetRepository {
        return instance ?: synchronized(this) {
            instance ?: AssetRepository(context.applicationContext).also { instance = it }
        }
    }
}

/**
 * Android Foreground Service that downloads, verifies (SHA-256), and extracts the large
 * Classic AoE2:DE ZIP pack in the background with a persistent progress notification and WakeLock,
 * allowing the user to minimize the app or turn off the screen without interrupting installation.
 */
class AssetDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var stateObserverJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val repo = AssetRepositoryProvider.get(applicationContext)
                repo.cancelActiveDownload()
                downloadJob?.cancel()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_DOWNLOAD, null -> {
                val url = intent?.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }
                    ?: ClassicPackDefaults.SHARE_URL
                val sha256 = intent?.getStringExtra(EXTRA_SHA256)
                    ?: ClassicPackDefaults.EXPECTED_SHA256
                startBackgroundInstall(url, sha256)
            }
        }
        return START_NOT_STICKY
    }

    private fun startBackgroundInstall(url: String, sha256: String?) {
        val repo = AssetRepositoryProvider.get(applicationContext)

        val initialNotification = buildNotification(
            title = "Age of Empires II Clássico",
            text = "Iniciando download dos assets oficiais em segundo plano...",
            progress = -1,
            ongoing = true
        )
        startForegroundCompat(initialNotification)

        if (downloadJob?.isActive == true) {
            return
        }

        acquireWakeLock()

        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            var lastNotifyMs = 0L
            repo.state.collect { state ->
                val now = System.currentTimeMillis()
                val forceUpdate = state is AssetInstallState.Ready ||
                    state is AssetInstallState.Error ||
                    state is AssetInstallState.Verifying
                if (!forceUpdate && now - lastNotifyMs < 700L) return@collect
                lastNotifyMs = now

                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                when (state) {
                    is AssetInstallState.Downloading -> {
                        val pct = if (state.progress >= 0f) (state.progress * 100).toInt() else -1
                        val mbDone = String.format(Locale.US, "%.1f MB", state.bytesDownloaded / (1024.0 * 1024.0))
                        val desc = if (state.totalBytes > 0L) {
                            val mbTotal = String.format(Locale.US, "%.1f MB", state.totalBytes / (1024.0 * 1024.0))
                            "Baixando pacote oficial: $mbDone / $mbTotal ($pct%)"
                        } else {
                            "Baixando pacote oficial: $mbDone..."
                        }
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification("Age of Empires II Clássico", desc, pct, ongoing = true)
                        )
                    }

                    is AssetInstallState.Verifying -> {
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                "Age of Empires II Clássico",
                                "Verificando integridade SHA-256 do pacote...",
                                progress = -1,
                                ongoing = true
                            )
                        )
                    }

                    is AssetInstallState.Extracting -> {
                        val pct = if (state.progress >= 0f) (state.progress * 100).toInt() else -1
                        val desc = if (pct >= 0) {
                            "Extraindo arquivos oficiais ($pct%)..."
                        } else {
                            "Extraindo arquivos oficiais..."
                        }
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification("Age of Empires II Clássico", desc, pct, ongoing = true)
                        )
                    }

                    else -> Unit
                }
            }
        }

        downloadJob = serviceScope.launch {
            try {
                val result = repo.downloadAndExtractZip(
                    url = url,
                    expectedSha256 = sha256?.takeIf { it.isNotBlank() }
                )
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (result.isSuccess) {
                    nm.notify(
                        NOTIFICATION_DONE_ID,
                        buildNotification(
                            title = "Pacote Clássico AoE2 instalado!",
                            text = "Toque para abrir os menus e campanhas oficiais.",
                            progress = 100,
                            ongoing = false
                        )
                    )
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Download interrompido."
                    nm.notify(
                        NOTIFICATION_DONE_ID,
                        buildNotification(
                            title = "Download pausado ou falhou",
                            text = err,
                            progress = -2,
                            ongoing = false
                        )
                    )
                }
            } finally {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenageAndroid:AssetDownload").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L) // up to 60 minutes for multi-GB Wi-Fi download + extraction
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Download de Assets Oficiais AoE2",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progresso em segundo plano do pacote clássico de Age of Empires II"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        ongoing: Boolean
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (ongoing) {
            if (progress in 0..100) {
                builder.setProgress(100, progress, false)
            } else {
                builder.setProgress(0, 0, true)
            }
            val cancelIntent = Intent(this, AssetDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPending = PendingIntent.getService(
                this,
                1,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Pausar / Cancelar",
                cancelPending
            )
        } else {
            builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
        }
        return builder.build()
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "openage_asset_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val NOTIFICATION_DONE_ID = 4102

        const val ACTION_START_DOWNLOAD = "com.openage.android.action.START_ASSET_DOWNLOAD"
        const val ACTION_CANCEL = "com.openage.android.action.CANCEL_ASSET_DOWNLOAD"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_SHA256 = "extra_sha256"

        fun startDownload(context: Context, url: String, sha256: String?) {
            val intent = Intent(context, AssetDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_SHA256, sha256 ?: "")
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelDownload(context: Context) {
            val intent = Intent(context, AssetDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
