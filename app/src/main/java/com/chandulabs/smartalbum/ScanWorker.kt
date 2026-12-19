package com.chandulabs.smartalbum

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.*
import com.chandulabs.smartalbum.ml.ModelStore
import java.util.concurrent.TimeUnit

/**
 * Quiet background job: while the phone is charging it picks up new photos and analyses them.
 * It runs on a schedule and also right after the camera adds a picture.
 */
class ScanWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        try {
            if (!hasMediaAccess(c) || !ModelStore.available(c)) return Result.success()
            ScanEngine.importMedia(c)
            if (ScanEngine.pendingCount(c) > 0) ScanEngine.scan(c)
            return Result.success()
        } finally { scheduleOnNewMedia(c) }
    }

    companion object {
        private const val PERIODIC = "smartalbum-periodic"; private const val ON_NEW = "smartalbum-new-media"
        private fun constraints() = Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true).build()
        fun hasMediaAccess(c: Context): Boolean {
            val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
            return ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
        }
        fun schedule(c: Context) {
            val wm = WorkManager.getInstance(c)
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ScanWorker>(6, TimeUnit.HOURS).setConstraints(constraints()).build())
            scheduleOnNewMedia(c)
        }
        fun scheduleOnNewMedia(c: Context) {
            val req = OneTimeWorkRequestBuilder<ScanWorker>().setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true)
                .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true).addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true).setTriggerContentUpdateDelay(30, TimeUnit.SECONDS).build()).build()
            WorkManager.getInstance(c).enqueueUniqueWork(ON_NEW, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
