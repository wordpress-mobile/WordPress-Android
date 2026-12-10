package org.wordpress.android.ui.plugins

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.domains.DomainRegistrationActivity
import org.wordpress.android.ui.domains.DomainRegistrationActivity.DomainRegistrationPurpose
import org.wordpress.android.ui.main.BaseAppCompatActivity
import org.wordpress.android.ui.plugins.PluginDetailViewModel.Event
import org.wordpress.android.util.ToastUtils
import org.wordpress.android.util.extensions.setContent
import org.wordpress.android.util.requestEmailValidation

@AndroidEntryPoint
class PluginDetailActivity : BaseAppCompatActivity() {
    private val viewModel: PluginDetailViewModel by viewModels()

    private val domainRegistrationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && !isFinishing) {
            result.data?.getStringExtra(DomainRegistrationActivity.RESULT_REGISTERED_DOMAIN_EMAIL)?.let { email ->
                requestEmailValidation(this, email)
            }
            viewModel.onDomainRegistered()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // As in Reader's post detail, the banner runs to the top edge with the status bar hidden until swiped in
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        observeEvents()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val dialog by viewModel.dialog.collectAsStateWithLifecycle()
            AppThemeM3 {
                state?.let {
                    PluginDetailScreen(
                        state = it,
                        dialog = dialog,
                        snackbarMessages = viewModel.snackbarMessages,
                        actions = PluginDetailActions(
                            onNavigateBack = ::leave,
                            onInstall = viewModel::onInstallClick,
                            onUpdate = viewModel::onUpdateClick,
                            onRemove = viewModel::onRemoveClick,
                            onRemoveConfirmed = viewModel::onRemoveConfirmed,
                            onActiveChanged = viewModel::onActiveChanged,
                            onAutoUpdateChanged = viewModel::onAutoUpdateChanged,
                            onOpenUrl = viewModel::onOpenUrl,
                            onDomainRegistrationConfirmed = viewModel::onDomainRegistrationConfirmed,
                            onAutomatedTransferConfirmed = viewModel::onAutomatedTransferConfirmed,
                            onDialogDismissed = viewModel::onDialogDismissed
                        )
                    )
                }
            }
        }
    }

    private fun leave() {
        viewModel.onLeaving()
        finish()
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect { event ->
                    when (event) {
                        is Event.OpenUrl -> ActivityLauncher.openUrlExternal(this@PluginDetailActivity, event.url)
                        is Event.RegisterDomain -> domainRegistrationLauncher.launch(
                            ActivityLauncher.createDomainRegistrationActivityIntent(
                                this@PluginDetailActivity,
                                event.site,
                                DomainRegistrationPurpose.AUTOMATED_TRANSFER
                            )
                        )
                        is Event.Finish -> {
                            event.messageResId?.let { ToastUtils.showToast(this@PluginDetailActivity, it) }
                            finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val KEY_PLUGIN_SLUG = "KEY_PLUGIN_SLUG"
    }
}
