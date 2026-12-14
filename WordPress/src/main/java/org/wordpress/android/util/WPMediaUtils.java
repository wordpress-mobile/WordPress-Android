package org.wordpress.android.util;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.wordpress.android.R;
import org.wordpress.android.analytics.AnalyticsTracker;
import org.wordpress.android.fluxc.model.MediaModel;
import org.wordpress.android.fluxc.model.SiteModel;
import org.wordpress.android.fluxc.store.MediaStore.MediaError;
import org.wordpress.android.fluxc.store.media.MediaErrorSubType;
import org.wordpress.android.fluxc.store.media.MediaErrorSubType.MalformedMediaArgSubType;
import org.wordpress.android.fluxc.utils.ExifUtils;
import org.wordpress.android.fluxc.utils.MimeTypes;
import org.wordpress.android.fluxc.utils.MimeTypes.Plan;
import org.wordpress.android.imageeditor.preview.PreviewImageFragment;
import org.wordpress.android.imageeditor.preview.PreviewImageFragment.Companion.EditImageData;
import org.wordpress.android.ui.RequestCodes;
import org.wordpress.android.ui.mediapicker.MediaPickerFragment.ChooserContext;
import org.wordpress.android.ui.mediapicker.MediaPickerFragment.MediaPickerAction.OpenSystemPicker;
import org.wordpress.android.ui.prefs.AppPrefs;
import org.wordpress.android.ui.utils.UiHelpers;
import org.wordpress.android.util.AppLog.T;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public class WPMediaUtils {
    public interface LaunchCameraCallback {
        void onMediaCapturePathReady(String mediaCapturePath);

        void onCameraError(String errorMessage);
    }

    // 3000px is the utmost max resolution you can set in the picker but 2000px is the default max for optimized images.
    public static final int OPTIMIZE_IMAGE_MAX_SIZE = 2000;
    public static final int OPTIMIZE_IMAGE_ENCODER_QUALITY = 80;
    public static final int OPTIMIZE_VIDEO_MAX_WIDTH = 1280;
    public static final int OPTIMIZE_VIDEO_ENCODER_BITRATE_KB = 3000;

    private static final int COPY_BUFFER_SIZE = 8192;
    private static final String DEFAULT_MIME_TYPE = "image/jpeg";

    // Directory holding the images produced by optimization/rotation, one sub directory per image so that every
    // image can keep the name of the file it was created from.
    private static final String PROCESSED_MEDIA_CACHE_DIR = "processed-media";
    private static final int MAX_PROCESSED_MEDIA_DIR_ATTEMPTS = 10;
    private static final AtomicLong PROCESSED_MEDIA_DIR_COUNTER = new AtomicLong(System.currentTimeMillis());

    public static Uri getOptimizedMedia(Context context, String path, boolean isVideo) {
        if (isVideo) {
            return null;
        }
        if (!AppPrefs.isImageOptimize()) {
            return null;
        }

        // Read EXIF data from the original image, leaving out the location when the user asked to remove it so
        // that it is never written onto the file we upload in the first place
        final Map<String, String> exifData = ExifUtils.readExifData(path, !AppPrefs.isStripImageLocation());

        int resizeDimension =
                AppPrefs.getImageOptimizeMaxSize() > 1 ? AppPrefs.getImageOptimizeMaxSize() : Integer.MAX_VALUE;
        int quality = AppPrefs.getImageOptimizeQuality();
        // do not optimize if original-size and 100% quality are set.
        if (resizeDimension == Integer.MAX_VALUE && quality == 100) {
            return null;
        }

        String optimizedPath = ImageUtils.optimizeImage(context, path, resizeDimension, quality);
        if (optimizedPath == null) {
            AppLog.e(AppLog.T.EDITOR, "Optimized picture was null!");
            AnalyticsTracker.track(AnalyticsTracker.Stat.MEDIA_PHOTO_OPTIMIZE_ERROR);
        } else {
            // Set the default orientation tag for the EXIF data
            exifData.put("Orientation", String.valueOf(ExifInterface.ORIENTATION_NORMAL));

            // Write EXIF data to the new image
            ExifUtils.writeExifData(exifData, optimizedPath);

            AnalyticsTracker.track(AnalyticsTracker.Stat.MEDIA_PHOTO_OPTIMIZED);
            return Uri.parse(retainOriginalFileName(context, path, optimizedPath));
        }
        return null;
    }

    public static Uri fixOrientationIssue(Context context, String path, boolean isVideo) {
        if (isVideo) {
            return null;
        }

        String rotatedPath = ImageUtils.rotateImageIfNecessary(context, path);
        if (rotatedPath != null) {
            return Uri.parse(retainOriginalFileName(context, path, rotatedPath));
        }

        return null;
    }

    /**
     * Removes the location of a file that is about to be uploaded as it is, when the user asked for it, by
     * stripping a copy of it.
     *
     * <p>The file at {@code path} is never edited: for media picked from the device that is the user's own file,
     * which the app can't write to on Android 10 and later, and rewriting it on older releases would remove the
     * location from the user's own copy of their photo.
     *
     * <p>A file that {@link #getOptimizedMedia} or {@link #fixOrientationIssue} produced needs none of this: it
     * never had the location copied onto it, since {@link ExifUtils#readExifData} leaves the location out when the
     * setting is on.
     *
     * @param mediaUri the media that is going to be uploaded
     * @param path     the local path of {@code mediaUri}
     * @return the media to upload: {@code mediaUri} when it carries no location to remove, a stripped copy when it
     * did, or null when the location couldn't be removed, in which case the media must not be uploaded
     */
    @Nullable
    public static Uri stripMediaLocation(@NonNull Context context, @NonNull Uri mediaUri, @NonNull String path) {
        if (!AppPrefs.isStripImageLocation()) {
            return mediaUri;
        }

        String mimeType = resolveMimeType(context, mediaUri, path);
        if (!org.wordpress.android.fluxc.utils.MediaUtils.canStripLocation(mimeType)) {
            // A HEIC photo or a video keeps a location ExifInterface can't remove. See CMM-2985.
            AppLog.w(T.MEDIA, "Can't remove the location of a " + mimeType + " file");
            return mediaUri;
        }

        File copy = createProcessedMediaFile(context, new File(path).getName());
        if (copy == null) {
            return null;
        }

        try {
            copyFile(new File(path), copy);
        } catch (IOException e) {
            AppLog.e(T.MEDIA, "Couldn't copy the media to remove its location", e);
            deleteWithDir(copy);
            return null;
        }

        if (!org.wordpress.android.fluxc.utils.MediaUtils.stripLocation(copy.getPath())) {
            deleteWithDir(copy);
            return null;
        }

        return Uri.fromFile(copy);
    }

    /**
     * Resolves the mime type of a file that is about to be uploaded the same way the uploaded
     * {@link MediaModel}'s own mime type is resolved, so that this check and the one
     * {@code MediaStore.stripLocation} makes can't disagree about the same file. See
     * {@code FluxCUtils#mediaModelFromLocalUri}.
     *
     * @return the mime type, defaulting to {@code image/jpeg} like the MediaModel does when nothing else names one
     */
    @NonNull
    private static String resolveMimeType(@NonNull Context context, @NonNull Uri mediaUri, @NonNull String path) {
        String mimeType = context.getContentResolver().getType(mediaUri);
        if (mimeType == null || mimeType.isEmpty()) {
            String extension = org.wordpress.android.fluxc.utils.MediaUtils.getExtension(path);
            mimeType = extension == null
                    ? null
                    : MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT));
        }
        return mimeType == null || mimeType.isEmpty() ? DEFAULT_MIME_TYPE : mimeType;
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

    /** Also drops the directory {@link #createProcessedMediaFile} made for this file alone. */
    private static void deleteWithDir(@NonNull File file) {
        file.delete();
        File dir = file.getParentFile();
        if (dir != null) {
            dir.delete();
        }
    }

    /**
     * Both {@link ImageUtils#optimizeImage} and {@link ImageUtils#rotateImageIfNecessary} write their result with
     * {@link File#createTempFile}, which appends a random number to the file name. Since the uploaded media is named
     * after the file we send to the server, that random number would end up in the media library. Move the processed
     * file to a directory of its own so it can be given the original file name back.
     * See https://github.com/wordpress-mobile/WordPress-Android/issues/20468
     *
     * @return the path of the renamed file, or {@code processedPath} when the file couldn't be renamed
     */
    @NonNull
    private static String retainOriginalFileName(@NonNull Context context, @NonNull String originalPath,
                                                 @NonNull String processedPath) {
        // the processing steps return the original path when there was nothing to do
        if (originalPath.equals(processedPath)) {
            return processedPath;
        }

        File processedFile = new File(processedPath);
        String targetName = MediaFileNameUtils
                .buildProcessedFileName(new File(originalPath).getName(), processedFile.getName());
        if (targetName == null || targetName.equals(processedFile.getName())) {
            return processedPath;
        }

        File targetDir = createProcessedMediaDir(context);
        if (targetDir == null) {
            return processedPath;
        }

        File targetFile = new File(targetDir, targetName);
        if (!processedFile.renameTo(targetFile)) {
            AppLog.w(T.MEDIA, "Couldn't restore the original file name of " + processedPath);
            targetDir.delete();
            return processedPath;
        }

        return targetFile.getPath();
    }

    /**
     * Deletes the leftovers of previous sessions from the processed media cache. The app has no single point where
     * it knows an upload is done with its local copy, and a failed optimization leaves its output behind, so the
     * files are dropped once they are old enough not to belong to an upload that is still running.
     *
     * @param pathsInUse the local paths of the media that still has to be uploaded. Their directories are kept
     *                   however old they are, since the processed file is the only copy the upload has left: an
     *                   upload can stay pending for weeks when it is queued offline or keeps failing, and deleting
     *                   its file would make it impossible to ever upload.
     */
    public static void deleteOldProcessedMedia(@NonNull Context context, long maxAgeMs,
                                               @NonNull Collection<String> pathsInUse) {
        File[] dirs = new File(context.getCacheDir(), PROCESSED_MEDIA_CACHE_DIR).listFiles();
        if (dirs == null) {
            return;
        }

        // every processed file has a directory of its own, so its parent is enough to tell the directory is in use
        Set<String> dirsInUse = new HashSet<>();
        for (String path : pathsInUse) {
            File parentDir = new File(path).getParentFile();
            if (parentDir != null) {
                dirsInUse.add(parentDir.getAbsolutePath());
            }
        }

        long oldestAllowed = System.currentTimeMillis() - maxAgeMs;
        for (File dir : dirs) {
            if (dirsInUse.contains(dir.getAbsolutePath()) || dir.lastModified() >= oldestAllowed) {
                continue;
            }
            if (!deleteRecursively(dir)) {
                AppLog.w(T.MEDIA, "Couldn't delete the processed media directory " + dir.getName());
            }
        }
    }

    private static boolean deleteRecursively(@NonNull File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        return file.delete();
    }

    /**
     * Creates a {@link File} the app can write processed media to without having to alter {@code fileName} to keep it
     * unique, so that the media keeps that name once uploaded.
     *
     * @return the file to write to, or null when its parent directory couldn't be created
     */
    @Nullable
    public static File createProcessedMediaFile(@NonNull Context context, @NonNull String fileName) {
        File dir = createProcessedMediaDir(context);
        return dir == null ? null : new File(dir, fileName);
    }

    @Nullable
    private static File createProcessedMediaDir(@NonNull Context context) {
        File parentDir = new File(context.getCacheDir(), PROCESSED_MEDIA_CACHE_DIR);
        for (int attempt = 0; attempt < MAX_PROCESSED_MEDIA_DIR_ATTEMPTS; attempt++) {
            // mkdirs() returns false when the directory already exists, which keeps the names unique
            File dir = new File(parentDir, String.valueOf(PROCESSED_MEDIA_DIR_COUNTER.getAndIncrement()));
            if (dir.mkdirs()) {
                return dir;
            }
        }

        AppLog.w(T.MEDIA, "Couldn't create a cache directory for the processed media");
        return null;
    }

    public static boolean isVideoOptimizationEnabled() {
        return AppPrefs.isVideoOptimize();
    }

    /**
     * Given a media error returns the error message to display on the UI.
     *
     * @param error The media error occurred
     * @return String The associated error message.
     */
    public static @Nullable
    String getErrorMessage(final Context context, final MediaModel media, final MediaError error) {
        if (context == null || error == null) {
            return null;
        }

        switch (error.type) {
            case FS_READ_PERMISSION_DENIED:
                return context.getString(R.string.error_media_insufficient_fs_permissions);
            case NOT_FOUND:
                return context.getString(R.string.error_media_not_found);
            case AUTHORIZATION_REQUIRED:
            case NOT_AUTHENTICATED:
                return context.getString(R.string.media_error_no_permission_upload);
            case REQUEST_TOO_LARGE:
                if (media == null) {
                    return null;
                }

                if (media.isVideo()) {
                    return context.getString(R.string.media_error_http_too_large_video_upload);
                } else {
                    return context.getString(R.string.media_error_http_too_large_photo_upload);
                }
            case SERVER_ERROR:
                return context.getString(R.string.media_error_internal_server_error);
            case TIMEOUT:
                return context.getString(R.string.media_error_timeout);
            case CONNECTION_ERROR:
                return context.getString(R.string.connection_to_server_lost);
            case EXCEEDS_FILESIZE_LIMIT:
                return context.getString(R.string.media_error_exceeds_php_filesize);
            case EXCEEDS_MEMORY_LIMIT:
                return context.getString(R.string.media_error_exceeds_memory_limit);
            case PARSE_ERROR:
                return context.getString(R.string.error_media_parse_error);
            case INTERRUPTED:
            case GENERIC_ERROR:
                return context.getString(R.string.error_generic_error);
            case EXCEEDS_SITE_SPACE_QUOTA_LIMIT:
                return context.getString(R.string.error_media_not_enough_storage);
            case LOCATION_STRIP_FAILED:
                return context.getString(R.string.error_media_location_not_removed);
            case XMLRPC_OPERATION_NOT_ALLOWED:
                return context.getString(R.string.error_media_xmlrpc_not_allowed);
            case XMLRPC_UPLOAD_ERROR:
                return context.getString(R.string.error_media_xmlrcp_server_error);
            case MALFORMED_MEDIA_ARG:
                return getMalformedMediaArgErrorMessage(context, error.mErrorSubType);
        }
        return null;
    }

    private static @Nullable String getMalformedMediaArgErrorMessage(
            final Context context,
            @Nullable final MediaErrorSubType errorSubType
    ) {
        if (!(errorSubType instanceof MalformedMediaArgSubType)) return null;

        String errorMessage = null;

        switch (((MalformedMediaArgSubType) errorSubType).getType()) {
            case MEDIA_WAS_NULL:
                errorMessage = context.getString(R.string.error_media_unexpected_null_value);
                break;
            case UNSUPPORTED_MIME_TYPE:
                errorMessage = context.getString(R.string.error_media_file_type_not_allowed);
                break;
            case NOT_VALID_LOCAL_FILE_PATH:
                errorMessage = context.getString(R.string.error_media_unexpected_empty_media_file_path);
                break;
            case MEDIA_FILE_NOT_FOUND_LOCALLY:
                errorMessage = context.getString(R.string.error_media_could_not_find_media_in_path);
                break;
            case DIRECTORY_PATH_SUPPLIED_FILE_NEEDED:
                errorMessage = context.getString(R.string.error_media_path_is_directory);
                break;
            case NO_ERROR:
                errorMessage = null;
                break;
        }
        return errorMessage;
    }

    private static void showSDCardRequiredDialog(Context context) {
        AlertDialog.Builder dialogBuilder = new MaterialAlertDialogBuilder(context);
        dialogBuilder.setTitle(context.getResources().getText(R.string.sdcard_title));
        dialogBuilder.setMessage(context.getResources().getText(R.string.sdcard_message));
        dialogBuilder.setPositiveButton(context.getString(android.R.string.ok), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int whichButton) {
                dialog.dismiss();
            }
        });
        dialogBuilder.setCancelable(true);
        dialogBuilder.create().show();
    }

    public static void launchVideoLibrary(Activity activity, boolean multiSelect) {
        activity.startActivityForResult(prepareVideoLibraryIntent(activity, multiSelect),
                                        RequestCodes.VIDEO_LIBRARY);
    }

    public static void launchMediaLibrary(Activity activity, boolean multiSelect) {
        activity.startActivityForResult(prepareMediaLibraryIntent(activity, multiSelect),
                RequestCodes.MEDIA_LIBRARY);
    }

    public static Plan getSitePlanForMimeTypes(SiteModel site) {
        if (site.isWPCom()) {
            if (SiteUtils.onFreePlan(site)) {
                return Plan.WP_COM_FREE;
            } else {
                return Plan.WP_COM_PAID;
            }
        } else {
            return Plan.SELF_HOSTED;
        }
    }

    public static boolean isMimeTypeSupportedBySitePlan(SiteModel site, String mimeType) {
        return Arrays.asList(new MimeTypes().getAllTypes(getSitePlanForMimeTypes(site))).contains(mimeType);
    }

    /**
     * Returns the MIME type a content:// URI resolves to, lower-cased, or null when this isn't a content
     * URI or the provider doesn't know the type. A content URI carries no file extension, so asking the
     * provider is the only way to tell an image from a video or an audio file - the extension checks in
     * MediaUtils can't answer that. Callers hand the result a prefix check and fall back to those
     * extension checks when it is null.
     */
    @Nullable public static String resolveMimeType(@NonNull Context context, @Nullable String uri) {
        if (uri == null || uri.isEmpty() || !UrlUtils.isContentUri(uri)) {
            return null;
        }

        String mimeType = context.getContentResolver().getType(Uri.parse(uri));
        return mimeType == null || mimeType.isEmpty() ? null : mimeType.toLowerCase(Locale.ROOT);
    }

    public static void launchChooserWithContext(
            Activity activity,
            OpenSystemPicker openSystemPicker,
            UiHelpers uiHelpers,
            int requestCode
    ) {
        activity.startActivityForResult(prepareChooserIntent(activity, openSystemPicker, uiHelpers),
                requestCode);
    }

    private static Intent preparePictureLibraryIntent(Context context, boolean multiSelect) {
        return prepareIntent(context, multiSelect, Intent.ACTION_GET_CONTENT, "image/*",
                new MimeTypes().getImageTypesOnly(), R.string.pick_photo);
    }

    private static Intent prepareVideoLibraryIntent(Context context, boolean multiSelect) {
        return prepareIntent(context, multiSelect, Intent.ACTION_GET_CONTENT, "video/*",
                new MimeTypes().getVideoTypesOnly(), R.string.pick_video);
    }

    private static Intent prepareMediaLibraryIntent(Context context, boolean multiSelect) {
        // Use broad wildcards rather than our explicit accepted-subtype list: on Android 13+ this
        // ACTION_GET_CONTENT routes to the system Photo Picker, which filters album/cloud contents by
        // an exact match against EXTRA_MIME_TYPES. An explicit list (image/jpeg, image/heic, ...) makes
        // Google Photos albums appear empty because cloud items may not report a matching subtype.
        return prepareIntent(context, multiSelect, Intent.ACTION_GET_CONTENT, "*/*",
                new String[]{"image/*", "video/*"}, R.string.pick_media);
    }

    private static Intent prepareIntent(Context context, boolean multiSelect, String action, String intentType,
                                        String[] mimeTypes, @StringRes int title) {
        Intent intent = new Intent(action);
        intent.setType(intentType);
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        if (multiSelect) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return Intent.createChooser(intent, context.getString(title));
    }

    private static Intent prepareChooserIntent(
            Context context,
            OpenSystemPicker openSystemPicker,
            UiHelpers uiHelpers
    ) {
        ChooserContext chooserContext = openSystemPicker.getChooserContext();
        Intent intent = new Intent(chooserContext.getIntentAction());
        intent.setType(chooserContext.getMediaTypeFilter());
        intent.putExtra(Intent.EXTRA_MIME_TYPES, openSystemPicker.getMimeTypes().toArray(new String[0]));
        if (openSystemPicker.getAllowMultipleSelection()) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return Intent.createChooser(intent, uiHelpers.getTextOfUiString(context, chooserContext.getTitle()));
    }

    public static void launchVideoCamera(Activity activity) {
        activity.startActivityForResult(prepareVideoCameraIntent(), RequestCodes.TAKE_VIDEO);
    }

    private static Intent prepareVideoCameraIntent() {
        return new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
    }

    public static void launchPictureLibrary(Activity activity, boolean multiSelect) {
        activity.startActivityForResult(
                preparePictureLibraryIntent(activity, multiSelect),
                RequestCodes.PICTURE_LIBRARY);
    }

    private static Intent prepareGalleryIntent(String title) {
        Intent intent = new Intent(Intent.ACTION_PICK);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new MimeTypes().getImageTypesOnly());
        return Intent.createChooser(intent, title);
    }

    public static void launchCamera(Activity activity, String applicationId, LaunchCameraCallback callback) {
        Intent intent = prepareLaunchCamera(activity, applicationId, callback);
        if (intent != null) {
            // Check if there is an app that can handle the camera intent
            if (intent.resolveActivity(activity.getPackageManager()) != null) {
                activity.startActivityForResult(intent, RequestCodes.TAKE_PHOTO);
            } else {
                // Handle the case where no camera app is available
                callback.onCameraError(activity.getString(R.string.error_no_camera_available));
            }
        }
    }

    private static Intent prepareLaunchCamera(Context context, String applicationId, LaunchCameraCallback callback) {
        String state = android.os.Environment.getExternalStorageState();
        if (!state.equals(android.os.Environment.MEDIA_MOUNTED)) {
            showSDCardRequiredDialog(context);
            return null;
        } else {
            try {
                return getLaunchCameraIntent(context, applicationId, callback);
            } catch (IOException e) {
                // No need to write log here
                return null;
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent getLaunchCameraIntent(Context context, String applicationId, LaunchCameraCallback callback)
            throws IOException {
        File externalStoragePublicDirectory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
        String mediaCapturePath =
                externalStoragePublicDirectory + File.separator + "Camera" + File.separator + "wp-" + System
                        .currentTimeMillis() + ".jpg";

        // make sure the directory we plan to store the recording in exists
        File directory = new File(mediaCapturePath).getParentFile();
        if (directory == null || (!directory.exists() && !directory.mkdirs())) {
            try {
                throw new IOException("Path to file could not be created: " + mediaCapturePath);
            } catch (IOException e) {
                AppLog.e(T.MEDIA, e);
                throw e;
            }
        }

        Uri fileUri;
        try {
            fileUri = FileProvider.getUriForFile(context, applicationId + ".provider", new File(mediaCapturePath));
        } catch (IllegalArgumentException e) {
            AppLog.e(T.MEDIA, "Cannot access the file planned to store the new media", e);
            throw new IOException("Cannot access the file planned to store the new media");
        } catch (NullPointerException e) {
            AppLog.e(T.MEDIA, "Cannot access the file planned to store the new media - "
                              + "FileProvider.getUriForFile cannot find a valid provider for the authority: "
                              + applicationId + ".provider", e);
            throw new IOException("Cannot access the file planned to store the new media");
        }

        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, fileUri);

        if (callback != null) {
            callback.onMediaCapturePathReady(mediaCapturePath);
        }
        return intent;
    }

    public static int getPlaceholder(@Nullable String url, @Nullable String mimeType) {
        String mime = StringUtils.notNullStr(mimeType);
        if (mime.startsWith("image/") || MediaUtils.isValidImage(url)) {
            return R.drawable.ic_image_white_24dp;
        } else if (mime.startsWith("video/") || MediaUtils.isVideo(url)) {
            return R.drawable.ic_video_camera_white_24dp;
        } else if (mime.startsWith("audio/") || MediaUtils.isAudio(url)) {
            return R.drawable.ic_audio_white_24dp;
        }

        // fall back to the MIME type's extension when the name has none, e.g. a picked "Quarterly report"
        String extension = org.wordpress.android.fluxc.utils.MediaUtils.getExtension(url);
        if (extension == null) {
            extension = MediaUtils.getExtensionForMimeType(mimeType);
        }
        switch (extension.toLowerCase(Locale.ROOT)) {
            case "pdf":
                return R.drawable.ic_file_pdf_white_24dp;
            case "doc":
            case "docx":
            case "odt":
            case "rtf":
            case "pages":
                return R.drawable.ic_file_document_white_24dp;
            case "txt":
                return R.drawable.ic_file_text_white_24dp;
            case "xls":
            case "xlsx":
            case "ods":
            case "csv":
            case "numbers":
                return R.drawable.ic_file_spreadsheet_white_24dp;
            case "ppt":
            case "pptx":
            case "pps":
            case "ppsx":
            case "odp":
            case "key":
                return R.drawable.ic_file_presentation_white_24dp;
            case "zip":
                return R.drawable.ic_file_archive_white_24dp;
            default:
                return R.drawable.ic_file_generic_white_24dp;
        }
    }

    /**
     * Returns a poster (thumbnail) URL given a VideoPress video URL
     *
     * @param videoUrl the remote URL to the VideoPress video
     */
    public static String getVideoPressVideoPosterFromURL(String videoUrl) {
        String posterUrl = "";

        if (videoUrl != null) {
            int fileTypeLocation = videoUrl.lastIndexOf(".");
            if (fileTypeLocation > 0) {
                posterUrl = videoUrl.substring(0, fileTypeLocation) + "_std.original.jpg";
            }
        }

        return posterUrl;
    }

    /*
     * passes a newly-created media file to the media scanner service so it's available to
     * the media content provider - use this after capturing or downloading media to ensure
     * that it appears in the stock Gallery app
     */
    public static void scanMediaFile(@NonNull Context context, @NonNull String localMediaPath) {
        MediaScannerConnection.scanFile(context,
                                        new String[]{localMediaPath}, null,
                                        new MediaScannerConnection.OnScanCompletedListener() {
                                            public void onScanCompleted(String path, Uri uri) {
                                                AppLog.d(T.MEDIA, "Media scanner finished scanning " + path);
                                            }
                                        });
    }

    /*
     * returns true if the current user has permission to upload new media to the passed site
     */
    public static boolean currentUserCanUploadMedia(@NonNull SiteModel site) {
        boolean isSelfHosted = !site.isUsingWpComRestApi();
        // self-hosted sites don't have capabilities so always return true
        return isSelfHosted || site.getHasCapabilityUploadFiles();
    }


    public interface MediaFetchDoNext {
        void doNext(Uri uri);
    }

    /**
     * Downloads the {@code mediaUri} and returns the {@link Uri} for the downloaded file
     * <p>
     * If the {@code mediaUri} is already in the the local store, or already points at a readable local file, no
     * download will be done and the given {@code mediaUri} will be returned instead. This may return null if the
     * download fails.
     * <p>
     * The current thread is blocked until the download is finished.
     *
     * @return A local {@link Uri} or null if the download failed
     */
    public static @Nullable Uri fetchMedia(@NonNull Context context, @NonNull Uri mediaUri) {
        if (MediaUtils.isInMediaStore(mediaUri) || isReadableFile(mediaUri)) {
            return mediaUri;
        }

        try {
            // Do not download the file in async task. See
            // https://github.com/wordpress-mobile/WordPress-Android/issues/5818
            return MediaUtils.downloadExternalMedia(context, mediaUri);
        } catch (IllegalStateException e) {
            // Ref: https://github.com/wordpress-mobile/WordPress-Android/issues/5823
            AppLog.e(AppLog.T.UTILS, "Can't download the media at: " + mediaUri + " See issue #5823", e);
            return null;
        } catch (IllegalArgumentException e) {
            // Ref: https://github.com/wordpress-mobile/WordPress-Android/issues/20615
            AppLog.e(AppLog.T.UTILS, "Can't download the media at: " + mediaUri + ": ", e);
            return null;
        } catch (SecurityException e) {
            // Ref: https://github.com/wordpress-mobile/WordPress-Android/issues/19438
            AppLog.e(AppLog.T.UTILS, "Can't access the media at: " + mediaUri + ": ", e);
            return null;
        }
    }

    /**
     * A file:// URI is already a local copy, so downloading it again only duplicates it. Worse, the copy loses the
     * file name: {@link MediaUtils#downloadExternalMedia} reads the name from {@code OpenableColumns.DISPLAY_NAME},
     * and querying the content resolver for a file:// URI resolves no provider and returns null, which sends the name
     * to the {@code wp-<timestamp>} fallback. That is what renamed media shared into the app, since
     * {@link org.wordpress.android.ui.ShareIntentReceiverActivity} hands over the copy it already made.
     * See https://github.com/wordpress-mobile/WordPress-Android/issues/20468
     *
     * @return whether {@code mediaUri} points at a local file that exists, so the caller can use it as it is
     */
    private static boolean isReadableFile(@NonNull Uri mediaUri) {
        if (!MediaUtils.isFile(mediaUri)) {
            return false;
        }

        // a missing file must still go down the download path, so that its failure is reported as it is today
        String path = mediaUri.getPath();
        return path != null && new File(path).exists();
    }

    /**
     * Downloads the given {@code mediaUri} and calls {@code listener} if successful
     * <p>
     * If the download fails, a {@link android.widget.Toast} will be shown.
     *
     * @return A {@link Boolean} indicating whether the download was successful
     */
    public static boolean fetchMediaAndDoNext(Context context, Uri mediaUri, MediaFetchDoNext listener) {
        final Uri downloadedUri = fetchMedia(context, mediaUri);
        if (downloadedUri != null) {
            listener.doNext(downloadedUri);
            return true;
        } else {
            ToastUtils.showToast(context, R.string.error_downloading_image,
                    ToastUtils.Duration.SHORT);
            return false;
        }
    }

    public static List<Uri> retrieveImageEditorResult(Intent data) {
        if (data != null && data.hasExtra(PreviewImageFragment.ARG_EDIT_IMAGE_DATA)) {
            return convertEditImageOutputToListOfUris(data.getParcelableArrayListExtra(
                    PreviewImageFragment.ARG_EDIT_IMAGE_DATA));
        } else {
            return new ArrayList<Uri>();
        }
    }

    private static List<Uri> convertEditImageOutputToListOfUris(List<EditImageData.OutputData> data) {
        List<Uri> uris = new ArrayList<>(data.size());
        for (EditImageData.OutputData item : data) {
            uris.add(Uri.parse(item.getOutputFilePath()));
        }
        return uris;
    }

    public static List<Uri> retrieveMediaUris(Intent data) {
        ClipData clipData = data.getClipData();
        ArrayList<Uri> uriList = new ArrayList<>();
        if (clipData != null) {
            for (int i = 0; i < clipData.getItemCount(); i++) {
                ClipData.Item item = clipData.getItemAt(i);
                uriList.add(item.getUri());
            }
        } else {
            uriList.add(data.getData());
        }
        return uriList;
    }

    public static ArrayList<EditImageData.InputData> createListOfEditImageInputData(Context ctx, List<Uri> uris) {
        ArrayList<EditImageData.InputData> inputData = new ArrayList<>(uris.size());
        for (Uri uri : uris) {
            String outputFileExtension = getFileExtension(ctx, uri);
            inputData.add(new EditImageData.InputData(uri.toString(), null, outputFileExtension));
        }
        return inputData;
    }

    public static String getFileExtension(Context ctx, Uri uri) {
        String fileExtension;
        if (uri.getScheme() != null && uri.getScheme().equals(ContentResolver.SCHEME_CONTENT)) {
            ContentResolver cr = ctx.getContentResolver();
            String mimeType = cr.getType(uri);
            fileExtension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
        } else {
            fileExtension = MimeTypeMap.getFileExtensionFromUrl(uri.toString());
        }
        return fileExtension;
    }
}
