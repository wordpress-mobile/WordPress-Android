package org.wordpress.android.ui.plugins

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import org.wordpress.android.R
import org.wordpress.android.ui.reader.accent.ReaderImageAccentSampler
import org.wordpress.android.ui.reader.views.compose.article.ReaderOverlayButton
import org.wordpress.android.ui.rs.RsSnackbarMessage
import org.wordpress.android.ui.rs.contentlist.ContentListConfirmationDialog
import org.wordpress.android.ui.rs.contentlist.ShowRsSnackbars
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.FormatUtils
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val BANNER_HEIGHT = 200.dp

// Without a banner a shorter block of colour still sits behind the bar, as in Reader's post detail
private val NO_BANNER_HEIGHT = 96.dp
private val HEADER_ICON_SIZE = 40.dp
private val SCREEN_PADDING = 16.dp
private val CARD_RADIUS = 12.dp
private const val SCRIM_ALPHA = 0.5f

// The rounded top of the sheet the text sits on, overlapping the banner as in Reader's post detail
private val SHEET_RADIUS = 26.dp

// The legacy toolbar's height (?attr/actionBarSize) rather than M3's 64dp, which sat the icons lower over the banner
private val TOOLBAR_HEIGHT = 56.dp
private val BAR_BUTTON_SIZE = 48.dp

// With the bar's own 4dp inset this puts the 40dp circles 14dp from the screen edges, as in Reader's post detail
private val BAR_BUTTON_EDGE_PADDING = 6.dp

// Block ends that fromHtml doesn't space out; lists already get a blank line before them
private val BLOCK_END_TAG = Regex("</(p|h[1-6]|ul|ol|blockquote|pre)>(?!\\s*<(ul|ol)\\b)", RegexOption.IGNORE_CASE)
private const val CHEVRON_EXPANDED_ROTATION = 180f

data class PluginDetailActions(
    val onNavigateBack: () -> Unit,
    val onInstall: () -> Unit,
    val onUpdate: () -> Unit,
    val onRemove: () -> Unit,
    val onRemoveConfirmed: () -> Unit,
    val onActiveChanged: (Boolean) -> Unit,
    val onAutoUpdateChanged: (Boolean) -> Unit,
    val onOpenUrl: (String?) -> Unit,
    val onDomainRegistrationConfirmed: () -> Unit,
    val onAutomatedTransferConfirmed: () -> Unit,
    val onDialogDismissed: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginDetailScreen(
    state: PluginDetailUiState,
    dialog: PluginDetailDialog?,
    snackbarMessages: Flow<RsSnackbarMessage>,
    actions: PluginDetailActions
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ShowRsSnackbars(snackbarMessages, snackbarHostState)
    BackHandler(onBack = actions.onNavigateBack)

    val listState = rememberLazyListState()
    // Over the banner the bar is transparent; once the banner scrolls away it takes the surface colour
    val isOverBanner by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val barColor by animateColorAsState(
        if (isOverBanner) Color.Transparent else MaterialTheme.colorScheme.surface,
        label = "barColor"
    )
    val barContentColor = if (isOverBanner) Color.White else MaterialTheme.colorScheme.onSurface
    var showInfo by rememberSaveable { mutableStateOf(false) }

    // A Box rather than a Scaffold: the content draws under the bar so the banner can reach the top of the screen
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = WindowInsets.navigationBars.asPaddingValues()
        ) {
            item(key = "banner") { Banner(state.bannerUrl, state.slug) }
            item(key = "header") {
                // A plain surface rather than a card: the header continues the banner's rounded sheet
                Surface(modifier = Modifier.fillMaxWidth().padding(bottom = SCREEN_PADDING)) {
                    Column {
                        Header(state)
                        VersionRow(state, actions, onShowInfo = { showInfo = true })
                    }
                }
            }
            state.siteSettings?.takeIf { it.canDisableOrRemove || it.showAutoUpdateSwitch }?.let { settings ->
                item(key = "site") { SiteSettingsCard(settings, actions) }
            }
            item(key = "links") { Links(state, actions) }
            state.details?.let { details ->
                item(key = "sections") { Sections(details) }
                item(key = "ratings") { RatingsCard(details.ratings, actions) }
            }
        }
        TopAppBar(
            title = {},
            navigationIcon = {
                BarButton(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    stringResource(R.string.back),
                    isOverBanner,
                    actions.onNavigateBack,
                    Modifier.padding(start = BAR_BUTTON_EDGE_PADDING)
                )
            },
            actions = {
                if (state.siteSettings?.canDisableOrRemove == true) {
                    BarButton(
                        Icons.Default.Delete,
                        stringResource(R.string.plugin_remove_dialog_title),
                        isOverBanner,
                        actions.onRemove,
                        Modifier.padding(end = BAR_BUTTON_EDGE_PADDING)
                    )
                }
            },
            expandedHeight = TOOLBAR_HEIGHT,
            // Horizontal only: the activity hides the status bar, and one swiped in overlays the screen. Following
            // the status bar inset would start the bar below it while the screen opens, then jump up once it hides.
            // The sides keep the buttons clear of a landscape cutout or side navigation bar.
            windowInsets = WindowInsets.displayCutout
                .union(WindowInsets.navigationBars)
                .only(WindowInsetsSides.Horizontal),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = barColor,
                navigationIconContentColor = barContentColor,
                actionIconContentColor = barContentColor
            )
        )
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        )
    }

    if (showInfo) {
        state.details?.info?.let { PluginInfoDialog(it, onDismiss = { showInfo = false }) }
    }
    PluginDetailDialogs(dialog, actions)
}

