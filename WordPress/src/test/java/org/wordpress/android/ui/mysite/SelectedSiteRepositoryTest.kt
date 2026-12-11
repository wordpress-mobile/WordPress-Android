package org.wordpress.android.ui.mysite

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.isNull
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.action.EditorThemeAction
import org.wordpress.android.fluxc.action.SiteAction
import org.wordpress.android.fluxc.annotations.action.Action
import org.wordpress.android.fluxc.model.MediaModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.prefs.SiteSettingsInterfaceWrapper
import org.wordpress.android.util.config.GutenbergKitFeature
import org.wordpress.android.AppInitializer
import org.wordpress.android.fluxc.action.EditorSettingsAction
import org.wordpress.android.ui.posts.GutenbergKitFeatureChecker
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures

@ExperimentalCoroutinesApi
class SelectedSiteRepositoryTest : BaseUnitTest() {
    @Mock
    lateinit var dispatcher: Dispatcher

    @Mock
    lateinit var siteSettingsInterfaceFactory: SiteSettingsInterfaceWrapper.Factory

    @Mock
    lateinit var siteSettingsInterfaceWrapper: SiteSettingsInterfaceWrapper

    @Mock
    lateinit var appPrefsWrapper: AppPrefsWrapper

    @Mock
    lateinit var gutenbergKitFeature: GutenbergKitFeature

    @Mock
    lateinit var experimentalFeatures: ExperimentalFeatures

    @Mock
    lateinit var gutenbergKitFeatureChecker: GutenbergKitFeatureChecker

    @Mock
    lateinit var context: Context

    private lateinit var siteModel: SiteModel
    private var siteIconProgressBarVisible: Boolean = false
    private var selectedSite: SiteModel? = null
    private lateinit var actions: MutableList<Action<*>>
    private lateinit var selectedSiteRepository: SelectedSiteRepository
    private var onSaveError: (() -> Unit)? = null
    private var onFetchError: (() -> Unit)? = null
    private var onSettingsSaved: (() -> Unit)? = null
    private val selectedSiteId = 1

    @Before
    fun setUp() {
        // Mock AppInitializer.context
        AppInitializer::class.java.getDeclaredField("context").apply {
            isAccessible = true
            set(null, context)
        }

        // Mock AppPrefsWrapper
        whenever(appPrefsWrapper.setSelectedSite(any())).then { }

        selectedSiteRepository = SelectedSiteRepository(
            dispatcher,
            siteSettingsInterfaceFactory,
            appPrefsWrapper,
            gutenbergKitFeatureChecker
        )
        selectedSiteRepository.showSiteIconProgressBar.observeForever { siteIconProgressBarVisible = it == true }
        selectedSiteRepository.selectedSiteChange.observeForever { selectedSite = it }
        siteModel = SiteModel()
        siteModel.id = selectedSiteId
        whenever(siteSettingsInterfaceWrapper.localSiteId).thenReturn(selectedSiteId)
        doAnswer {
            actions.add(it.getArgument(0))
        }.whenever(dispatcher).dispatch(any())
        actions = mutableListOf()
    }

    @Test
    fun `icon update updates site settings and shows progress bar when selected site is initialized`() {
        initializeSiteAndSiteSettings()
        val mediaId = 5

        selectedSiteRepository.updateSiteIconMediaId(mediaId, true)

        assertThat(siteIconProgressBarVisible).isTrue
        val inOrder = inOrder(siteSettingsInterfaceWrapper)
        inOrder.verify(siteSettingsInterfaceWrapper).setSiteIconMediaId(mediaId)
        inOrder.verify(siteSettingsInterfaceWrapper).saveSettings()
    }

    @Test
    fun `icon update updates site settings and does not show progress bar when parameter is false`() {
        initializeSiteAndSiteSettings()
        val mediaId = 5

        selectedSiteRepository.updateSiteIconMediaId(mediaId, false)

        assertThat(siteIconProgressBarVisible).isFalse
        val inOrder = inOrder(siteSettingsInterfaceWrapper)
        inOrder.verify(siteSettingsInterfaceWrapper).setSiteIconMediaId(mediaId)
        inOrder.verify(siteSettingsInterfaceWrapper).saveSettings()
    }

    @Test
    fun `icon update does not show progress bar when site not initialized`() {
        val mediaId = 5

        selectedSiteRepository.updateSiteIconMediaId(mediaId, true)

        assertThat(siteIconProgressBarVisible).isFalse
        verifyNoInteractions(siteSettingsInterfaceWrapper)
    }

    @Test
    fun `showSiteIconProgressBar(true) shows progress bar`() {
        selectedSiteRepository.showSiteIconProgressBar(true)

        assertThat(siteIconProgressBarVisible).isTrue
    }

    @Test
    fun `showSiteIconProgressBar(false) hides progress bar`() {
        selectedSiteRepository.showSiteIconProgressBar(false)

        assertThat(siteIconProgressBarVisible).isFalse
    }

    @Test
    fun `title update changes site name, settings title and dispatches change`() {
        initializeSiteAndSiteSettings()
        siteModel.name = "original title"
        val updatedTitle = "updated title"

        selectedSiteRepository.updateTitle(updatedTitle)

        assertThat(siteModel.name).isEqualTo(updatedTitle)
        assertThat(actions.last().payload).isEqualTo(siteModel)
        assertThat(actions.last().type).isEqualTo(SiteAction.UPDATE_SITE)

        val inOrder = inOrder(siteSettingsInterfaceWrapper)
        inOrder.verify(siteSettingsInterfaceWrapper).title = updatedTitle
        inOrder.verify(siteSettingsInterfaceWrapper).saveSettings()
    }

