package com.chandulabs.smartalbum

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
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.sample

/** Keeps photo analysis running with the screen off or the app closed, and shows its progress in a notification. */
class ScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { job?.cancel(); stopForegroundCompat(); stopSelf(); return START_NOT_STICKY }
        startForegroundCompat(build("Preparing…", null))
        if (job?.isActive == true) return START_NOT_STICKY
        job = scope.launch {
            val watcher = launch { snapshotFlow { listOf(ScanEngine.done, ScanEngine.total, ScanEngine.status, ScanEngine.etaText) }.sample(1000).collectLatest { (d, t, s, eta) ->
                val dn = d as Int; val tt = t as Int; val e = eta as String
                notify(if (tt > 0) build("Analysing photos · $dn of $tt" + (if (e.isNotEmpty()) " · $e" else ""), dn * 100 / tt) else build(s as String, null)) } }
            try { ScanEngine.scan(this@ScanService) } finally { watcher.cancel() }
            stopForegroundCompat(); stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android 15 limits how long a data-sync service may run; stop cleanly, the rest is picked up next time. */
    override fun onTimeout(startId: Int, fgsType: Int) { job?.cancel(); stopForegroundCompat(); stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun build(text: String, pct: Int?): Notification {
        channel(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ScanService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mono).setContentTitle("Smart Album").setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, pct ?: 0, pct == null).addAction(0, "Pause", stop).build()
    }
    private fun notify(n: Notification) { try { getSystemService(NotificationManager::class.java).notify(ID, n) } catch (_: Throwable) {} }
    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
    }
    private fun stopForegroundCompat() { stopForeground(STOP_FOREGROUND_REMOVE) }

    companion object {
        const val CHANNEL = "scan"; const val ID = 41; const val ACTION_STOP = "com.chandulabs.smartalbum.STOP_SCAN"
        fun channel(c: Context) { if (Build.VERSION.SDK_INT >= 26) c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Photo analysis", NotificationManager.IMPORTANCE_LOW).apply { description = "Shows progress while Smart Album analyses your photos"; setShowBadge(false) }) }
        /** Call only while the app is on screen (Android blocks starting foreground services from the background). */
        fun start(c: Context) { try { ContextCompat.startForegroundService(c, Intent(c, ScanService::class.java)) } catch (e: Throwable) { android.util.Log.w("scan", "cannot start service", e) } }
        fun stop(c: Context) { try { c.startService(Intent(c, ScanService::class.java).setAction(ACTION_STOP)) } catch (_: Throwable) {} }
    }
}
