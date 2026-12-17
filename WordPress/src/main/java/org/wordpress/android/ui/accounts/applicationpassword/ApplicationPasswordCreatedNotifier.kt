package org.wordpress.android.ui.accounts.applicationpassword

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records that the app created an application password for a site on its own, so the UI can explain
 * the "Application Password Created" email the site sends from WordPress 7.2 on
 * ([core #63927](https://core.trac.wordpress.org/ticket/63927)). Without the notice that email
 * arrives for something the user never did, and reads like a break-in.
 *
 * Only the headless mint reports here. The interactive flows — the auto-authentication dialog, the
 * browser authorization — already told the user a password was being created, and a reused or
 * discarded password reports nothing either: no new password reached the user's profile, so the site
 * sent no email.
 *
 * A pending id is held until something shows its notice, which is what keeps a notice earned while
 * the app was backgrounded, or while the user was on another screen, from being dropped — the id is
 * still there the next time that site's My Site screen collects. In memory only: a notice the process
 * didn't live long enough to show is gone, which beats explaining an email read days ago.
 */
@Singleton
class ApplicationPasswordCreatedNotifier @Inject constructor() {
    private val _pendingSiteIds = MutableStateFlow<Set<Int>>(emptySet())

    /** Local ids of the sites whose notice is still to be shown. */
    val pendingSiteIds: StateFlow<Set<Int>> = _pendingSiteIds.asStateFlow()

    fun notifyPasswordCreated(siteLocalId: Int) {
        _pendingSiteIds.update { it + siteLocalId }
    }

    /**
     * Takes [siteLocalId]'s pending notice, returning whether this call is the one that took it.
     * Atomic, so two collectors racing — My Site rebuilds its cards on every refresh — can't both
     * show the same notice.
     */
    fun consume(siteLocalId: Int): Boolean {
        while (true) {
            val pending = _pendingSiteIds.value
            if (siteLocalId !in pending) return false
            if (_pendingSiteIds.compareAndSet(pending, pending - siteLocalId)) return true
        }
    }

    /** Drops every pending notice (sign-out). */
    fun clear() {
        _pendingSiteIds.value = emptySet()
    }
}
