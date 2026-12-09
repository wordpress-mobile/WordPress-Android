package org.wordpress.android.fluxc.persistence;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.wellsql.generated.MediaModelTable;
import com.yarolegovich.wellsql.ConditionClauseBuilder;
import com.yarolegovich.wellsql.SelectQuery;
import com.yarolegovich.wellsql.WellCursor;
import com.yarolegovich.wellsql.WellSql;

import org.wordpress.android.fluxc.model.MediaModel;
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState;
import org.wordpress.android.fluxc.model.SiteModel;
import org.wordpress.android.fluxc.utils.MimeType.Type;
import org.wordpress.android.fluxc.utils.MimeTypes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MediaSqlUtils {
    // Matched exactly, since a "text" substring would also match application/vnd.oasis.opendocument.text
    private static final List<String> NON_APPLICATION_DOCUMENT_TYPES =
            new MimeTypes().getNonApplicationDocumentTypes();

    /**
     * The MIME type groups a Documents fetch asks the server for. The load-more offset and the prune after a refresh
     * use the same groups, so they count and delete exactly what the server was asked for.
     */
    public static final List<String> DOCUMENT_MIME_TYPE_GROUPS =
            Collections.unmodifiableList(Arrays.asList(Type.APPLICATION.getValue(), Type.TEXT.getValue()));

    @NonNull
    public static List<MediaModel> getAllSiteMedia(@NonNull SiteModel siteModel) {
        return getAllSiteMediaQuery(siteModel).getAsModel();
    }

    @NonNull
    public static List<MediaModel> getMediaWithStates(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates) {
        return getMediaWithStatesQuery(site, uploadStates).getAsModel();
    }

    @NonNull
    public static WellCursor<MediaModel> getMediaWithStatesAsCursor(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates) {
        return getMediaWithStatesQuery(site, uploadStates).getAsCursor();
    }

    @NonNull
    public static List<MediaModel> getMediaWithStatesAndMimeType(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates,
            @NonNull List<String> mimeTypeGroups) {
        return withMimeTypeGroups(WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .isIn(MediaModelTable.UPLOAD_STATE, uploadStates), mimeTypeGroups)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsModel();
    }

    @NonNull
    public static WellCursor<MediaModel> getImagesWithStatesAsCursor(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .contains(MediaModelTable.MIME_TYPE, Type.IMAGE.getValue())
                .isIn(MediaModelTable.UPLOAD_STATE, uploadStates)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsCursor();
    }

    @NonNull
    public static WellCursor<MediaModel> getUnattachedMediaWithStates(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .equals(MediaModelTable.POST_ID, 0)
                .isIn(MediaModelTable.UPLOAD_STATE, uploadStates)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsCursor();
    }

    @NonNull
    private static SelectQuery<MediaModel> getAllSiteMediaQuery(@NonNull SiteModel siteModel) {
        return WellSql.select(MediaModel.class)
                .where().equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId()).endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    private static SelectQuery<MediaModel> getMediaWithStatesQuery(
            @NonNull SiteModel site,
            @NonNull List<String> uploadStates) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .isIn(MediaModelTable.UPLOAD_STATE, uploadStates)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    public static List<MediaModel> getSiteMediaWithId(@NonNull SiteModel siteModel, long mediaId) {
        return WellSql.select(MediaModel.class).where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .equals(MediaModelTable.MEDIA_ID, mediaId)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsModel();
    }

    @NonNull
    public static List<MediaModel> getSiteMediaWithIds(
            @NonNull SiteModel siteModel,
            @NonNull List<Long> mediaIds) {
        return getSiteMediaWithIdsQuery(siteModel, mediaIds).getAsModel();
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteMediaWithIdsQuery(
            @NonNull SiteModel siteModel,
            @NonNull List<Long> mediaIds) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .isIn(MediaModelTable.MEDIA_ID, mediaIds)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @Nullable
    public static MediaModel getMediaWithLocalId(int localMediaId) {
        List<MediaModel> result = WellSql.select(MediaModel.class).where()
                .equals(MediaModelTable.ID, localMediaId)
                .endWhere()
                .getAsModel();
        if (result.isEmpty()) {
            return null;
        } else {
            return result.get(0);
        }
    }

    @NonNull
    public static List<MediaModel> searchSiteMedia(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return searchSiteMediaQuery(siteModel, searchTerm).getAsModel();
    }

    @NonNull
    public static List<MediaModel> searchSiteImages(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return searchSiteMediaByMimeTypeQuery(siteModel, searchTerm, Type.IMAGE.getValue()).getAsModel();
    }

    @NonNull
    public static List<MediaModel> searchSiteAudio(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return searchSiteMediaByMimeTypeQuery(siteModel, searchTerm, Type.AUDIO.getValue()).getAsModel();
    }

    @NonNull
    public static List<MediaModel> searchSiteVideos(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return searchSiteMediaByMimeTypeQuery(siteModel, searchTerm, Type.VIDEO.getValue()).getAsModel();
    }

    @NonNull
    public static List<MediaModel> searchSiteDocuments(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return searchSiteMediaByMimeTypeQuery(
                siteModel, searchTerm, Type.APPLICATION.getValue(), NON_APPLICATION_DOCUMENT_TYPES
        ).getAsModel();
    }

    @NonNull
    private static SelectQuery<MediaModel> searchSiteMediaQuery(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .beginGroup()
                    .contains(MediaModelTable.TITLE, searchTerm)
                    .or().contains(MediaModelTable.FILE_NAME, searchTerm)
                    .or().contains(MediaModelTable.CAPTION, searchTerm)
                    .or().contains(MediaModelTable.DESCRIPTION, searchTerm)
                    .or().contains(MediaModelTable.MIME_TYPE, searchTerm)
                .endGroup()
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    private static SelectQuery<MediaModel> searchSiteMediaByMimeTypeQuery(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm,
            @NonNull String mimeTypePrefix) {
        return searchSiteMediaByMimeTypeQuery(siteModel, searchTerm, mimeTypePrefix, Collections.emptyList());
    }

    @NonNull
    private static SelectQuery<MediaModel> searchSiteMediaByMimeTypeQuery(
            @NonNull SiteModel siteModel,
            @NonNull String searchTerm,
            @NonNull String mimeTypePrefix,
            @NonNull List<String> exactMimeTypes) {
        return withMimeType(WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId()), mimeTypePrefix, exactMimeTypes)
                .beginGroup()
                    .contains(MediaModelTable.TITLE, searchTerm)
                    .or().contains(MediaModelTable.FILE_NAME, searchTerm)
                    .or().contains(MediaModelTable.CAPTION, searchTerm)
                    .or().contains(MediaModelTable.DESCRIPTION, searchTerm)
                .endGroup()
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    public static List<MediaModel> getSiteImages(@NonNull SiteModel siteModel) {
        return getSiteImagesQuery(siteModel).getAsModel();
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteImagesQuery(@NonNull SiteModel siteModel) {
        return getSiteMediaByMimeTypeQuery(siteModel, Type.IMAGE.getValue());
    }

    @NonNull
    public static List<MediaModel> getSiteImagesExcluding(
            @NonNull SiteModel siteModel,
            @NonNull List<Long> filter) {
        return getSiteImagesExcludingQuery(siteModel, filter).getAsModel();
    }

    @NonNull
    public static List<MediaModel> getSiteVideos(@NonNull SiteModel siteModel) {
        return getSiteVideosQuery(siteModel).getAsModel();
    }

    @NonNull
    public static List<MediaModel> getSiteDocuments(@NonNull SiteModel siteModel) {
        return getSiteDocumentsQuery(siteModel).getAsModel();
    }

    @NonNull
    public static List<MediaModel> getSiteAudio(@NonNull SiteModel siteModel) {
        return getSiteAudioQuery(siteModel).getAsModel();
    }

    @NonNull
    public static SelectQuery<MediaModel> getSiteImagesExcludingQuery(
            @NonNull SiteModel siteModel,
            @NonNull List<Long> filter) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .contains(MediaModelTable.MIME_TYPE, Type.IMAGE.getValue())
                .isNotIn(MediaModelTable.MEDIA_ID, filter)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteVideosQuery(@NonNull SiteModel siteModel) {
        return getSiteMediaByMimeTypeQuery(siteModel, Type.VIDEO.getValue());
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteAudioQuery(@NonNull SiteModel siteModel) {
        return getSiteMediaByMimeTypeQuery(siteModel, Type.AUDIO.getValue());
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteDocumentsQuery(@NonNull SiteModel siteModel) {
        return getSiteMediaByMimeTypeQuery(siteModel, Type.APPLICATION.getValue(), NON_APPLICATION_DOCUMENT_TYPES);
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteMediaByMimeTypeQuery(
            @NonNull SiteModel siteModel,
            @NonNull String mimeTypePrefix) {
        return getSiteMediaByMimeTypeQuery(siteModel, mimeTypePrefix, Collections.emptyList());
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteMediaByMimeTypeQuery(
            @NonNull SiteModel siteModel,
            @NonNull String mimeTypePrefix,
            @NonNull List<String> exactMimeTypes) {
        return withMimeType(WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId()), mimeTypePrefix, exactMimeTypes)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    /**
     * Adds a MIME type condition: types containing [mimeTypePrefix], plus any of [exactMimeTypes].
     */
    @NonNull
    private static ConditionClauseBuilder<SelectQuery<MediaModel>> withMimeType(
            @NonNull ConditionClauseBuilder<SelectQuery<MediaModel>> builder,
            @NonNull String mimeTypePrefix,
            @NonNull List<String> exactMimeTypes) {
        builder.beginGroup().contains(MediaModelTable.MIME_TYPE, mimeTypePrefix);
        for (String mimeType : exactMimeTypes) {
            builder.or().equals(MediaModelTable.MIME_TYPE, mimeType);
        }
        return builder.endGroup();
    }

    /**
     * Adds a condition matching MIME types in any of [mimeTypeGroups] ("text" matches text/plain), or nothing when
     * the list is empty. The trailing slash keeps "text" from matching application/vnd.oasis.opendocument.text.
     */
    @NonNull
    private static <B extends ConditionClauseBuilder<?>> B withMimeTypeGroups(
            @NonNull B builder,
            @NonNull List<String> mimeTypeGroups) {
        if (mimeTypeGroups.isEmpty()) {
            return builder;
        }
        builder.beginGroup();
        for (int i = 0; i < mimeTypeGroups.size(); i++) {
            if (i > 0) {
                builder.or();
            }
            builder.contains(MediaModelTable.MIME_TYPE, mimeTypeGroups.get(i) + "/");
        }
        builder.endGroup();
        return builder;
    }

    @NonNull
    public static List<MediaModel> getSiteMediaExcluding(
            @NonNull SiteModel site,
            @NonNull String column,
            @NonNull Object value) {
        return getSiteMediaExcludingQuery(site, column, value).getAsModel();
    }

    @NonNull
    public static List<MediaModel> matchSiteMedia(
            @NonNull SiteModel siteModel,
            @NonNull String column,
            @NonNull Object value) {
        return matchSiteMediaQuery(siteModel, column, value).getAsModel();
    }

    @NonNull
    private static SelectQuery<MediaModel> matchSiteMediaQuery(
            @NonNull SiteModel siteModel,
            @NonNull String column,
            @NonNull Object value) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .equals(column, value)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }

    @NonNull
    public static List<MediaModel> matchPostMedia(
            int localPostId,
            @NonNull String column,
            @NonNull Object value) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_POST_ID, localPostId)
                .equals(column, value)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsModel();
    }

    @NonNull
    public static List<MediaModel> matchPostMedia(int localPostId) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_POST_ID, localPostId)
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING)
                .getAsModel();
    }

    public static int insertOrUpdateMedia(@Nullable MediaModel media) {
        if (media == null) return 0;

        List<MediaModel> existingMedia;
        if (media.getMediaId() == 0) {
            // If the remote media ID is 0, this is a local media file and we should only match by local ID
            // Otherwise, we'd match all local media files for that site
            existingMedia = WellSql.select(MediaModel.class)
                    .where()
                    .equals(MediaModelTable.ID, media.getId())
                    .endWhere().getAsModel();
        } else {
            // For remote media, we can uniquely identify the media by either its local ID
            // or its remote media ID + its (local) site ID
            existingMedia = WellSql.select(MediaModel.class)
                    .where().beginGroup()
                    .equals(MediaModelTable.ID, media.getId())
                    .or()
                    .beginGroup()
                    .equals(MediaModelTable.LOCAL_SITE_ID, media.getLocalSiteId())
                    .equals(MediaModelTable.MEDIA_ID, media.getMediaId())
                    .endGroup()
                    .endGroup().endWhere().getAsModel();
        }

        if (existingMedia.isEmpty()) {
            // insert, media item does not exist
            WellSql.insert(media).asSingleTransaction(true).execute();
            return 1;
        } else {
            if (existingMedia.size() > 1) {
                // We've ended up with a duplicate entry, probably due to a push/fetch race condition
                // One matches based on local ID (this is the one we're trying to update with a remote media ID)
                // The other matches based on local site ID + remote media ID, and we got it from a fetch
                // Just remove the entry without a remote media ID (the one matching the current media's local ID)
                return WellSql.delete(MediaModel.class).whereId(media.getId());
            }
            // update, media item already exists
            int oldId = existingMedia.get(0).getId();
            return WellSql.update(MediaModel.class).whereId(oldId)
                    .put(media, new UpdateAllExceptId<>(MediaModel.class)).execute();
        }
    }

    @NonNull
    public static MediaModel insertMediaForResult(@NonNull MediaModel media) {
        WellSql.insert(media).asSingleTransaction(true).execute();
        return media;
    }

    public static int deleteMedia(@Nullable MediaModel media) {
        if (media == null) return 0;
        if (media.getMediaId() == 0) {
            // If the remote media ID is 0, this is a local media file and we should only match by local ID
            // Otherwise, we'd match all local media files for that site
            return WellSql.delete(MediaModel.class)
                    .where().beginGroup()
                    .equals(MediaModelTable.ID, media.getId())
                    .endGroup().endWhere()
                    .execute();
        } else {
            // For remote media, we can uniquely identify the media by either its local ID
            // or its remote media ID + its (local) site ID
            return WellSql.delete(MediaModel.class)
                    .where().beginGroup()
                    .equals(MediaModelTable.ID, media.getId())
                    .or()
                    .beginGroup()
                    .equals(MediaModelTable.LOCAL_SITE_ID, media.getLocalSiteId())
                    .equals(MediaModelTable.MEDIA_ID, media.getMediaId())
                    .endGroup()
                    .endGroup().endWhere()
                    .execute();
        }
    }

    public static int deleteMatchingSiteMedia(
            @NonNull SiteModel siteModel,
            @NonNull String column,
            @NonNull Object value) {
        return WellSql.delete(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
                .equals(column, value)
                .endGroup().endWhere().execute();
    }

    @SuppressWarnings("unused")
    public static int deleteAllSiteMedia(@NonNull SiteModel site) {
        return WellSql.delete(MediaModel.class)
                .where().beginGroup()
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .endGroup().endWhere().execute();
    }

    public static void deleteAllUploadedSiteMediaWithMimeType(
            @NonNull SiteModel siteModel,
            @NonNull List<String> mimeTypeGroups) {
        withMimeTypeGroups(WellSql.delete(MediaModel.class)
               .where().beginGroup()
               .equals(MediaModelTable.LOCAL_SITE_ID, siteModel.getId())
               .equals(MediaModelTable.UPLOAD_STATE, MediaUploadState.UPLOADED.toString()), mimeTypeGroups)
               .endGroup().endWhere().execute();
    }

    public static void deleteAllMedia() {
        WellSql.delete(MediaModel.class).execute();
    }

    public static void deleteUploadedSiteMediaNotInList(
            @NonNull SiteModel site,
            @NonNull List<MediaModel> mediaList,
            @NonNull List<String> mimeTypeGroups) {
        if (mediaList.isEmpty()) {
            MediaSqlUtils.deleteAllUploadedSiteMediaWithMimeType(site, mimeTypeGroups);
            return;
        }

        List<Integer> idList = new ArrayList<>();
        for (MediaModel media : mediaList) {
            idList.add(media.getId());
        }

        withMimeTypeGroups(WellSql.delete(MediaModel.class)
                .where().beginGroup()
                .isNotIn(MediaModelTable.ID, idList)
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .equals(MediaModelTable.UPLOAD_STATE, MediaUploadState.UPLOADED.toString()), mimeTypeGroups)
                .endGroup().endWhere().execute();
    }

    @NonNull
    private static SelectQuery<MediaModel> getSiteMediaExcludingQuery(
            @NonNull SiteModel site,
            @NonNull String column,
            @NonNull Object value) {
        return WellSql.select(MediaModel.class)
                .where().beginGroup()
                .not().equals(column, value)
                .equals(MediaModelTable.LOCAL_SITE_ID, site.getId())
                .endGroup().endWhere()
                .orderBy(MediaModelTable.UPLOAD_DATE, SelectQuery.ORDER_DESCENDING);
    }
}
