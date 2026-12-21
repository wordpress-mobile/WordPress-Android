package org.wordpress.android.util

import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import org.wordpress.android.util.AppLog.T
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL

/**
 * Copies external media into the app's cache directory. Replaces [MediaUtils.downloadExternalMedia], which uses
 * the provider's display name as the file name unchanged, so a name such as `../shared_prefs/x.xml` from another
 * app's provider would write outside the cache directory.
 */
object ExternalMediaCopier {
    /**
     * Some media providers (eg. Google Photos) give us a limited access to media files just so we can copy them and
     * then they revoke the access, so this must run on the calling thread.
     * See https://github.com/wordpress-mobile/WordPress-Android/issues/5818
     *
     * @return a file:// Uri for the copy, or null if the copy failed
     */
    @JvmStatic
    @JvmOverloads
    fun copyToCache(context: Context, uri: Uri, headers: Map<String, String>? = null): Uri? {
        val cacheDir = context.cacheDir.apply { mkdirs() }
        return try {
            val input = openInputStream(context, uri, headers)
            if (input == null) {
                AppLog.e(T.UTILS, "openInputStream returned null")
                null
            } else {
                input.use {
                    val fileName = safeFileName(MediaUtils.getFilenameFromURI(context, uri))
                        ?: MediaUtils.generateTimeStampedFileName(UrlUtils.getUrlMimeType(uri.toString()))
                    copyInto(cacheDir, fileName, it)
                }
            }
        } catch (e: IOException) {
            AppLog.e(T.UTILS, e)
            null
        }
    }

    private fun copyInto(dir: File, fileName: String, input: InputStream): Uri? {
        val file = uniqueFileIn(dir, fileName)
        if (file == null) {
            AppLog.e(T.UTILS, "Refusing to copy media outside the cache directory: $fileName")
            return null
        }
        file.outputStream().use { output -> input.copyTo(output) }
        return Uri.fromFile(file)
    }

    private fun openInputStream(context: Context, uri: Uri, headers: Map<String, String>?): InputStream? =
        when {
            uri.toString().startsWith("content://") -> context.contentResolver.openInputStream(uri)
            headers.isNullOrEmpty() -> URL(uri.toString()).openStream()
            else -> URL(uri.toString()).openConnection().apply {
                headers.forEach { (key, value) -> addRequestProperty(key, value) }
            }.inputStream
        }

    /**
     * Display names come from another app, so only a plain file name is usable.
     *
     * @return the last path segment of [displayName], or null when there is no usable name
     */
    @VisibleForTesting
    internal fun safeFileName(displayName: String?): String? =
        displayName?.let { File(it).name }?.takeUnless { it.isBlank() || it == "." || it == ".." }

    /**
     * @return the first free file in [dir] for [name] (x.jpg, x-1.jpg, x-2.jpg…), or null when it would resolve
     * outside [dir]
     */
    @VisibleForTesting
    internal fun uniqueFileIn(dir: File, name: String): File? {
        val base = name.substringBeforeLast('.')
        val extension = name.substring(base.length)
        var file = File(dir, name)
        var copy = 1
        while (file.exists()) {
            file = File(dir, "$base-${copy++}$extension")
        }
        return file.takeIf { it.canonicalFile.parentFile == dir.canonicalFile }
    }
}
