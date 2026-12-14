package org.wordpress.android.ui.plugins

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.main.BaseAppCompatActivity
import org.wordpress.android.util.extensions.setContent

@AndroidEntryPoint
class PluginBrowserActivity : BaseAppCompatActivity() {
    private val viewModel: PluginBrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            AppThemeM3 {
                PluginBrowserScreen(
                    state = state,
                    snackbarMessages = viewModel.snackbarMessages,
                    onNavigateBack = { onBackPressedDispatcher.onBackPressed() },
                    onListOpened = viewModel::onListOpened,
                    onListClosed = viewModel::onListClosed,
                    onSearchOpen = viewModel::onSearchOpen,
                    onSearchQueryChanged = viewModel::onSearchQueryChanged,
                    onRefresh = viewModel::onRefresh,
                    onLoadMore = viewModel::onLoadMore,
                    onPluginClick = { slug -> ActivityLauncher.viewPluginDetail(this, viewModel.site, slug) }
                )
            }
        }
    }
}
