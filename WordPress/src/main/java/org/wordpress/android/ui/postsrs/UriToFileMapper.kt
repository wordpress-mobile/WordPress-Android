package org.wordpress.android.ui.postsrs

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import org.wordpress.android.fluxc.utils.MediaUtils
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.util.AppLog
import javax.inject.Inject

class UriToFileMapper @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val appPrefsWrapper: AppPrefsWrapper,
) {
    @Suppress("Recycle") // stream is closed by .use {}
    fun copyUriToTempFile(uri: Uri): File {
        val mime = appContext.contentResolver.getType(uri)
        val ext = MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(mime)
            ?.let { ".$it" }
            ?: ".jpg"
        val tempFile = File.createTempFile(
            "featured_img_",
            ext,
            appContext.cacheDir
        )
        try {
            val inputStream = appContext.contentResolver
                .openInputStream(uri)
                ?: throw IOException("Cannot read URI")
            inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } catch (e: IOException) {
            if (!tempFile.delete()) {
                AppLog.w(
                    AppLog.T.MEDIA,
                    "Failed to delete temp file: ${tempFile.name}"
                )
            }
            throw e
        }
        return tempFile
    }

    /**
     * Removes the location of a file [copyUriToTempFile] made, when the user asked for it. The copy is the app's
     * own, so it is rewritten in place rather than copied again. See CMM-2985.
     *
     * @param file the copy that is about to be uploaded
     * @param uri  the media [file] was copied from, read for its mime type
     * @return whether [file] can be uploaded without publishing a location the user asked to remove. A file whose
     * format carries a location ExifInterface can't remove, such as a HEIC photo or a video, is reported as fine:
     * it keeps its location, as it does everywhere else the app uploads media.
     */
    fun stripLocationIfRequested(file: File, uri: Uri): Boolean {
        if (!appPrefsWrapper.isStripImageLocation) return true

        val mimeType = appContext.contentResolver.getType(uri)
        return if (MediaUtils.canStripLocation(mimeType)) {
            MediaUtils.stripLocation(file.path)
        } else {
            AppLog.w(AppLog.T.MEDIA, "Can't remove the location of a $mimeType file")
            true
        }
    }

    @Suppress("Recycle") // cursor is closed by .use {}
    fun getDisplayName(uri: Uri): String? {
        return appContext.contentResolver
            .query(uri, null, null, null, null)
            ?.use { cursor ->
                val idx = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )
                if (idx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(idx)
                } else {
                    null
                }
            }
    }
}
