package com.arabsubs.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.arabsubs.core.model.DownloadedSubtitle
import java.io.File

/** Saves a subtitle (as UTF-8) to Downloads/SubtitleFinder. Returns a human-readable location. */
class SubtitleSaver(private val context: Context, private val keys: KeyStore) {
    fun save(sub: DownloadedSubtitle): String {
        val safe = sub.fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        keys.folder()?.let { f ->
            val tree = android.net.Uri.parse(f)
            val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
            val doc = android.provider.DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", safe)
                ?: error("Cannot write to the chosen folder, choose it again in Sources")
            context.contentResolver.openOutputStream(doc)!!.use { it.write(sub.bytes) }
            return "chosen folder/$safe"
        }
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safe)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SubtitleFinder")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Cannot create file in Downloads")
            context.contentResolver.openOutputStream(uri)!!.use { it.write(sub.bytes) }
            "Downloads/SubtitleFinder/$safe"
        } else {
            // Android 8-9: the public Downloads folder (needs the storage permission asked at start); app-private folder only as a last resort.
            val pub = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SubtitleFinder")
            val dir = if (pub.isDirectory || pub.mkdirs()) pub else null
            if (dir != null && dir.canWrite()) { File(dir, safe).writeBytes(sub.bytes); "Downloads/SubtitleFinder/$safe" }
            else {
                val priv = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "SubtitleFinder").apply { mkdirs() }
                File(priv, safe).writeBytes(sub.bytes)
                "app folder (allow storage permission or pick a folder in Sources): " + File(priv, safe).absolutePath
            }
        }
    }
}
