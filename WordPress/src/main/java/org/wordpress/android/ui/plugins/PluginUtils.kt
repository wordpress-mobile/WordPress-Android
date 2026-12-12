package org.wordpress.android.ui.plugins

import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.plugin.ImmutablePluginModel
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.helpers.Version

object PluginUtils {
    private const val JETPACK_PLUGIN_NAME = "jetpack/jetpack"
    private val AUTO_MANAGED_PLUGINS = listOf(JETPACK_PLUGIN_NAME, "akismet/akismet", "vaultpress/vaultpress")

    @JvmStatic
    fun isPluginFeatureAvailable(site: SiteModel): Boolean = when {
        site.isUsingWpComRestApi && site.isJetpackConnected ->
            SiteUtils.checkMinimalJetpackVersion(site, "5.6") && site.hasCapabilityManageOptions
        site.isSelfHostedAdmin -> SiteUtils.checkMinimalWordPressVersion(site, "5.5")
        // If the site has a Business plan we can do an Automated Transfer, which requires admin capabilities and
        // isn't available to private sites
        else -> site.isWPCom &&
            SiteUtils.hasNonJetpackBusinessPlan(site) &&
            site.hasCapabilityManageOptions &&
            !site.isPrivate
    }

    fun isUpdateAvailable(plugin: ImmutablePluginModel): Boolean {
        val installedVersion = plugin.installedVersion
        val availableVersion = plugin.wpOrgPluginVersion
        if (installedVersion.isNullOrEmpty() || availableVersion.isNullOrEmpty()) {
            return false
        }
        return try {
            Version(installedVersion) < Version(availableVersion)
        } catch (e: IllegalArgumentException) {
            AppLog.e(
                AppLog.T.PLUGINS,
                "An IllegalArgumentException occurred while trying to compare site plugin version: " +
                    "$installedVersion with wporg plugin version: $availableVersion",
                e
            )
            // If the versions are not in the expected format, assume an update is available when they differ
            !installedVersion.equals(availableVersion, ignoreCase = true)
        }
    }

    fun isJetpack(plugin: ImmutablePluginModel): Boolean = plugin.name == JETPACK_PLUGIN_NAME

    fun isAutoManaged(site: SiteModel, plugin: ImmutablePluginModel): Boolean =
        site.isAutomatedTransfer && plugin.isInstalled && plugin.name in AUTO_MANAGED_PLUGINS
}

/** Re-reads [site] from the store, looking it up the way the site was loaded. */
internal fun SiteStore.reload(site: SiteModel): SiteModel? =
    if (site.isUsingWpComRestApi) getSiteBySiteId(site.siteId) else getSiteByLocalId(site.id)
