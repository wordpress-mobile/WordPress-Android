package org.wordpress.android.ui.jetpack.scan.history

import android.os.Bundle
import android.view.View
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.databinding.ScanHistoryListFragmentBinding
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.ViewPagerFragment
import org.wordpress.android.ui.jetpack.scan.ScanListItemState
import org.wordpress.android.ui.jetpack.scan.adapters.ScanAdapter
import org.wordpress.android.ui.jetpack.scan.history.ScanHistoryListViewModel.ScanHistoryUiState.ContentUiState
import org.wordpress.android.ui.jetpack.scan.history.ScanHistoryListViewModel.ScanHistoryUiState.EmptyUiState.EmptyHistory
import org.wordpress.android.ui.jetpack.scan.history.ScanHistoryViewModel.ScanHistoryTabType
import org.wordpress.android.ui.utils.UiHelpers
import org.wordpress.android.util.extensions.getParcelableCompat
import org.wordpress.android.util.extensions.getSerializableCompat
import org.wordpress.android.util.extensions.getSerializableExtraCompat
import org.wordpress.android.util.image.ImageManager
import org.wordpress.android.viewmodel.observeEvent
import javax.inject.Inject

@AndroidEntryPoint
class ScanHistoryListFragment : ViewPagerFragment(R.layout.scan_history_list_fragment) {
    @Inject
    lateinit var imageManager: ImageManager

    @Inject
    lateinit var uiHelpers: UiHelpers

    private val viewModel: ScanHistoryListViewModel by viewModels()
    private val parentViewModel: ScanHistoryViewModel by activityViewModels()

    private var binding: ScanHistoryListFragmentBinding? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding = ScanHistoryListFragmentBinding.bind(view).apply {
            initRecyclerView()
            initViewModel(getSite(savedInstanceState), getTabType())
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    private fun ScanHistoryListFragmentBinding.initRecyclerView() {
        recyclerView.adapter = ScanAdapter(imageManager, uiHelpers)
        recyclerView.itemAnimator = null
    }

    private fun ScanHistoryListFragmentBinding.initViewModel(site: SiteModel, tabType: ScanHistoryTabType) {
        viewModel.start(tabType, site, parentViewModel)
        setupObservers()
    }

    private fun ScanHistoryListFragmentBinding.setupObservers() {
        viewModel.uiState.observe(viewLifecycleOwner, {
            uiHelpers.updateVisibility(actionableEmptyView, it.emptyVisibility)
            uiHelpers.updateVisibility(recyclerView, it.contentVisibility)
            uiHelpers.updateVisibility(actionableEmptyView.button, false)
            when (it) {
                null -> Unit
                EmptyHistory -> { // no-op
                }
                is ContentUiState -> refreshContentScreen(it.items)
            }
        })
        viewModel.navigation.observeEvent(viewLifecycleOwner, {
            ActivityLauncher.viewThreatDetails(this@ScanHistoryListFragment, it.siteModel, it.threatId)
        })
    }

    private fun ScanHistoryListFragmentBinding.refreshContentScreen(items: List<ScanListItemState>) {
        ((recyclerView.adapter) as ScanAdapter).update(items)
    }

    private fun getSite(savedInstanceState: Bundle?): SiteModel {
        val site = requireNotNull(
            if (savedInstanceState == null) {
                requireActivity().intent.getSerializableExtraCompat<SiteModel>(WordPress.SITE)
            } else {
                savedInstanceState.getSerializableCompat<SiteModel>(WordPress.SITE)
            }
        )
        return site
    }

    private fun getTabType() = requireNotNull(arguments?.getParcelableCompat<ScanHistoryTabType>(ARG_TAB_TYPE))

    override fun getScrollableViewForUniqueIdProvision(): View? = binding?.recyclerView

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putSerializable(WordPress.SITE, viewModel.site)
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val ARG_TAB_TYPE = "arg_tab_type"

        fun newInstance(tabType: ScanHistoryTabType): ScanHistoryListFragment {
            val newBundle = Bundle().apply {
                putParcelable(ARG_TAB_TYPE, tabType)
            }
            return ScanHistoryListFragment().apply { arguments = newBundle }
        }
    }
}
