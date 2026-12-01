package org.wordpress.android.fluxc.action;

import org.wordpress.android.fluxc.annotations.Action;
import org.wordpress.android.fluxc.annotations.ActionEnum;
import org.wordpress.android.fluxc.annotations.action.IAction;
import org.wordpress.android.fluxc.model.notification.NotificationModel;
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationHashesResponsePayload;
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationPayload;
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationResponsePayload;
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationsPayload;
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationsResponsePayload;
import org.wordpress.android.fluxc.store.NotificationStore.MarkNotificationSeenResponsePayload;
import org.wordpress.android.fluxc.store.NotificationStore.MarkNotificationsSeenPayload;

@ActionEnum
public enum NotificationAction implements IAction {
    // Remote actions
    @Action(payloadType = FetchNotificationsPayload.class)
    FETCH_NOTIFICATIONS, // Fetch notifications
    @Action(payloadType = FetchNotificationPayload.class)
    FETCH_NOTIFICATION, // Fetch a single notification
    @Action(payloadType = MarkNotificationsSeenPayload.class)
    MARK_NOTIFICATIONS_SEEN, // Submit the time notifications were last seen

    // Remote responses
    @Action(payloadType = FetchNotificationHashesResponsePayload.class)
    FETCHED_NOTIFICATION_HASHES, // Response to an internal request to fetch notification hashes for synchronization
    @Action(payloadType = FetchNotificationsResponsePayload.class)
    FETCHED_NOTIFICATIONS, // Response to fetching notifications
    @Action(payloadType = FetchNotificationResponsePayload.class)
    FETCHED_NOTIFICATION, // Response to fetching a single notification
    @Action(payloadType = MarkNotificationSeenResponsePayload.class)
    MARKED_NOTIFICATIONS_SEEN, // Response to submitting the time notifications were last seen

    // Local actions
    @Action(payloadType = NotificationModel.class)
    UPDATE_NOTIFICATION // Save updates to db
}
