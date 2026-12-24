package com.powermote.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Background "Drop file" uploader: keeps uploading while you use other apps,
 * shows a progress notification and retries network failures with WorkManager backoff.
 */
class UploadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val name = inputData.getString(KEY_NAME)?.takeIf { it.isNotBlank() } ?: "file"
        val uriString = inputData.getString(KEY_URI)
        val target = SettingsStore(applicationContext).load()
        if (uriString == null) return fail(name, "Nothing to upload.")
        if (!target.isValid) return fail(name, "Open PowerMote and connect your PC first.")

        val uri = Uri.parse(uriString)
        val temp = File(applicationContext.cacheDir, "powermote-upload-${id}.tmp")
        return withContext(Dispatchers.IO) {
            try {
                val resolver = applicationContext.contentResolver
                val reportedSize = querySize(resolver, uri)
                val length: Long
                val input: java.io.InputStream
                if (reportedSize != null && reportedSize >= 0) {
                    length = reportedSize
                    input = resolver.openInputStream(uri) ?: return@withContext fail(name, "Could not open the file.")
                } else {
                    resolver.openInputStream(uri)?.use { source ->
                        temp.outputStream().use { sink -> source.copyTo(sink, 64 * 1024) }
                    } ?: return@withContext fail(name, "Could not open the file.")
                    length = temp.length()
                    input = temp.inputStream()
                }
                if (length > MAX_UPLOAD_BYTES) {
                    input.close()
                    return@withContext fail(name, "That file is larger than ${MAX_UPLOAD_BYTES / (1024 * 1024)} MB.")
                }
                if (length <= 0L) {
                    input.close()
                    return@withContext fail(name, "That file is empty.")
                }

                val percent = AtomicInteger(0)
                setForeground(foregroundInfo(name, 0, length))
                val progressJob = launch {
                    var lastShown = -1
                    while (isActive) {
                        val current = percent.get()
                        if (current != lastShown) {
                            lastShown = current
                            setProgress(workDataOf(KEY_PROGRESS to current))
                            runCatching { setForeground(foregroundInfo(name, current, length)) }
                        }
                        delay(250)
                    }
                }
                val result = try {
                    input.use { stream ->
                        PcClient.uploadStream(target, name, stream, length) { sent, total ->
                            percent.set(if (total > 0) ((sent * 100) / total).toInt().coerceIn(0, 100) else 0)
                        }
                    }
                } finally {
                    // Always stop the progress loop: if the upload throws, this child
                    // coroutine would otherwise keep the worker alive forever.
                    progressJob.cancel()
                }

                when (result) {
                    is PcResult.Ok -> {
                        notifyDone(name, result.message)
                        Result.success(workDataOf(KEY_RESULT to result.message))
                    }
                    is PcResult.Error -> {
                        if (isNetworkFailure(result.message) && runAttemptCount < MAX_RETRIES - 1) {
                            Result.retry()
                        } else {
                            fail(name, result.message)
                        }
                    }
                }
            } catch (e: Exception) {
                fail(name, "Upload failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                temp.delete()
            }
        }
    }

    private fun fail(name: String, message: String): Result {
        notifyDone(name, message)
        return Result.failure(workDataOf(KEY_ERROR to message))
    }

    private fun querySize(resolver: ContentResolver, uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun ensureChannel(id: String, name: String, importance: Int) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.createNotificationChannel(NotificationChannel(id, name, importance))
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        0,
        Intent(applicationContext, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun foregroundInfo(fileName: String, percent: Int, length: Long): ForegroundInfo {
        ensureChannel(CHANNEL_UPLOAD, "File uploads", NotificationManager.IMPORTANCE_LOW)
        val notification = Notification.Builder(applicationContext, CHANNEL_UPLOAD)
            .setSmallIcon(R.drawable.ic_tile_sleep)
            .setContentTitle("Uploading $fileName")
            .setContentText(if (percent <= 0) "Starting…" else "$percent% · ${length / 1024} KB")
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), percent <= 0)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_PROGRESS_ID, notification)
        }
    }

    private fun notifyDone(fileName: String, message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannel(CHANNEL_DONE, "Upload results", NotificationManager.IMPORTANCE_DEFAULT)
        val notification = Notification.Builder(applicationContext, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_tile_sleep)
            .setContentTitle(fileName)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIF_DONE_BASE + (id.hashCode() and 0xFF), notification)
        } catch (_: SecurityException) {
            // Notification permission missing: the upload result is still saved in WorkManager.
        }
    }

    companion object {
        const val KEY_URI = "uri"
        const val KEY_NAME = "name"
        const val KEY_PROGRESS = "progress"
        const val KEY_RESULT = "result"
        const val KEY_ERROR = "error"
        const val MAX_RETRIES = 3
        private const val CHANNEL_UPLOAD = "powermote_uploads"
        private const val CHANNEL_DONE = "powermote_upload_results"
        private const val NOTIF_PROGRESS_ID = 4301
        private const val NOTIF_DONE_BASE = 4400
    }
}
