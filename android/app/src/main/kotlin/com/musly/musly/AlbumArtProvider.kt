package com.devid.musly

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Serves cover art to Android Auto / Android Automotive.
 *
 * Android Auto only loads artwork from local URIs (content:// or
 * android.resource://), so http(s) and file:// cover URLs are wrapped by the
 * Dart side as content://com.devid.musly.art/<base64url(original url)>.
 * This provider downloads (and caches) or opens the original image.
 *
 * See https://developer.android.com/training/cars/media/create-media-browser/media-artwork
 */
class AlbumArtProvider : ContentProvider() {

    companion object {
        private const val TAG = "MuslyAlbumArt"
        private const val CACHE_DIR = "android_auto_art"
        private const val MAX_CACHE_FILES = 500

        /** Packages allowed to read artwork through this exported provider. */
        private val ALLOWED_CALLERS = setOf(
            "com.google.android.projection.gearhead", // Android Auto
            "com.android.car.media",                  // Android Automotive media center
            "com.google.android.car.media",
        )
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/*"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("No context")
        val caller = callingPackage
        if (caller != null && caller != ctx.packageName && caller !in ALLOWED_CALLERS) {
            Log.w(TAG, "Rejected artwork request from $caller")
            throw SecurityException("Caller $caller not allowed")
        }

        val original = decode(uri) ?: throw FileNotFoundException("Bad uri: $uri")
        val source = Uri.parse(original)
        val file = when (source.scheme) {
            "file" -> File(source.path ?: throw FileNotFoundException(original))
            "http", "https" -> download(original)
            else -> throw FileNotFoundException("Unsupported scheme: ${source.scheme}")
        }
        if (!file.isFile || !isImage(file)) throw FileNotFoundException("Not an image: $original")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun decode(uri: Uri): String? = try {
        val encoded = uri.lastPathSegment ?: return null
        String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun download(url: String): File {
        val dir = File(context!!.cacheDir, CACHE_DIR).apply { mkdirs() }
        val target = File(dir, sha1(url))
        if (target.isFile && target.length() > 0) return target

        val tmp = File(dir, "${target.name}.tmp")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw FileNotFoundException("HTTP ${conn.responseCode} for artwork")
            }
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw FileNotFoundException("Could not cache artwork")
        } catch (e: Exception) {
            tmp.delete()
            Log.w(TAG, "Artwork download failed: ${e.message}")
            throw if (e is FileNotFoundException) e else FileNotFoundException(e.message)
        } finally {
            conn.disconnect()
        }
        trimCache(dir)
        return target
    }

    private fun isImage(file: File): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun trimCache(dir: File) {
        val files = dir.listFiles()?.filter { !it.name.endsWith(".tmp") } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_CACHE_FILES).forEach { it.delete() }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // Read-only provider: the rest is unused.
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
