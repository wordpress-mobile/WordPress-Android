package org.wordpress.android.fluxc.utils;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;

import org.wordpress.android.fluxc.model.MediaModel;
import org.wordpress.android.fluxc.network.BaseUploadRequestBody;
import org.wordpress.android.fluxc.store.media.MediaErrorSubType.MalformedMediaArgSubType;
import org.wordpress.android.util.AppLog;
import org.wordpress.android.util.AppLog.T;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class MediaUtils {
    private static final MimeTypes MIME_TYPES = new MimeTypes();
    private static final int COPY_BUFFER_SIZE = 8192;
    public static final double MEMORY_LIMIT_FILESIZE_MULTIPLIER = 0.75D;

    /**
     * The mime types androidx ExifInterface can save, and so the only ones {@link #stripLocation} can remove the
     * location from. HEIC/HEIF and the raw formats can be read but not written, and no video format is supported.
     */
    public static final List<String> EXIF_WRITABLE_MIME_TYPES =
            Collections.unmodifiableList(Arrays.asList("image/jpeg", "image/png", "image/webp"));

    /**
     * @return whether {@link #stripLocation} can remove the location of a file of this type. False doesn't mean the
     * file has no location: HEIC photos and videos carry one that ExifInterface can't remove.
     */
    public static boolean canStripLocation(@Nullable String mimeType) {
        return mimeType != null && EXIF_WRITABLE_MIME_TYPES.contains(mimeType.toLowerCase(Locale.ROOT));
    }

    public static boolean isImageMimeType(@Nullable String type) {
        return MIME_TYPES.isImageType(type);
    }

    public static boolean isVideoMimeType(@Nullable String type) {
        return MIME_TYPES.isVideoType(type);
    }

    public static boolean isAudioMimeType(@Nullable String type) {
        return MIME_TYPES.isAudioType(type);
    }

    public static boolean isApplicationMimeType(@Nullable String type) {
        return MIME_TYPES.isApplicationType(type);
    }

    public static boolean isSupportedImageMimeType(@Nullable String type) {
        return MIME_TYPES.isSupportedImageType(type);
    }

    public static boolean isSupportedVideoMimeType(@Nullable String type) {
        return MIME_TYPES.isSupportedVideoType(type);
    }

    public static boolean isSupportedAudioMimeType(@Nullable String type) {
        return MIME_TYPES.isSupportedAudioType(type);
    }

    public static boolean isSupportedApplicationMimeType(@Nullable String type) {
        return MIME_TYPES.isSupportedApplicationType(type);
    }

    public static boolean isSupportedMimeType(@Nullable String type) {
        return isSupportedImageMimeType(type)
                || isSupportedVideoMimeType(type)
                || isSupportedAudioMimeType(type)
                || isSupportedApplicationMimeType(type);
    }

    @Nullable
    public static String getMimeTypeForExtension(@Nullable String extension) {
        return MIME_TYPES.getMimeTypeForExtension(extension);
    }

    //
    // File operations
    //

    @NonNull
    @SuppressWarnings("unused")
    public static String getMediaValidationError(@NonNull MediaModel media) {
        return BaseUploadRequestBody.hasRequiredData(media);
    }

    @NonNull
    public static MalformedMediaArgSubType getMediaValidationErrorType(@NonNull MediaModel media) {
        return BaseUploadRequestBody.checkMediaArg(media);
    }

    /**
     * Queries filesystem to determine if a given file can be read.
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public static boolean canReadFile(@Nullable String filePath) {
        if (filePath == null || TextUtils.isEmpty(filePath)) return false;
        File file = new File(filePath);
        return file.canRead();
    }

    /**
     * Returns the substring of characters that follow the final '.' in the given string.
     */
    @Nullable
    public static String getExtension(@Nullable String filePath) {
        if (TextUtils.isEmpty(filePath) || !filePath.contains(".")) return null;
        if (filePath.lastIndexOf(".") + 1 >= filePath.length()) return null;
        return filePath.substring(filePath.lastIndexOf(".") + 1);
    }

    /**
     * Returns the substring of characters that follow the final '/' in the given string.
     */
    @Nullable
    public static String getFileName(@Nullable String filePath) {
        if (TextUtils.isEmpty(filePath) || !filePath.contains("/")) return null;
        if (filePath.lastIndexOf("/") + 1 >= filePath.length()) return null;
        return filePath.substring(filePath.lastIndexOf("/") + 1);
    }

    /**
     * Given the memory limit for media for a site, returns the maximum 'safe' file size we can upload to that site.
     */
    public static double getMaxFilesizeForMemoryLimit(double mediaMemoryLimit) {
        return MEMORY_LIMIT_FILESIZE_MULTIPLIER * mediaMemoryLimit;
    }

    /**
     * Removes location from the Exif information from an image.
     *
     * <p>The file is rewritten in place, so only call this on a copy the app owns. The picked file is usually the
     * user's own file in their gallery, which the app can't write to on Android 10 and later and mustn't rewrite on
     * older releases.
     *
     * @param imagePath image file path
     * @return whether the location was removed. False when the file couldn't be rewritten, e.g. a format
     * ExifInterface can't save ({@link #canStripLocation}), a file the app can't write, or a full disk, in which
     * case the file keeps its location.
     */
    public static boolean stripLocation(@Nullable String imagePath) {
        if (imagePath != null) {
            try {
                ExifInterface exifInterface = new ExifInterface(imagePath);
                for (String tag : ExifUtils.GPS_TAGS) {
                    exifInterface.setAttribute(tag, null);
                }
                exifInterface.saveAttributes();
                return true;
            } catch (IOException e) {
                AppLog.e(T.MEDIA, "Removing of GPS info from image failed [IO Exception]");
            }
        } else {
            AppLog.e(T.MEDIA, "Removing of GPS info from image failed [Null Image Path]");
        }
        return false;
    }

    /**
     * Copies the file and removes the location from the copy, for a file {@link #stripLocation} couldn't rewrite
     * in place because the app doesn't own it - the user's own file in their gallery, which the app can't write to
     * on Android 10 and later.
     *
     * <p>The copy is written to the app's temporary directory, like the files
     * {@code ImageUtils#optimizeImage} produces.
     *
     * @param imagePath the path of the file to copy
     * @return the copy without its location, or null when the copy or its rewrite failed, in which case the media
     * must not be uploaded
     */
    @Nullable
    public static File stripLocationOnCopy(@Nullable String imagePath) {
        if (imagePath == null) {
            return null;
        }

        File copy = null;
        try {
            File original = new File(imagePath);
            String extension = getExtension(imagePath);
            copy = File.createTempFile("stripped-", extension == null ? null : "." + extension);
            copyFile(original, copy);
        } catch (IOException e) {
            AppLog.e(T.MEDIA, "Couldn't copy the media to remove its location", e);
            deleteQuietly(copy);
            return null;
        }

        if (!stripLocation(copy.getPath())) {
            deleteQuietly(copy);
            return null;
        }
        return copy;
    }

    private static void copyFile(@NonNull File from, @NonNull File to) throws IOException {
        try (InputStream input = new FileInputStream(from); OutputStream output = new FileOutputStream(to)) {
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        }
    }

    private static void deleteQuietly(@Nullable File file) {
        if (file != null && !file.delete()) {
            AppLog.w(T.MEDIA, "Couldn't delete " + file.getPath());
        }
    }
}
