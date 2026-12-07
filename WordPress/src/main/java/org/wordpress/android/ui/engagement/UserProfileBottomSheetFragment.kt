package org.wordpress.android.ui.engagement

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.snackbar.Snackbar
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.ui.compose.theme.AppThemeM3WithoutBackground
import org.wordpress.android.ui.engagement.BottomSheetUiState.UserProfileUiState
import org.wordpress.android.ui.reader.views.compose.ReaderFollowToggleButton
import org.wordpress.android.ui.utils.UiHelpers
import org.wordpress.android.util.PhotonUtils
import org.wordpress.android.util.PhotonUtils.Quality.HIGH
import org.wordpress.android.util.UrlUtils
import org.wordpress.android.util.WPAvatarUtils
import org.wordpress.android.util.image.ImageManager
import org.wordpress.android.util.image.ImageType.AVATAR_WITH_BACKGROUND
import org.wordpress.android.util.image.ImageType.BLAVATAR
import org.wordpress.android.viewmodel.ResourceProvider
import org.wordpress.android.viewmodel.observeEvent
import org.wordpress.android.widgets.WPSnackbar
import javax.inject.Inject
import com.google.android.material.R as MaterialR

class UserProfileBottomSheetFragment : BottomSheetDialogFragment() {
    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    @Inject
    lateinit var imageManager: ImageManager

    @Inject
    lateinit var uiHelpers: UiHelpers

    @Inject
    lateinit var resourceProvider: ResourceProvider

    private lateinit var viewModel: UserProfileViewModel

    companion object {
        const val USER_PROFILE_VIEW_MODEL_KEY = "user_profile_view_model_key"

        fun newInstance(viewModelKey: String): UserProfileBottomSheetFragment {
            val fragment = UserProfileBottomSheetFragment()
            val bundle = Bundle()

            bundle.putString(USER_PROFILE_VIEW_MODEL_KEY, viewModelKey)

            fragment.arguments = bundle

            return fragment
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.user_profile_bottom_sheet, container)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val vmKey = requireArguments().getString(USER_PROFILE_VIEW_MODEL_KEY)!!

        ViewCompat.setAccessibilityPaneTitle(view, getString(R.string.user_profile_bottom_sheet_description))

        viewModel = ViewModelProvider(parentFragment as ViewModelStoreOwner, viewModelFactory)
            .get(vmKey, UserProfileViewModel::class.java)

        initObservers(view)
        initSubscribeButton(view)
        observeSnackbarEvents(view)
        consumeWindowInsets(view)

        dialog?.setOnShowListener { dialogInterface ->
            val sheetDialog = dialogInterface as? BottomSheetDialog

            val bottomSheet = sheetDialog?.findViewById<View>(
                MaterialR.id.design_bottom_sheet
            ) as? FrameLayout

            bottomSheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                val metrics = resources.displayMetrics
                behavior.peekHeight = metrics.heightPixels
            }
        }
    }

    /**
     * An empty composition takes up no room, which is how a liker with no blog to subscribe to ends up with no
     * button rather than a hidden one. The theme is the one without a background: this is an island inside the
     * sheet's own surface, and an opaque one would paint a square of a different colour around the button.
     */
    private fun initSubscribeButton(view: View) {
        view.findViewById<ComposeView>(R.id.user_site_subscribe_button).setContent {
            val state by viewModel.bottomSheetUiState.observeAsState()
            (state as? UserProfileUiState)?.subscription?.let { subscription ->
                AppThemeM3WithoutBackground {
                    ReaderFollowToggleButton(
                        isFollowing = subscription.isSubscribed,
                        enabled = subscription.isEnabled,
                        onClick = { viewModel.onSubscribeClick() }
                    )
                }
            }
        }
    }

    /**
     * A dialog has its own window, and nothing in it consumes the system bar insets the way the activity's
     * content view does. A snackbar keeps itself clear of the bars it is told about, so one shown here reserved
     * room for the status bar and the navigation bar in the middle of the card, standing three times its own
     * height. The card is drawn inside the sheet, which is already inset, so nothing in it has a use for them.
     */
    private fun consumeWindowInsets(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, _ -> WindowInsetsCompat.CONSUMED }
    }

    /**
     * A failed subscribe reports itself inside the sheet. [view] is the sheet's own CoordinatorLayout, which is
     * what the snackbar attaches to: the dialog's coordinator would put it under the sheet, which is elevated
     * above it and covers the bottom of the screen where a snackbar sits, so it would never be seen.
     */
    private fun observeSnackbarEvents(view: View) {
        viewModel.snackbarEvents.observeEvent(viewLifecycleOwner) { messageHolder ->
            if (!isAdded) return@observeEvent

            WPSnackbar.make(
                view,
                uiHelpers.getTextOfUiString(view.context, messageHolder.message),
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    @Suppress("LongMethod")
    private fun initObservers(view: View) {
        val userAvatar = view.findViewById<ImageView>(R.id.user_avatar)
        val blavatar = view.findViewById<ImageView>(R.id.user_site_blavatar)
        val userName = view.findViewById<TextView>(R.id.user_name)
        val userLogin = view.findViewById<TextView>(R.id.user_login)
        val userBio = view.findViewById<TextView>(R.id.user_bio)
        val siteTitle = view.findViewById<TextView>(R.id.site_title)
        val siteUrl = view.findViewById<TextView>(R.id.site_url)
        val siteSectionHeader = view.findViewById<TextView>(R.id.site_section_header)
        val siteData = view.findViewById<View>(R.id.site_data)

        viewModel.bottomSheetUiState.observe(viewLifecycleOwner, { state ->
            when (state) {
                null -> Unit
                is UserProfileUiState -> {
                    val avatarSz = resourceProvider.getDimensionPixelSize(R.dimen.user_profile_bottom_sheet_avatar_sz)
                    val blavatarSz = resourceProvider.getDimensionPixelSize(R.dimen.avatar_sz_medium)

                    imageManager.loadIntoCircle(
                        userAvatar,
                        AVATAR_WITH_BACKGROUND,
                        WPAvatarUtils.rewriteAvatarUrl(state.userAvatarUrl, avatarSz)
                    )
                    userName.text = state.userName
                    userLogin.text = if (state.userLogin.isNotBlank()) {
                        getString(R.string.at_username, state.userLogin)
                    } else {
                        ""
                    }
                    if (state.userBio.isNotBlank()) {
                        userBio.text = state.userBio
                        userBio.visibility = View.VISIBLE
                    } else {
                        userBio.visibility = View.GONE
                    }

                    imageManager.load(
                        blavatar,
                        BLAVATAR,
                        PhotonUtils.getPhotonImageUrl(state.blavatarUrl, blavatarSz, blavatarSz, HIGH)
                    )

                    if (state.hasSiteUrl) {
                        siteTitle.text = state.siteTitle
                        siteUrl.text = UrlUtils.getHost(state.siteUrl)
                        siteData.setOnClickListener {
                            state.onSiteClickListener?.invoke(
                                state.siteId,
                                state.siteUrl,
                                state.blogPreviewSource
                            )
                        }
                        siteSectionHeader.visibility = View.VISIBLE
                        blavatar.visibility = View.VISIBLE
                        siteData.visibility = View.VISIBLE
                    } else {
                        siteSectionHeader.visibility = View.GONE
                        blavatar.visibility = View.GONE
                        siteData.visibility = View.GONE
                    }
                }
            }
        })
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        (requireActivity().applicationContext as WordPress).component().inject(this)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        viewModel.onBottomSheetCancelled()
    }
}
