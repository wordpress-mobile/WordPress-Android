package org.wordpress.android.ui.plugins

import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.plugin.ImmutablePluginModel

/** One plugin row in the browser: an installed plugin shows its [status], any other plugin its [rating]. */
data class PluginRowUiModel(
    val slug: String,
    val name: String,
    val author: String,
    val iconUrl: String,
    val status: PluginRowStatus?,
    val rating: Int
)

/** Installed-plugin states in the order they take priority. */
enum class PluginRowStatus { AUTO_MANAGED, NEEDS_UPDATE, ACTIVE, INACTIVE }

fun ImmutablePluginModel.toPluginRowUiModel(site: SiteModel) = PluginRowUiModel(
    slug = slug.orEmpty(),
    name = displayName.orEmpty(),
    author = authorName.orEmpty(),
    iconUrl = icon.orEmpty(),
    status = when {
        !isInstalled -> null
        PluginUtils.isAutoManaged(site, this) -> PluginRowStatus.AUTO_MANAGED
        PluginUtils.isUpdateAvailable(this) -> PluginRowStatus.NEEDS_UPDATE
        isActive -> PluginRowStatus.ACTIVE
        else -> PluginRowStatus.INACTIVE
    },
    rating = averageStarRating
)
