package com.aistudiomobile.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * TEMPORARY diagnostics for the answer-scroll hook. Writes element names, sizes
 * and scroll offsets to Download/AIStudio-scroll.txt. Remove together with the
 * scrollDiag bridge method once the correct container is confirmed.
 */
internal object ScrollDiag {

    private const val TAG = "AIStudioScroll"
    private const val FILE_NAME = "AIStudio-scroll.txt"
    private const val MAX_BYTES = 300_000L

    private val writer = Executors.newSingleThreadExecutor()
    private val clock = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    @Volatile
    private var uri: Uri? = null

    fun log(context: Context, message: String) {
        val line = "${clock.format(Date())} $message\n"
        Log.d(TAG, line.trim())
        val appContext = context.applicationContext
        writer.execute {
            try {
                append(appContext, line)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to write scroll diagnostics", t)
            }
        }
    }

    private fun append(context: Context, line: String) {
        synchronized(lock) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val file = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    FILE_NAME
                )
                file.appendText(line)
                return
            }
            val target = uri ?: resolve(context) ?: return
            uri = target
            context.contentResolver.openOutputStream(target, "wa")?.use { stream ->
                stream.write(line.toByteArray())
                stream.flush()
            }
        }
    }

    private fun resolve(context: Context): Uri? {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.SIZE
        )
        var existing: Uri? = null
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
            arrayOf(FILE_NAME),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val size = cursor.getLong(1)
                existing = ContentUris.withAppendedId(collection, id)
                if (size < MAX_BYTES) return existing
                context.contentResolver.delete(existing!!, null, null)
                existing = null
            }
        }
        if (existing != null) return existing
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return context.contentResolver.insert(collection, values)
    }
}