/**
 * Over the banner the icon sits on a translucent circle, as in Reader's post detail, so it stays visible whatever
 * the image; once the banner scrolls away it's a plain icon on the bar's surface.
 */
@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    isOverBanner: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Both kinds share an IconButton's 48dp footprint, so the icon doesn't move when the banner scrolls away
    Box(modifier = modifier.size(BAR_BUTTON_SIZE), contentAlignment = Alignment.Center) {
        if (isOverBanner) {
            ReaderOverlayButton(icon, label, onClick)
        } else {
            IconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
        }
    }
}

@Composable
private fun Banner(url: String, slug: String) {
    val hasImage = url.isNotBlank()
    // Each plugin keeps the same colour, which also shows while its banner loads
    val color = Color(ReaderImageAccentSampler.fallbackAccent(slug))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (hasImage) BANNER_HEIGHT else NO_BANNER_HEIGHT)
            .background(color)
    ) {
        if (hasImage) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Keeps the bar's icons readable over a light banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(BANNER_HEIGHT / 2)
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = SCRIM_ALPHA), Color.Transparent))
                    )
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(SHEET_RADIUS)
                .background(
                    MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(topStart = SHEET_RADIUS, topEnd = SHEET_RADIUS)
                )
        )
    }
}

@Composable
private fun Header(state: PluginDetailUiState) {
    Row(
        modifier = Modifier.padding(start = SCREEN_PADDING, top = SCREEN_PADDING, end = SCREEN_PADDING),
        horizontalArrangement = Arrangement.spacedBy(SCREEN_PADDING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PluginIcon(url = state.iconUrl, size = HEADER_ICON_SIZE)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = state.name, style = MaterialTheme.typography.titleMedium)
            HtmlText(
                html = state.bylineHtml,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun VersionRow(state: PluginDetailUiState, actions: PluginDetailActions, onShowInfo: () -> Unit) {
    val version = state.version
    val hasInfo = state.details != null
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier
                .weight(1f)
                .then(if (hasInfo) Modifier.clickable(onClick = onShowInfo) else Modifier)
                .padding(SCREEN_PADDING)
        ) {
            version.primary?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    if (hasInfo) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            version.secondary?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Box(modifier = Modifier.padding(horizontal = SCREEN_PADDING)) {
            when (state.primaryAction) {
                PluginPrimaryAction.INSTALL -> Button(onClick = actions.onInstall) {
                    Text(stringResource(R.string.plugin_install))
                }
                PluginPrimaryAction.UPDATE -> Button(onClick = actions.onUpdate) {
                    Text(stringResource(R.string.update_verb))
                }
                PluginPrimaryAction.INSTALLED -> FilledTonalButton(onClick = {}, enabled = false) {
                    Text(stringResource(R.string.plugin_installed))
                }
                PluginPrimaryAction.IN_PROGRESS -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                PluginPrimaryAction.NONE -> Unit
            }
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = SCREEN_PADDING),
        shape = PluginCardShape,
        colors = pluginCardColors(),
        elevation = pluginCardElevation()
    ) {
        Column { content() }
    }
}

@Composable
private fun SiteSettingsCard(settings: PluginSiteSettingsUiState, actions: PluginDetailActions) {
    DetailCard {
        if (settings.canDisableOrRemove) {
            SwitchRow(R.string.plugin_detail_label_state_active, settings.isActive, actions.onActiveChanged)
        }
        if (settings.showAutoUpdateSwitch) {
            if (settings.canDisableOrRemove) HorizontalDivider()
            SwitchRow(
                R.string.plugin_detail_label_state_autoupdates,
                settings.isAutoUpdateEnabled,
                actions.onAutoUpdateChanged
            )
        }
    }
}

@Composable
private fun SwitchRow(@StringRes labelResId: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = SCREEN_PADDING, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(labelResId), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        // The row handles the toggle, so the whole row is one touch target and one accessibility node that
        // announces the on/off state
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun LinkRow(@StringRes labelResId: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(SCREEN_PADDING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(labelResId), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = stringResource(R.string.plugin_external_link_icon_content_description),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun Links(state: PluginDetailUiState, actions: PluginDetailActions) {
    DetailCard {
        state.siteSettings?.settingsUrl?.let { url ->
            LinkRow(R.string.plugin_settings) { actions.onOpenUrl(url) }
            HorizontalDivider()
        }
        LinkRow(R.string.wordpress_dot_org_plugin_page) { actions.onOpenUrl(state.wpOrgUrl) }
        if (!state.homepageUrl.isNullOrBlank()) {
            HorizontalDivider()
            LinkRow(R.string.plugin_home_page) { actions.onOpenUrl(state.homepageUrl) }
        }
    }
}

@Composable
private fun Sections(details: PluginWpOrgDetailsUiState) {
    DetailCard {
        details.sections.forEachIndexed { index, section ->
            if (index > 0) HorizontalDivider()
            ExpandableSection(section)
        }
    }
}

@Composable
private fun ExpandableSection(section: PluginSection) {
    var isExpanded by rememberSaveable(section.titleResId) { mutableStateOf(section.initiallyExpanded) }
    val rotation by animateFloatAsState(if (isExpanded) CHEVRON_EXPANDED_ROTATION else 0f, label = "chevron")
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isExpanded = !isExpanded }
                .padding(SCREEN_PADDING),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(section.titleResId),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = stringResource(R.string.plugin_chevron_icon_content_description),
                modifier = Modifier.rotate(rotation)
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            Box(modifier = Modifier.padding(start = SCREEN_PADDING, end = SCREEN_PADDING, bottom = SCREEN_PADDING)) {
                if (section.html.isNullOrBlank()) {
                    Text(
                        stringResource(R.string.plugin_empty_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    HtmlText(html = section.html, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun RatingsCard(ratings: PluginRatingsUiState, actions: PluginDetailActions) {
    DetailCard {
        Column(modifier = Modifier.padding(SCREEN_PADDING), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.plugin_num_ratings, FormatUtils.formatInt(ratings.numberOfRatings)),
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (ratings.downloadCount > 0) {
                        Text(
                            stringResource(R.string.plugin_num_downloads, FormatUtils.formatInt(ratings.downloadCount)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                PluginStarRating(ratings.averageRating, starSize = 20.dp)
            }
            ratings.ratingsPerStar.forEach { (labelResId, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(labelResId),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(56.dp)
                    )
                    LinearProgressIndicator(
                        progress = {
                            if (ratings.numberOfRatings > 0) count.toFloat() / ratings.numberOfRatings else 0f
                        },
                        modifier = Modifier.weight(1f),
                        drawStopIndicator = {}
                    )
                }
            }
        }
        HorizontalDivider()
        LinkRow(R.string.plugin_read_reviews) { actions.onOpenUrl(ratings.reviewsUrl) }
    }
}

@Composable
private fun HtmlText(
    html: String,
    style: TextStyle,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text = remember(html, linkColor) {
        // fromHtml separates blocks with a single line break, which runs paragraphs and headings together, so add
        // a blank line after each block like the legacy screen's FROM_HTML_MODE_LEGACY did
        val spaced = html.trim().replace(BLOCK_END_TAG, "$0<br>")
        val linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor))
        val annotated = AnnotatedString.fromHtml(spaced, linkStyles = linkStyles)
        annotated.subSequence(0, annotated.text.trimEnd().length)
    }
    Text(text = text, style = style, color = color)
}

@Composable
private fun PluginInfoDialog(info: PluginInfoUiState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val rows = listOf(
        R.string.plugin_info_version to info.version,
        R.string.plugin_info_lastupdated to remember(info.lastUpdated) { timespan(context, info.lastUpdated) },
        R.string.plugin_info_requires_version to info.requiredWordPressVersion,
        R.string.plugin_info_your_version to info.siteWordPressVersion
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { (labelResId, value) ->
                    Column {
                        Text(
                            stringResource(labelResId),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(value, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    )
}

// wordpress.org reports e.g. "2017-12-13 2:55pm GMT", where the am/pm marker decides the hour
private fun timespan(context: Context, lastUpdated: String): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd h:mma", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return try {
        formatter.parse(lastUpdated.removeSuffix(" GMT"))?.let { DateTimeUtils.javaDateToTimeSpan(it, context) } ?: "?"
    } catch (e: ParseException) {
        "?"
    }
}

@Composable
private fun PluginDetailDialogs(dialog: PluginDetailDialog?, actions: PluginDetailActions) {
    when (dialog) {
        null -> Unit
        is PluginDetailDialog.ConfirmRemove -> ContentListConfirmationDialog(
            titleResId = R.string.plugin_remove_dialog_title,
            message = dialog.message,
            confirmTextResId = R.string.remove,
            isDestructive = true,
            onConfirm = actions.onRemoveConfirmed,
            onDismiss = actions.onDialogDismissed
        )
        is PluginDetailDialog.Progress -> BlockingProgressDialog(dialog.message)
        PluginDetailDialog.DomainCreditCheck -> BlockingProgressDialog(
            message = stringResource(R.string.plugin_check_domain_credits_progress_dialog_message),
            onDismiss = actions.onDialogDismissed
        )
        PluginDetailDialog.DomainRegistrationPrompt -> ContentListConfirmationDialog(
            titleResId = R.string.plugin_install_custom_domain_required_dialog_title,
            message = stringResource(R.string.plugin_install_custom_domain_required_dialog_message),
            confirmTextResId = R.string.plugin_install_custom_domain_required_dialog_register_btn,
            onConfirm = actions.onDomainRegistrationConfirmed,
            onDismiss = actions.onDialogDismissed
        )
        PluginDetailDialog.ConfirmAutomatedTransfer -> ContentListConfirmationDialog(
            titleResId = R.string.plugin_install_first_plugin_confirmation_dialog_title,
            message = stringResource(R.string.plugin_install_first_plugin_confirmation_dialog_message),
            confirmTextResId = R.string.plugin_install_first_plugin_confirmation_dialog_install_btn,
            onConfirm = actions.onAutomatedTransferConfirmed,
            onDismiss = actions.onDialogDismissed
        )
        is PluginDetailDialog.AutomatedTransferProgress -> BlockingProgressDialog(
            message = stringResource(dialog.messageResId),
            progress = dialog.percent / 100f
        )
        is PluginDetailDialog.Error -> AlertDialog(
            onDismissRequest = actions.onDialogDismissed,
            text = { Text(dialog.message) },
            confirmButton = {
                TextButton(onClick = actions.onDialogDismissed) { Text(stringResource(R.string.dialog_button_ok)) }
            }
        )
    }
}

/**
 * A progress dialog the user can't dismiss unless [onDismiss] is given. [progress] makes it determinate.
 */
@Composable
private fun BlockingProgressDialog(message: String, progress: Float? = null, onDismiss: (() -> Unit)? = null) {
    Dialog(
        onDismissRequest = { onDismiss?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = onDismiss != null,
            dismissOnClickOutside = onDismiss != null
        )
    ) {
        Card(shape = RoundedCornerShape(CARD_RADIUS)) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (progress == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(message, style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