    @Test
    fun `updateSite updates site`() {
        assertThat(selectedSiteRepository.hasSelectedSite()).isFalse
        assertThat(selectedSiteRepository.getSelectedSite()).isNull()

        selectedSiteRepository.updateSite(siteModel)

        assertThat(selectedSiteRepository.hasSelectedSite()).isTrue
        assertThat(selectedSiteRepository.getSelectedSite()).isEqualTo(siteModel)
    }

    @Test
    fun `updateSite hides progress bar if icon has changed`() {
        siteModel.iconUrl = "originalIcon.jpg"
        initializeSiteAndSiteSettings()
        val updatedSite = SiteModel()
        updatedSite.iconUrl = "updatedIcon.jpg"
        selectedSiteRepository.showSiteIconProgressBar(true)

        selectedSiteRepository.updateSite(updatedSite)

        assertThat(siteIconProgressBarVisible).isFalse
    }

    @Test
    fun `updateSite does not hide progress bar if icon has not changed`() {
        val iconName = "originalIcon.jpg"
        siteModel.iconUrl = iconName
        initializeSiteAndSiteSettings()
        val updatedSite = SiteModel()
        updatedSite.iconUrl = iconName
        selectedSiteRepository.showSiteIconProgressBar(true)

        selectedSiteRepository.updateSite(updatedSite)

        assertThat(siteIconProgressBarVisible).isTrue
    }

    @Test
    fun `site settings onSaveError hides icon progress bar`() {
        initializeSiteAndSiteSettings()
        selectedSiteRepository.showSiteIconProgressBar(true)
        assertThat(siteIconProgressBarVisible).isTrue

        onSaveError!!.invoke()

        assertThat(siteIconProgressBarVisible).isFalse
    }

    @Test
    fun `site settings onFetchError hides icon progress bar`() {
        initializeSiteAndSiteSettings()
        selectedSiteRepository.showSiteIconProgressBar(true)
        assertThat(siteIconProgressBarVisible).isTrue

        onFetchError!!.invoke()

        assertThat(siteIconProgressBarVisible).isFalse
    }

    @Test
    fun `site settings onSettingsSaved emits fetch site event`() {
        initializeSiteAndSiteSettings()

        onSettingsSaved!!.invoke()

        assertThat(actions.last().type).isEqualTo(SiteAction.FETCH_SITE)
        assertThat(actions.last().payload).isEqualTo(siteModel)
    }

    @Test
    fun `clears previous site settings when selected site has different ID`() {
        val firstSiteId = 1
        val updatedSiteId = 2
        whenever(siteSettingsInterfaceWrapper.localSiteId).thenReturn(firstSiteId)
        initializeSiteAndSiteSettings()
        siteModel.id = updatedSiteId

        selectedSiteRepository.updateSiteSettingsIfNecessary()

        verify(siteSettingsInterfaceWrapper).clear()
    }

    @Test
    fun `emits null site ID when site not selected`() {
        var emptySiteIdEmitted = false

        selectedSiteRepository.siteSelected.observeForever { emptySiteIdEmitted = true }

        assertThat(emptySiteIdEmitted).isTrue
    }

    @Test
    fun `Should fetch EditorTheme when GutenbergKit and ExperimentalBlockEditor are disabled`() {
        whenever(gutenbergKitFeatureChecker.isGutenbergKitEnabled(any())).thenReturn(false)
        initializeSiteAndSiteSettings()

        selectedSiteRepository.updateSiteSettingsIfNecessary()

        assertThat(actions.last().type).isEqualTo(EditorThemeAction.FETCH_EDITOR_THEME)
    }

    @Test
    fun `Should fetch EditorSettings when GutenbergKit feature is enabled`() {
        whenever(gutenbergKitFeatureChecker.isGutenbergKitEnabled(any())).thenReturn(true)
        initializeSiteAndSiteSettings()

        selectedSiteRepository.updateSiteSettingsIfNecessary()

        assertThat(actions.last().type).isEqualTo(EditorSettingsAction.FETCH_EDITOR_SETTINGS)
    }

    @Test
    fun `finds the site icon media only among media with the site icon upload's id`() {
        val iconMedia = MediaModel(selectedSiteId, 0).apply { id = 5 }
        val otherMedia = MediaModel(selectedSiteId, 0).apply { id = 6 }

        assertThat(selectedSiteRepository.findSiteIconUploadMedia(listOf(iconMedia))).isNull()

        selectedSiteRepository.siteIconUploadMediaId = 5

        assertThat(selectedSiteRepository.findSiteIconUploadMedia(listOf(otherMedia, iconMedia))).isSameAs(iconMedia)
        assertThat(selectedSiteRepository.findSiteIconUploadMedia(listOf(otherMedia))).isNull()
    }

    private fun initializeSiteAndSiteSettings() {
        selectedSiteRepository.updateSite(siteModel)
        doAnswer {
            onSaveError = it.getArgument(1)
            onFetchError = it.getArgument(2)
            onSettingsSaved = it.getArgument(4)
            siteSettingsInterfaceWrapper
        }.whenever(siteSettingsInterfaceFactory).build(any(), any(), any(), isNull(), any(), isNull())

        selectedSiteRepository.updateSiteSettingsIfNecessary()
        verify(siteSettingsInterfaceWrapper).init(true)
        verify(siteSettingsInterfaceFactory).build(eq(siteModel), any(), any(), isNull(), any(), isNull())
    }
}
