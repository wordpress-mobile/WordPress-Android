package org.wordpress.android.ui.posts

import android.net.Uri
import dagger.Reusable
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.MediaActionBuilder
import org.wordpress.android.fluxc.model.MediaModel
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState
import org.wordpress.android.fluxc.model.PostImmutableModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.MediaStore
import org.wordpress.android.fluxc.store.MediaStore.CancelMediaPayload
import org.wordpress.android.fluxc.store.UploadStore
import org.wordpress.android.ui.reader.utils.ReaderUtilsWrapper
import org.wordpress.android.ui.uploads.UploadServiceFacade
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.FluxCUtilsWrapper
import org.wordpress.android.util.MediaUtilsWrapper
import org.wordpress.android.util.SiteUtilsWrapper
import org.wordpress.android.util.StringUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.ResourceProvider
import javax.inject.Inject

const val EMPTY_LOCAL_POST_ID = -1

/**
 * Helper class for separating logic related to FeaturedImage upload.
 *
 * This class is not testable at the moment, since it uses Static methods and Android dependencies.
 * However, it at least separates this piece of business logic from the view layer.
 */
@Reusable
class FeaturedImageHelper @Inject constructor(
    private val uploadStore: UploadStore,
    private val mediaStore: MediaStore,
    private val uploadServiceFacade: UploadServiceFacade,
    private val resourceProvider: ResourceProvider,
    private val readerUtilsWrapper: ReaderUtilsWrapper,
    private val fluxCUtilsWrapper: FluxCUtilsWrapper,
    private val mediaUtilsWrapper: MediaUtilsWrapper,
    private val siteUtilsWrapper: SiteUtilsWrapper,
    private val dispatcher: Dispatcher,
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper
) {
    fun getFailedFeaturedImageUpload(post: PostImmutableModel): MediaModel? {
        val failedMediaForPost = uploadStore.getFailedMediaForPost(post)
        for (item in failedMediaForPost) {
            if (item != null && item.markedLocallyAsFeatured) {
                return item
            }
        }
        return null
    }

    fun retryFeaturedImageUpload(
        site: SiteModel,
        post: PostImmutableModel
    ): MediaModel? {
        val mediaModel = getFailedFeaturedImageUpload(post)
        if (mediaModel != null) {
            uploadServiceFacade.cancelFinalNotification(post)
            uploadServiceFacade.cancelFinalNotificationForMedia(site)
            mediaModel.setUploadState(MediaUploadState.QUEUED)
            dispatcher.dispatch(MediaActionBuilder.newUpdateMediaAction(mediaModel))
            startUploadService(mediaModel)

            trackFeaturedImageEvent(TrackableEvent.IMAGE_UPLOAD_RETRY_CLICKED, post.id)
        }
        return mediaModel
    }

    private fun startUploadService(media: MediaModel) {
        val mediaList = ArrayList<MediaModel>()
        mediaList.add(media)
        uploadServiceFacade.uploadMedia(mediaList, "FeaturedImageHelper#startUploadService")
    }

    fun queueFeaturedImageForUpload(
        localPostId: Int,
        site: SiteModel,
        uri: Uri,
        mimeType: String?
    ): EnqueueFeaturedImageResult {
        // The picked image is uploaded as it is, so it is the user's own file: remove its location from a copy of
        // it rather than letting the uploader rewrite a file the app doesn't own. See CMM-2985.
        val uriToUpload = stripLocation(uri) ?: return EnqueueFeaturedImageResult.LOCATION_STRIP_FAILED
        val media = fluxCUtilsWrapper.mediaModelFromLocalUri(uriToUpload, mimeType, site.id)
            ?: return EnqueueFeaturedImageResult.FILE_NOT_FOUND
        if (localPostId != EMPTY_LOCAL_POST_ID) {
            media.localPostId = localPostId
        } else {
            AppLog.e(T.MEDIA, "Upload featured image can't be invoked without a valid local post id.")
            return EnqueueFeaturedImageResult.INVALID_POST_ID
        }
        media.markedLocallyAsFeatured = true

        dispatcher.dispatch(MediaActionBuilder.newUpdateMediaAction(media))
        startUploadService(media)
        return EnqueueFeaturedImageResult.SUCCESS
    }

    /**
     * @return a copy of [uri] without its location, [uri] itself when it has no file path to read, or null when
     * the location couldn't be removed, in which case the image must not be uploaded.
     */
    private fun stripLocation(uri: Uri): Uri? {
        val path = mediaUtilsWrapper.getRealPathFromURI(uri)?.takeIf { it.isNotEmpty() } ?: return uri
        return mediaUtilsWrapper.stripMediaLocation(uri, path)
    }

    fun queueFeaturedImageForUpload(
        localPostId: Int,
        media: MediaModel
    ): EnqueueFeaturedImageResult {
        if (localPostId != EMPTY_LOCAL_POST_ID) {
            media.localPostId = localPostId
        } else {
            AppLog.e(T.MEDIA, "Upload featured image can't be invoked without a valid local post id.")
            return EnqueueFeaturedImageResult.INVALID_POST_ID
        }
        media.markedLocallyAsFeatured = true

        dispatcher.dispatch(MediaActionBuilder.newUpdateMediaAction(media))
        startUploadService(media)
        return EnqueueFeaturedImageResult.SUCCESS
    }

    fun cancelFeaturedImageUpload(
        site: SiteModel,
        post: PostImmutableModel,
        cancelFailedOnly: Boolean
    ) {
        var mediaModel: MediaModel? = getFailedFeaturedImageUpload(post)
        if (!cancelFailedOnly && mediaModel == null) {
            mediaModel = uploadServiceFacade.getPendingOrInProgressFeaturedImageUploadForPost(post)
        }
        if (mediaModel != null) {
            val payload = CancelMediaPayload(site, mediaModel, true)
            dispatcher.dispatch(MediaActionBuilder.newCancelMediaUploadAction(payload))
            uploadServiceFacade.cancelFinalNotification(post)
            uploadServiceFacade.cancelFinalNotificationForMedia(site)

            trackFeaturedImageEvent(TrackableEvent.IMAGE_UPLOAD_CANCELED, post.id)
        }
    }

    fun createCurrentFeaturedImageState(site: SiteModel, post: PostImmutableModel): FeaturedImageData {
        var uploadModel: MediaModel? = uploadServiceFacade.getPendingOrInProgressFeaturedImageUploadForPost(post)
        if (uploadModel != null) {
            return FeaturedImageData(FeaturedImageState.IMAGE_UPLOAD_IN_PROGRESS, uploadModel.filePath)
        }
        uploadModel = getFailedFeaturedImageUpload(post)
        if (uploadModel != null) {
            return FeaturedImageData(FeaturedImageState.IMAGE_UPLOAD_FAILED, uploadModel.filePath)
        }
        if (!post.hasFeaturedImage()) {
            return FeaturedImageData(FeaturedImageState.IMAGE_EMPTY, null)
        }

        val media = mediaStore.getSiteMediaWithId(site, post.featuredImageId) ?: return FeaturedImageData(
            FeaturedImageState.IMAGE_EMPTY,
            null
        )

        // Resize from the full-size media URL so it loads quickly without being pixelated.
        // MediaModel.thumbnailUrl is WP.com's 150px render and Photon can't upscale it.
        val maxDimen = resourceProvider.getDimensionPixelSize(R.dimen.post_settings_featured_image_height_max)
        val mediaUri = StringUtils.notNullStr(media.url)

        val photonUrl = if (site.isSelfHostedAdmin) {
            mediaUri
        } else {
            readerUtilsWrapper.getResizedImageUrl(
                mediaUri,
                maxDimen,
                maxDimen,
                siteUtilsWrapper.getAccessibilityInfoFromSite(site)
            )
        }
        return FeaturedImageData(FeaturedImageState.REMOTE_IMAGE_LOADING, photonUrl)
    }

    fun trackFeaturedImageEvent(
        event: TrackableEvent,
        postId: Int
    ) = analyticsTrackerWrapper.track(event.label, mapOf(POST_ID_KEY to postId))

    data class FeaturedImageData(val uiState: FeaturedImageState, val mediaUri: String?)

    enum class FeaturedImageState(
        val buttonVisible: Boolean = false,
        val imageViewVisible: Boolean = false,
        val localImageViewVisible: Boolean = false,
        val progressOverlayVisible: Boolean = false,
        val retryOverlayVisible: Boolean = false
    ) {
        IMAGE_EMPTY(buttonVisible = true),
        REMOTE_IMAGE_LOADING(localImageViewVisible = true, imageViewVisible = true),
        REMOTE_IMAGE_SET(imageViewVisible = true),
        IMAGE_UPLOAD_IN_PROGRESS(localImageViewVisible = true, progressOverlayVisible = true),
        IMAGE_UPLOAD_FAILED(localImageViewVisible = true, retryOverlayVisible = true);
    }

    enum class EnqueueFeaturedImageResult {
        FILE_NOT_FOUND, INVALID_POST_ID, LOCATION_STRIP_FAILED, SUCCESS
    }

    enum class TrackableEvent(val label: Stat) {
        IMAGE_SET_CLICKED(Stat.FEATURED_IMAGE_SET_CLICKED_POST_SETTINGS),
        IMAGE_PICKED_POST_SETTINGS(Stat.FEATURED_IMAGE_PICKED_POST_SETTINGS),
        IMAGE_PICKED_GUTENBERG_EDITOR(Stat.FEATURED_IMAGE_PICKED_GUTENBERG_EDITOR),
        IMAGE_REMOVED_GUTENBERG_EDITOR(Stat.FEATURED_IMAGE_REMOVED_GUTENBERG_EDITOR),
        IMAGE_UPLOAD_CANCELED(Stat.FEATURED_IMAGE_UPLOAD_CANCELED_POST_SETTINGS),
        IMAGE_UPLOAD_RETRY_CLICKED(Stat.FEATURED_IMAGE_UPLOAD_RETRY_CLICKED_POST_SETTINGS),
        IMAGE_REMOVE_CLICKED(Stat.FEATURED_IMAGE_REMOVE_CLICKED_POST_SETTINGS)
    }

    companion object {
        private const val POST_ID_KEY = "post_id"
    }
}
