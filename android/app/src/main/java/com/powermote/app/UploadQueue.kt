package com.powermote.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** Enqueues picked files for background upload (WorkManager, one unique job per file). */
object UploadQueue {
    const val TAG = "powermote-upload"

    fun enqueue(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        val manager = WorkManager.getInstance(app)
        val stamp = System.currentTimeMillis()
        uris.forEachIndexed { index, uri ->
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setInputData(
                    workDataOf(
                        UploadWorker.KEY_URI to uri.toString(),
                        UploadWorker.KEY_NAME to displayName(app, uri),
                    ),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            manager.enqueueUniqueWork("powermote-upload-$stamp-$index", ExistingWorkPolicy.KEEP, request)
        }
    }

    fun displayName(context: Context, uri: Uri): String {
        val fromProvider = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
        return fromProvider?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "file"
    }
}
