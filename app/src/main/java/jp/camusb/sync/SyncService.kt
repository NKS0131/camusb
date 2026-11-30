package jp.camusb.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private val scanRunnable = Runnable { runScan() }
    private lateinit var storage: StorageManager

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            val s = Settings(this@SyncService)
            when (s.timing) {
                Timing.IMMEDIATE -> schedule(3_000)
                Timing.DELAY -> schedule(s.delaySec * 1000L)
                Timing.ON_USB, Timing.MANUAL -> Unit
            }
        }
    }

    private val volumeCallback = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volume: StorageVolume) {
            if (volume.state == Environment.MEDIA_MOUNTED && Settings(this@SyncService).timing != Timing.MANUAL) {
                AppLog.i("ストレージ接続検知: ${volume.getDescription(this@SyncService)}")
                schedule(3_000)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "同期状態", NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(
            NOTIF_ID, buildNotification("監視中"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        storage = getSystemService(StorageManager::class.java)
        storage.registerStorageVolumeCallback(mainExecutor, volumeCallback)
        if (Settings(this).timing != Timing.MANUAL) schedule(3_000)
        AppLog.i("サービス開始")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SCAN) {
            handler.removeCallbacks(scanRunnable)
            runScan()
        }
        return START_STICKY
    }

    private fun schedule(delayMs: Long) {
        handler.removeCallbacks(scanRunnable)
        handler.postDelayed(scanRunnable, delayMs)
    }

    private fun runScan() {
        scope.launch {
            val n = try {
                SyncEngine.scan(applicationContext)
            } catch (t: Throwable) {
                AppLog.e("スキャン失敗", t)
                -2
            }
            val text = when {
                n == -1 -> "保存先が未接続/未設定"
                n < 0 -> "エラー (ログ参照)"
                n == 0 -> "監視中"
                else -> "${n}件コピー"
            }
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("CamUSB")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(scanRunnable)
        contentResolver.unregisterContentObserver(observer)
        storage.unregisterStorageVolumeCallback(volumeCallback)
        scope.cancel()
        AppLog.i("サービス停止")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "sync"
        private const val NOTIF_ID = 1
        const val ACTION_SCAN = "jp.camusb.sync.SCAN"

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, SyncService::class.java))
        }

        fun scanNow(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, SyncService::class.java).setAction(ACTION_SCAN))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, SyncService::class.java))
        }
    }
}
