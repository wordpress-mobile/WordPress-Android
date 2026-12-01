package org.wordpress.android.ui.engagement

sealed class BottomSheetUiState {
    data class UserProfileUiState(
        val userAvatarUrl: String,
        val blavatarUrl: String,
        val userName: String,
        val userLogin: String,
        val userBio: String,
        val siteTitle: String,
        val siteUrl: String,
        val siteId: Long,
        val onSiteClickListener: ((siteId: Long, siteUrl: String, source: String) -> Unit)? = null,
        val blogPreviewSource: String,
        /**
         * The Subscribe button in the site section, or null when there is no site to subscribe to -- which is
         * also when that whole section is hidden, so the button is never left standing on its own.
         */
        val subscription: SubscriptionUiState? = null
    ) : BottomSheetUiState() {
        val hasSiteUrl: Boolean = siteUrl.isNotBlank()
    }
}

/**
 * Subscribe or Subscribed, disabled while a toggle is in flight so the state the button shows is only ever one
 * tap ahead of the server.
 */
data class SubscriptionUiState(
    val isSubscribed: Boolean,
    val isEnabled: Boolean = true
)
