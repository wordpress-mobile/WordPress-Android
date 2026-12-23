package org.wordpress.android.support

import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures.Feature
import org.wordpress.android.util.config.NewMobileSupportFlowFeatureConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether the new support flow is shown, shared by every route into the Help & Support
 * screen so they can't drift apart.
 *
 * That holds because every route into that screen goes through ActivityLauncher.viewHelp or
 * viewHelpInNewStack -- launching [org.wordpress.android.ui.accounts.HelpActivity] or
 * [org.wordpress.android.support.main.ui.SupportActivity] directly would bypass this decision.
 *
 * It does not govern the paths that file a Zendesk ticket without opening that screen: closing an
 * account, a failed site deletion, and the editor's Contact Support. Each passes an origin, and
 * some a site and extra tags, which the new flow's entry points cannot accept -- both take only a
 * Context -- so routing them through here would drop the context their ticket is built from. They
 * stay on the legacy flow until the new one can carry it; see CMM-3074.
 */
@Singleton
class SupportRouting @Inject constructor(
    private val experimentalFeatures: ExperimentalFeatures,
    private val newMobileSupportFlowFeatureConfig: NewMobileSupportFlowFeatureConfig
) {
    /**
     * The new flow is shown to users in the remote rollout, and to anyone who flipped the
     * experimental toggle so internal users can opt in regardless of their bucket.
     */
    fun isNewSupportFlowEnabled(): Boolean =
        experimentalFeatures.isEnabled(Feature.MODERN_SUPPORT) ||
                newMobileSupportFlowFeatureConfig.isEnabled()
}
