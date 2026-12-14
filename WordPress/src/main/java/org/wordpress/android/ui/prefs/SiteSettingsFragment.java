package org.wordpress.android.ui.prefs;

import android.app.Activity;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.preference.EditTextPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.text.TextUtils;
import android.util.SparseBooleanArray;
import android.view.ActionMode;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager.LayoutParams;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.NumberPicker.Formatter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.collection.SparseArrayCompat;
import androidx.core.view.MenuItemCompat;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

import org.apache.commons.text.StringEscapeUtils;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.wordpress.android.BuildConfig;
import org.wordpress.android.R;
import org.wordpress.android.WordPress;
import org.wordpress.android.analytics.AnalyticsTracker;
import org.wordpress.android.analytics.AnalyticsTracker.Stat;
import org.wordpress.android.fluxc.Dispatcher;
import org.wordpress.android.fluxc.generated.SiteActionBuilder;
import org.wordpress.android.fluxc.model.SiteHomepageSettings.ShowOnFront;
import org.wordpress.android.fluxc.model.SiteModel;
import org.wordpress.android.fluxc.store.AccountStore;
import org.wordpress.android.fluxc.store.SiteStore;
import org.wordpress.android.fluxc.store.SiteStore.DeleteSiteError;
import org.wordpress.android.fluxc.store.SiteStore.OnSiteChanged;
import org.wordpress.android.fluxc.store.SiteStore.OnSiteEditorsChanged;
import org.wordpress.android.support.ZendeskHelper;
import org.wordpress.android.ui.ActivityLauncher;
import org.wordpress.android.ui.WPWebViewActivity;
import org.wordpress.android.ui.compose.components.FeedbackDialogFragment;
import org.wordpress.android.ui.main.feedbackform.FeedbackFormActivity;
import org.wordpress.android.ui.accounts.HelpActivity.Origin;
import org.wordpress.android.ui.bloggingprompts.BloggingPromptsSettingsHelper;
import org.wordpress.android.ui.bloggingreminders.BloggingReminderUtils;
import org.wordpress.android.ui.bloggingreminders.BloggingRemindersViewModel;
import org.wordpress.android.util.BuildConfigWrapper;
import org.wordpress.android.util.PlansConstants;
import org.wordpress.android.ui.posts.EditorCapabilityResolver;
import org.wordpress.android.ui.posts.EditorCapabilityState;
import org.wordpress.android.ui.posts.GutenbergKitAnnouncementController;
import org.wordpress.android.ui.posts.GutenbergKitFeatureChecker;
import org.wordpress.android.datasets.SiteSettingsProvider;
import org.wordpress.android.ui.prefs.EditTextPreferenceWithValidation.ValidationType;
import org.wordpress.android.ui.prefs.SiteSettingsFormatDialog.FormatType;
import org.wordpress.android.ui.prefs.homepage.HomepageSettingsDialog;
import org.wordpress.android.ui.prefs.taxonomies.TaxonomiesNavMenuViewModel;
import org.wordpress.android.ui.prefs.timezone.SiteSettingsTimezoneBottomSheet;
import org.wordpress.android.ui.utils.UiHelpers;
import org.wordpress.android.util.AppLog;
import org.wordpress.android.util.ArrayUtils;
import org.wordpress.android.util.HtmlUtils;
import org.wordpress.android.util.LocaleManager;
import org.wordpress.android.util.NetworkUtils;
import org.wordpress.android.util.SiteUtils;
import org.wordpress.android.util.StringUtils;
import org.wordpress.android.util.ToastUtils;
import org.wordpress.android.util.UrlUtils;
import org.wordpress.android.util.ValidationUtils;
import org.wordpress.android.util.WPActivityUtils;
import org.wordpress.android.util.WPPrefUtils;
import org.wordpress.android.util.analytics.AnalyticsUtils;
import org.wordpress.android.util.analytics.AnalyticsUtils.BlockEditorEnabledSource;
import org.wordpress.android.util.config.BloggingPromptsFeature;
import org.wordpress.android.util.config.ManageCategoriesFeatureConfig;
import org.wordpress.android.util.extensions.ContextExtensionsKt;
import org.wordpress.android.util.extensions.ViewExtensionsKt;
import org.wordpress.android.widgets.WPSnackbar;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.inject.Inject;

import kotlin.Triple;
import uniffi.wp_api.TaxonomyTypeDetailsWithEditContext;

import static org.wordpress.android.ui.prefs.WPComSiteSettings.supportsJetpackSiteAcceleratorSettings;

/**
 * Allows interfacing with WordPress site settings. Works with WP.com and WP.org v4.5+ (pending).
 * <p>
 * Settings are synced automatically when local changes are made.
 */

public class SiteSettingsFragment extends PreferenceFragment
        implements Preference.OnPreferenceChangeListener,
        Preference.OnPreferenceClickListener,
        AdapterView.OnItemLongClickListener,
        Dialog.OnDismissListener,
        SiteSettingsInterface.SiteSettingsListener,
        SiteSettingsTimezoneBottomSheet.TimezoneSelectionCallback {
    /**
     * When the user removes a site (by selecting Delete Site) the parent {@link Activity} result
     * is set to this value and {@link Activity#finish()} is invoked.
     */
    public static final int RESULT_BLOG_REMOVED = Activity.RESULT_FIRST_USER;

    /**
     * Provides the regex to identify domain HTTP(S) protocol and/or 'www' sub-domain.
     * <p>
     * Used to format user-facing {@link String}'s in certain preferences.
     */
    public static final String ADDRESS_FORMAT_REGEX = "^(https?://(w{3})?|www\\.)";

    /**
     * url that points to wordpress.com purchases
     */
    public static final String WORDPRESS_PURCHASES_URL = "https://wordpress.com/purchases";

    /**
     * url for redirecting free users to empty their sites (start over)
     */
    public static final String WORDPRESS_EMPTY_SITE_SUPPORT_URL = "https://en.support.wordpress.com/empty-site/";

    /**
     * Used to move the Uncategorized category to the beginning of the category list.
     */
    private static final int UNCATEGORIZED_CATEGORY_ID = 1;

    private static final String TIMEZONE_BOTTOM_SHEET_TAG = "timezone-dialog-tag";
    private static final String BLOGGING_REMINDERS_BOTTOM_SHEET_TAG = "blogging-reminders-dialog-tag";

    /**
     * Request code used when creating the {@link RelatedPostsDialog}.
     */
    private static final int RELATED_POSTS_REQUEST_CODE = 1;
    private static final int THREADING_REQUEST_CODE = 2;
    private static final int PAGING_REQUEST_CODE = 3;
    private static final int CLOSE_AFTER_REQUEST_CODE = 4;
    private static final int MULTIPLE_LINKS_REQUEST_CODE = 5;
    private static final int DELETE_SITE_REQUEST_CODE = 6;
    private static final int DATE_FORMAT_REQUEST_CODE = 7;
    private static final int TIME_FORMAT_REQUEST_CODE = 8;
    private static final int POSTS_PER_PAGE_REQUEST_CODE = 9;

    private static final String DELETE_SITE_TAG = "delete-site";
    private static final String PURCHASE_ORIGINAL_RESPONSE_KEY = "originalResponse";
    private static final String PURCHASE_ACTIVE_KEY = "active";
    private static final String ANALYTICS_ERROR_PROPERTY_KEY = "error";

    private static final long FETCH_DELAY = 1000;

    @Inject AccountStore mAccountStore;
    @Inject SiteStore mSiteStore;
    @Inject Dispatcher mDispatcher;
    @Inject ZendeskHelper mZendeskHelper;
    @Inject ViewModelProvider.Factory mViewModelFactory;
    @Inject BloggingPromptsFeature mBloggingPromptsFeature;
    @Inject ManageCategoriesFeatureConfig mManageCategoriesFeatureConfig;
    @Inject UiHelpers mUiHelpers;
    @Inject BuildConfigWrapper mBuildConfigWrapper;
    @Inject BloggingPromptsSettingsHelper mPromptsSettingsHelper;
    @Inject EditorCapabilityResolver mEditorCapabilityResolver;
    @Inject GutenbergKitFeatureChecker mGutenbergKitFeatureChecker;
    @Inject GutenbergKitAnnouncementController mGutenbergKitAnnouncementController;
    @Inject SiteSettingsProvider mSiteSettingsProvider;

    private BloggingRemindersViewModel mBloggingRemindersViewModel;

    private TaxonomiesNavMenuViewModel mTaxonomiesNavMenuViewModel;

    public SiteModel mSite;

    // Can interface with WP.com or WP.org
    public SiteSettingsInterface mSiteSettings;

    // Reference to the list of items being edited in the current list editor
    private List<String> mEditingList;

    // Used to ensure that settings are only fetched once throughout the lifecycle of the fragment
    private boolean mShouldFetch;

    // General settings
    private EditTextPreference mTitlePref;
    private EditTextPreference mTaglinePref;
    private EditTextPreference mAddressPref;
    private DetailListPreference mPrivacyPref;
    private DetailListPreference mLanguagePref;
    private WPSwitchPreference mBloggingPromptsPref;

    // Homepage settings
    private WPPreference mHomepagePref;

    // Account settings (NOTE: only for WP.org)
    private EditTextPreference mUsernamePref;
    private EditTextPreferenceWithValidation mPasswordPref;

    // Writing settings
    private WPSwitchPreference mGutenbergDefaultForNewPosts;
    private WPSwitchPreference mUseThemeStylesPref;
    private WPSwitchPreference mUseThirdPartyBlocksPref;
    private WPSwitchPreference mGutenbergKitPref;
    private DetailListPreference mCategoryPref;
    private DetailListPreference mFormatPref;
    private WPPreference mDateFormatPref;
    private WPPreference mTimeFormatPref;
    private DetailListPreference mWeekStartPref;
    private Preference mRelatedPostsPref;
    private Preference mTagsPref;
    private Preference mTimezonePref;
    private Preference mBloggingRemindersPref;
    private Preference mPostsPerPagePref;
    private WPSwitchPreference mAmpPref;
    private Preference mCategoriesPref;

    // Media settings
    private QuotaPreference mSiteQuotaSpacePref;

    // Discussion settings preview
    private WPSwitchPreference mAllowCommentsPref;
    private WPSwitchPreference mSendPingbacksPref;
    private WPSwitchPreference mReceivePingbacksPref;

    // Discussion settings -> Defaults for New Posts
    private WPSwitchPreference mAllowCommentsNested;
    private WPSwitchPreference mSendPingbacksNested;
    private WPSwitchPreference mReceivePingbacksNested;
    private PreferenceScreen mMorePreference;

    // Discussion settings -> Comments
    private WPSwitchPreference mIdentityRequiredPreference;
    private WPSwitchPreference mUserAccountRequiredPref;
    private Preference mCloseAfterPref;
    private DetailListPreference mSortByPref;
    private Preference mThreadingPref;
    private Preference mPagingPref;
    private DetailListPreference mAllowlistPref;
    private Preference mMultipleLinksPref;
    private Preference mModerationHoldPref;
    private Preference mDenylistPref;

    // Advanced settings
    private Preference mStartOverPref;
    private PreferenceScreen mStartOverSettingsScreen;
    private Preference mExportSitePref;
    private Preference mDeleteSitePref;

    // Jetpack settings
    private PreferenceScreen mJpSecuritySettings;
    private WPSwitchPreference mJpMonitorActivePref;
    private WPSwitchPreference mJpMonitorEmailNotesPref;
    private WPSwitchPreference mJpMonitorWpNotesPref;
    private WPSwitchPreference mJpBruteForcePref;
    private WPPreference mJpAllowlistPref;
    private WPSwitchPreference mJpSsoPref;
    private WPSwitchPreference mJpMatchEmailPref;
    private WPSwitchPreference mJpUseTwoFactorPref;

    // Jetpack media settings
    private WPSwitchPreference mAdFreeVideoHosting;
    private WPSwitchPreference mAdFreeVideoHostingNested;

    // Jetpack search
    private WPSwitchPreference mImprovedSearch;

    private PreferenceScreen mJetpackPerformanceMoreSettings;
    // Site accelerator settings
    private PreferenceScreen mSiteAcceleratorSettings;
    private PreferenceScreen mSiteAcceleratorSettingsNested;
    private WPSwitchPreference mSiteAccelerator;
    private WPSwitchPreference mSiteAcceleratorNested;
    private WPSwitchPreference mServeImagesFromOurServers;
    private WPSwitchPreference mServeImagesFromOurServersNested;
    private WPSwitchPreference mServeStaticFilesFromOurServers;
    private WPSwitchPreference mServeStaticFilesFromOurServersNested;

    public boolean mEditingEnabled = true;

    // Reference to the state of the fragment
    private boolean mIsFragmentPaused = false;

    // Hold for Moderation and Denylist settings
    private Dialog mDialog;
    private ActionMode mActionMode;
    private MultiSelectRecyclerViewAdapter mAdapter;

    // Delete site
    private ProgressDialog mDeleteSiteProgressDialog;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Activity activity = getActivity();
        ((WordPress) activity.getApplication()).component().inject(this);

        // make sure we have local site data and a network connection, otherwise finish activity
        if (!NetworkUtils.checkConnection(activity)) {
            getActivity().finish();
            return;
        }

        if (savedInstanceState == null) {
            mSite = (SiteModel) getArguments().getSerializable(WordPress.SITE);
        } else {
            mSite = (SiteModel) savedInstanceState.getSerializable(WordPress.SITE);
        }

        if (mSite == null) {
            ToastUtils.showToast(getActivity(), R.string.blog_not_found, ToastUtils.Duration.SHORT);
            getActivity().finish();
            return;
        }

        // track successful settings screen access
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_ACCESSED, mSite);

        // setup state to fetch remote settings
        mShouldFetch = true;

        // initialize the appropriate settings interface (WP.com or WP.org)
        mSiteSettings = SiteSettingsInterface.getInterface(activity, mSite, this);

        addPreferencesFromResource();

        // toggle which preferences are shown and set references
        initPreferences();
    }

    public void addPreferencesFromResource() {
        addPreferencesFromResource(R.xml.site_settings);

        // add Disconnect option for Jetpack sites when running a debug build
        if (shouldShowDisconnect()) {
            PreferenceCategory parent =
                    (PreferenceCategory) findPreference(getString(R.string.pref_key_site_discussion));
            Preference disconnectPref = new Preference(getActivity());
            disconnectPref.setTitle(getString(R.string.jetpack_disconnect_pref_title));
            disconnectPref.setKey(getString(R.string.pref_key_site_disconnect));
            disconnectPref.setOnPreferenceClickListener(preference -> {
                disconnectFromJetpack();
                return true;
            });
            parent.addPreference(disconnectPref);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        // Locally save the site. mSite can be null after site deletion or site removal (.org sites)
        updateTitle();
        mIsFragmentPaused = true;
    }

    @Override
    public void onResume() {
        super.onResume();

        // Fragment#onResume() is called after FragmentActivity#onPostResume().
        // The latter is the most secure way of keeping track of the activity's state, and
        // avoid calls to commitAllowingStateLoss.
        mIsFragmentPaused = false;

        // always load cached settings
        mSiteSettings.init(false);

        if (mShouldFetch) {
            new Handler().postDelayed(() -> {
                // initialize settings with locally cached values, fetch remote on first pass
                mSiteSettings.init(true);
            }, FETCH_DELAY);
            // stop future calls from fetching remote settings
            mShouldFetch = false;
        }
    }

    @Override
    public void onDestroyView() {
        mDispatcher.unregister(this);
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        if (mSiteSettings != null) {
            mSiteSettings.clear();
        }
        if (mDialog != null) {
            mDialog.dismiss();
        }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (data != null) {
            switch (requestCode) {
                case RELATED_POSTS_REQUEST_CODE:
                    // data is null if user cancelled editing Related Posts settings
                    mSiteSettings.setShowRelatedPosts(data.getBooleanExtra(
                            RelatedPostsDialog.SHOW_RELATED_POSTS_KEY, false));
                    mSiteSettings.setShowRelatedPostHeader(data.getBooleanExtra(
                            RelatedPostsDialog.SHOW_HEADER_KEY, false));
                    mSiteSettings.setShowRelatedPostImages(data.getBooleanExtra(
                            RelatedPostsDialog.SHOW_IMAGES_KEY, false));
                    onPreferenceChange(mRelatedPostsPref, mSiteSettings.getRelatedPostsDescription());
                    break;
                case THREADING_REQUEST_CODE:
                    int levels = data.getIntExtra(NumberPickerDialog.CUR_VALUE_KEY, -1);
                    mSiteSettings.setShouldThreadComments(levels > 1 && data.getBooleanExtra(
                            NumberPickerDialog.SWITCH_ENABLED_KEY, false));
                    onPreferenceChange(mThreadingPref, levels);
                    break;
                case PAGING_REQUEST_CODE:
                    mSiteSettings.setShouldPageComments(data.getBooleanExtra(NumberPickerDialog.SWITCH_ENABLED_KEY,
                            false));
                    onPreferenceChange(mPagingPref, data.getIntExtra(
                            NumberPickerDialog.CUR_VALUE_KEY, -1));
                    break;
                case CLOSE_AFTER_REQUEST_CODE:
                    mSiteSettings.setShouldCloseAfter(data.getBooleanExtra(NumberPickerDialog.SWITCH_ENABLED_KEY,
                            false));
                    onPreferenceChange(mCloseAfterPref, data.getIntExtra(NumberPickerDialog.CUR_VALUE_KEY, -1));
                    break;
                case MULTIPLE_LINKS_REQUEST_CODE:
                    int numLinks = data.getIntExtra(NumberPickerDialog.CUR_VALUE_KEY, -1);
                    if (numLinks < 0 || numLinks == mSiteSettings.getMultipleLinks()) {
                        return;
                    }
                    onPreferenceChange(mMultipleLinksPref, numLinks);
                    break;
                case DATE_FORMAT_REQUEST_CODE:
                    String dateFormatValue = data.getStringExtra(SiteSettingsFormatDialog.KEY_FORMAT_VALUE);
                    setDateTimeFormatPref(FormatType.DATE_FORMAT, mDateFormatPref, dateFormatValue);
                    onPreferenceChange(mDateFormatPref, dateFormatValue);
                    break;
                case TIME_FORMAT_REQUEST_CODE:
                    String timeFormatValue = data.getStringExtra(SiteSettingsFormatDialog.KEY_FORMAT_VALUE);
                    setDateTimeFormatPref(FormatType.TIME_FORMAT, mTimeFormatPref, timeFormatValue);
                    onPreferenceChange(mTimeFormatPref, timeFormatValue);
                    break;
                case POSTS_PER_PAGE_REQUEST_CODE:
                    int numPosts = data.getIntExtra(NumberPickerDialog.CUR_VALUE_KEY, -1);
                    if (numPosts > -1) {
                        onPreferenceChange(mPostsPerPagePref, numPosts);
                    }
                    break;
            }
        } else {
            if (requestCode == DELETE_SITE_REQUEST_CODE) {
                deleteSite();
            }
        }

        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container,
                             Bundle savedInstanceState) {
        // use a wrapper to apply the Calypso theme

        if (getActivity().getActionBar() != null) {
            getActivity().getActionBar().setDisplayHomeAsUpEnabled(true);
            getActivity().getActionBar().setDisplayShowHomeEnabled(true);
        }

        View view = super.onCreateView(inflater, container, savedInstanceState);

        if (view != null) {
            setupPreferenceList(view.findViewById(android.R.id.list), getResources());
        }
        mDispatcher.register(this);

        return view;
    }

    @Override
    public void onViewStateRestored(Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        addToolbarToSiteAcceleratorSettings();
        addToolbarToJpSecuritySettings();
        addToolbarToStartOverSettings();
        addToolbarToJetpackMoreSettings();
        addToolbarToSiteAcceleratorSettingsNested();
        addToolbarToMorePreference();
    }

    private AppCompatActivity getAppCompatActivity() {
        return (AppCompatActivity) getActivity();
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(WordPress.SITE, mSite);
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        if (savedInstanceState != null) {
            SiteSettingsTimezoneBottomSheet bottomSheet =
                    (SiteSettingsTimezoneBottomSheet) (getAppCompatActivity())
                            .getSupportFragmentManager().findFragmentByTag(TIMEZONE_BOTTOM_SHEET_TAG);
            if (bottomSheet != null) {
                bottomSheet.setTimezoneSettingCallback(this);
            }
        }
    }

    @Override
    public boolean onPreferenceTreeClick(PreferenceScreen screen, Preference preference) {
        super.onPreferenceTreeClick(screen, preference);

        // More preference selected, style the Discussion screen
        if (preference == mMorePreference) {
            // track user accessing the full Discussion settings screen
            AnalyticsUtils.trackWithSiteDetails(
                    AnalyticsTracker.Stat.SITE_SETTINGS_ACCESSED_MORE_SETTINGS, mSite);

            return setupMorePreferenceScreen();
        } else if (preference == mJpSecuritySettings) {
            AnalyticsTracker.track(Stat.SITE_SETTINGS_JETPACK_SECURITY_SETTINGS_VIEWED);
            setupJetpackSecurityScreen();
        } else if (preference == mSiteAcceleratorSettings) {
            setupSiteAcceleratorScreen();
        } else if (preference == mSiteAcceleratorSettingsNested) {
            setupNestedSiteAcceleratorScreen();
        } else if (preference == mJetpackPerformanceMoreSettings) {
            setupJetpackMoreSettingsScreen();
        } else if (preference == findPreference(getString(R.string.pref_key_site_start_over_screen))) {
            Dialog dialog = ((PreferenceScreen) preference).getDialog();
            if (mSite == null || dialog == null) {
                return false;
            }

            AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_START_OVER_ACCESSED, mSite);

            if (!BuildConfig.IS_JETPACK_APP || mSite.getHasFreePlan()) {
                // Don't show the start over detail screen for free users or WP app users, instead show the support page
                dialog.dismiss();
                WPWebViewActivity.openUrlByUsingGlobalWPCOMCredentials(getActivity(), WORDPRESS_EMPTY_SITE_SUPPORT_URL);
            } else {
                setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
                addToolbarToStartOverSettings();
            }
        } else if (preference == mDateFormatPref) {
            showDateOrTimeFormatDialog(FormatType.DATE_FORMAT);
        } else if (preference == mTimeFormatPref) {
            showDateOrTimeFormatDialog(FormatType.TIME_FORMAT);
        } else if (preference == mPostsPerPagePref) {
            showPostsPerPageDialog();
        } else if (preference == mTimezonePref) {
            setupTimezoneBottomSheet();
        } else if (preference == mBloggingRemindersPref) {
            setupBloggingRemindersBottomSheet();
        } else if (preference == mHomepagePref) {
            showHomepageSettings();
        }

        return false;
    }

    private void addToolbarToNestedPreference(PreferenceScreen preferenceScreen, int titleRes) {
        if (preferenceScreen != null && isAdded()) {
            Dialog dialog = preferenceScreen.getDialog();
            if (dialog != null) {
                String title = getString(titleRes);
                WPActivityUtils.addToolbarToDialog(this, dialog, title);
            }
        }
    }

    private void addToolbarToSiteAcceleratorSettings() {
        addToolbarToNestedPreference(mSiteAcceleratorSettings, R.string.site_settings_site_accelerator);
    }

    private void addToolbarToJpSecuritySettings() {
        addToolbarToNestedPreference(mJpSecuritySettings, R.string.jetpack_security_setting_title);
    }

    private void addToolbarToStartOverSettings() {
        addToolbarToNestedPreference(mStartOverSettingsScreen, R.string.start_over);
    }

    private void addToolbarToJetpackMoreSettings() {
        addToolbarToNestedPreference(mJetpackPerformanceMoreSettings, R.string.site_settings_performance);
    }

    private void addToolbarToSiteAcceleratorSettingsNested() {
        addToolbarToNestedPreference(mSiteAcceleratorSettingsNested, R.string.site_settings_site_accelerator);
    }

    private void addToolbarToMorePreference() {
        addToolbarToNestedPreference(mMorePreference, R.string.site_settings_discussion_title);
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        if (preference == mRelatedPostsPref) {
            showRelatedPostsDialog();
        } else if (preference == mMultipleLinksPref) {
            showMultipleLinksDialog();
        } else if (preference == mModerationHoldPref) {
            mEditingList = mSiteSettings.getModerationKeys();
            showListEditorDialog(R.string.site_settings_moderation_hold_title,
                    R.string.site_settings_hold_for_moderation_description);
        } else if (preference == mDenylistPref) {
            mEditingList = mSiteSettings.getDenylistKeys();
            showListEditorDialog(R.string.site_settings_denylist_title,
                    R.string.site_settings_denylist_description);
        } else if (preference == mJpAllowlistPref) {
            AnalyticsTracker.track(Stat.SITE_SETTINGS_JETPACK_ALLOWLISTED_IPS_VIEWED);
            mEditingList = mSiteSettings.getJetpackAllowlistKeys();
            showListEditorDialog(R.string.jetpack_brute_force_allowlist_title,
                    R.string.site_settings_jetpack_allowlist_description);
        } else if (preference == mStartOverPref) {
            handleStartOver();
        } else if (preference == mCloseAfterPref) {
            showCloseAfterDialog();
        } else if (preference == mPagingPref) {
            showPagingDialog();
        } else if (preference == mThreadingPref) {
            showThreadingDialog();
        } else if (preference == mCategoryPref || preference == mFormatPref) {
            return !shouldShowListPreference((DetailListPreference) preference);
        } else if (preference == mExportSitePref) {
            showExportContentDialog();
        } else if (preference == mDeleteSitePref) {
            AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_ACCESSED, mSite);
            requestPurchasesForDeletionCheck();
        } else if (preference == mTagsPref) {
            SiteSettingsTagListActivity.showTagList(getActivity(), mSite);
        } else if (preference == mCategoriesPref) {
            ActivityLauncher.showCategoriesList(getActivity(), mSite);
        } else {
            return false;
        }

        return true;
    }

    private void disconnectFromJetpack() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
        builder.setMessage(R.string.jetpack_disconnect_confirmation_message);
        builder.setPositiveButton(R.string.jetpack_disconnect_confirm, (dialog, which) -> {
            String url = String.format(Locale.US, "jetpack-blogs/%d/mine/delete", mSite.getSiteId());
            WordPress.getRestClientUtilsV1_1().post(url, response -> {
                AppLog.v(AppLog.T.API, "Successfully disconnected Jetpack site");
                ToastUtils.showToast(getActivity(), R.string.jetpack_disconnect_success_toast);
                mDispatcher.dispatch(SiteActionBuilder.newRemoveSiteAction(mSite));
                mSite = null;
            }, error -> {
                AppLog.e(AppLog.T.API, "Error disconnecting Jetpack site");
                ToastUtils.showToast(getActivity(), R.string.jetpack_disconnect_error_toast);
            });
        });
        builder.setNegativeButton(android.R.string.cancel, null);
        builder.show();
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (newValue == null || !mEditingEnabled) {
            return false;
        }

        if (preference == mJpAllowlistPref) {
            if (mJpAllowlistPref.getSummary() != mSiteSettings.getJetpackProtectAllowlistSummary()) {
                AnalyticsTracker.track(Stat.SITE_SETTINGS_JETPACK_ALLOWLISTED_IPS_CHANGED);
            }
            mJpAllowlistPref.setSummary(mSiteSettings.getJetpackProtectAllowlistSummary());
        } else if (preference == mJpMonitorActivePref) {
            mJpMonitorActivePref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackMonitor((Boolean) newValue);
        } else if (preference == mJpMonitorEmailNotesPref) {
            mJpMonitorEmailNotesPref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackMonitorEmailNotifications((Boolean) newValue);
        } else if (preference == mJpMonitorWpNotesPref) {
            mJpMonitorWpNotesPref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackMonitorWpNotifications((Boolean) newValue);
        } else if (preference == mJpBruteForcePref) {
            mJpBruteForcePref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackProtect((Boolean) newValue);
        } else if (preference == mJpSsoPref) {
            mJpSsoPref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackSso((Boolean) newValue);
        } else if (preference == mJpMatchEmailPref) {
            mJpMatchEmailPref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackSsoMatchEmail((Boolean) newValue);
        } else if (preference == mJpUseTwoFactorPref) {
            mJpUseTwoFactorPref.setChecked((Boolean) newValue);
            mSiteSettings.enableJetpackSsoTwoFactor((Boolean) newValue);
        } else if (preference == mAdFreeVideoHosting || preference == mAdFreeVideoHostingNested) {
            setAdFreeHostingChecked((Boolean) newValue);
        } else if (preference == mImprovedSearch) {
            Boolean checked = (Boolean) newValue;
            mImprovedSearch.setChecked(checked);
            mSiteSettings.enableImprovedSearch(checked);
            mSiteSettings.setJetpackSearchEnabled(checked);
        } else if (preference == mSiteAccelerator || preference == mSiteAcceleratorNested) {
            Boolean checked = (Boolean) newValue;
            setServeImagesFromOurServersChecked(checked);
            setServeStaticFilesFromOurServersChecked(checked);
            updateSiteAccelerator();
        } else if (preference == mServeImagesFromOurServers || preference == mServeImagesFromOurServersNested) {
            Boolean checked = (Boolean) newValue;
            setServeImagesFromOurServersChecked(checked);
            updateSiteAccelerator();
        } else if (preference == mServeStaticFilesFromOurServers
                   || preference == mServeStaticFilesFromOurServersNested) {
            Boolean checked = (Boolean) newValue;
            setServeStaticFilesFromOurServersChecked(checked);
            updateSiteAccelerator();
        } else if (preference == mTitlePref) {
            mSiteSettings.setTitle(newValue.toString());
            changeEditTextPreferenceValue(mTitlePref, mSiteSettings.getTitle());
        } else if (preference == mTaglinePref) {
            mSiteSettings.setTagline(newValue.toString());
            changeEditTextPreferenceValue(mTaglinePref, mSiteSettings.getTagline());
        } else if (preference == mAddressPref) {
            mSiteSettings.setAddress(newValue.toString());
            changeEditTextPreferenceValue(mAddressPref, mSiteSettings.getAddress());
        } else if (preference == mLanguagePref) {
            if (!mSiteSettings.setLanguageCode(newValue.toString())) {
                AppLog.w(AppLog.T.SETTINGS,
                        "Unknown language code " + newValue.toString() + " selected in Site Settings.");
                ToastUtils.showToast(getActivity(), R.string.site_settings_unknown_language_code_error);
            }
            changeLanguageValue(mSiteSettings.getLanguageCode());
        } else if (preference == mPrivacyPref) {
            mSiteSettings.setPrivacy(Integer.parseInt(newValue.toString()));
            setDetailListPreferenceValue(mPrivacyPref,
                    String.valueOf(mSiteSettings.getPrivacy()),
                    mSiteSettings.getPrivacyDescription());
        } else if (preference == mAllowCommentsPref || preference == mAllowCommentsNested) {
            setAllowComments((Boolean) newValue);
        } else if (preference == mSendPingbacksPref || preference == mSendPingbacksNested) {
            setSendPingbacks((Boolean) newValue);
        } else if (preference == mReceivePingbacksPref || preference == mReceivePingbacksNested) {
            setReceivePingbacks((Boolean) newValue);
        } else if (preference == mCloseAfterPref) {
            mSiteSettings.setCloseAfter(Integer.parseInt(newValue.toString()));
            mCloseAfterPref.setSummary(mSiteSettings.getCloseAfterDescription());
        } else if (preference == mSortByPref) {
            mSiteSettings.setCommentSorting(Integer.parseInt(newValue.toString()));
            setDetailListPreferenceValue(mSortByPref,
                    newValue.toString(),
                    mSiteSettings.getSortingDescription());
        } else if (preference == mThreadingPref) {
            mSiteSettings.setThreadingLevels(Integer.parseInt(newValue.toString()));
            mThreadingPref.setSummary(mSiteSettings.getThreadingDescription());
        } else if (preference == mPagingPref) {
            mSiteSettings.setPagingCount(Integer.parseInt(newValue.toString()));
            mPagingPref.setSummary(mSiteSettings.getPagingDescription());
        } else if (preference == mIdentityRequiredPreference) {
            mSiteSettings.setIdentityRequired((Boolean) newValue);
        } else if (preference == mUserAccountRequiredPref) {
            mSiteSettings.setUserAccountRequired((Boolean) newValue);
        } else if (preference == mAllowlistPref) {
            updateAllowlistSettings(Integer.parseInt(newValue.toString()));
        } else if (preference == mMultipleLinksPref) {
            mSiteSettings.setMultipleLinks(Integer.parseInt(newValue.toString()));
            String s = StringUtils.getQuantityString(getActivity(), R.string.site_settings_multiple_links_summary_zero,
                    R.string.site_settings_multiple_links_summary_one,
                    R.string.site_settings_multiple_links_summary_other,
                    mSiteSettings.getMultipleLinks());
            mMultipleLinksPref.setSummary(s);
        } else if (preference == mUsernamePref) {
            mSiteSettings.setUsername(newValue.toString());
            changeEditTextPreferenceValue(mUsernamePref, mSiteSettings.getUsername());
        } else if (preference == mPasswordPref) {
            mSiteSettings.setPassword(newValue.toString());
            ToastUtils.showToast(getActivity(), R.string.site_settings_password_updated, ToastUtils.Duration.SHORT);
        } else if (preference == mCategoryPref) {
            mSiteSettings.setDefaultCategory(Integer.parseInt(newValue.toString()));
            setDetailListPreferenceValue(mCategoryPref,
                    newValue.toString(),
                    mSiteSettings.getDefaultCategoryForDisplay().replace("%", "%%"));
        } else if (preference == mFormatPref) {
            mSiteSettings.setDefaultFormat(newValue.toString());
            setDetailListPreferenceValue(mFormatPref,
                    newValue.toString(),
                    mSiteSettings.getDefaultPostFormatDisplay());
        } else if (preference == mRelatedPostsPref) {
            mRelatedPostsPref.setSummary(newValue.toString());
        } else if (preference == mModerationHoldPref) {
            mModerationHoldPref.setSummary(mSiteSettings.getModerationHoldDescription());
        } else if (preference == mDenylistPref) {
            mDenylistPref.setSummary(mSiteSettings.getDenylistDescription());
        } else if (preference == mWeekStartPref) {
            mSiteSettings.setStartOfWeek(newValue.toString());
            mWeekStartPref.setValue(newValue.toString());
            mWeekStartPref.setSummary(mWeekStartPref.getEntry());
        } else if (preference == mDateFormatPref) {
            mSiteSettings.setDateFormat(newValue.toString());
        } else if (preference == mTimeFormatPref) {
            mSiteSettings.setTimeFormat(newValue.toString());
        } else if (preference == mPostsPerPagePref) {
            mPostsPerPagePref.setSummary(newValue.toString());
            mSiteSettings.setPostsPerPage(Integer.parseInt(newValue.toString()));
        } else if (preference == mAmpPref) {
            mSiteSettings.setAmpEnabled((Boolean) newValue);
        } else if (preference == mTimezonePref) {
            setTimezonePref(newValue.toString());
            mSiteSettings.setTimezone(newValue.toString());
        } else if (preference == mGutenbergDefaultForNewPosts) {
            if (((Boolean) newValue)) {
                SiteUtils.enableBlockEditor(mDispatcher, mSite);
            } else {
                SiteUtils.disableBlockEditor(mDispatcher, mSite);
            }
            AnalyticsUtils.trackWithSiteDetails(
                    ((Boolean) newValue) ? Stat.EDITOR_GUTENBERG_ENABLED : Stat.EDITOR_GUTENBERG_DISABLED,
                    mSite, BlockEditorEnabledSource.VIA_SITE_SETTINGS.asPropertyMap());
            // we need to refresh metadata as gutenberg_enabled is now part of the user data
            AnalyticsUtils.refreshMetadata(mAccountStore, mSiteStore);
        } else if (preference == mUseThemeStylesPref) {
            mSiteSettings.setUseThemeStyles((Boolean) newValue);
        } else if (preference == mUseThirdPartyBlocksPref) {
            mSiteSettings.setUseThirdPartyBlocks((Boolean) newValue);
        } else if (preference == mGutenbergKitPref) {
            mGutenbergKitAnnouncementController.setUseGutenbergKit(mSite, (Boolean) newValue,
                    GutenbergKitAnnouncementController.Source.SITE_SETTINGS);
            refreshEditorCapabilityPrefs();
            // "Switch back" on the My Site new-editor notice deliberately doesn't ask for feedback.
            if (!((Boolean) newValue)) {
                FeedbackDialogFragment.show(getAppCompatActivity(),
                        R.string.site_settings_gutenberg_kit_feedback_dialog_message,
                        FeedbackFormActivity.FEEDBACK_PREFIX_EDITOR);
            }
        } else if (preference == mBloggingPromptsPref) {
            final boolean isEnabled = (boolean) newValue;
            mPromptsSettingsHelper.updatePromptsCardEnabledBlocking(mSite.getId(), isEnabled);
            mPromptsSettingsHelper.trackPromptsCardEnabledSettingTapped(isEnabled);
        } else {
            return false;
        }

        mSiteSettings.saveSettings();

        return true;
    }

    @Override
    public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
        ListView listView = (ListView) parent;
        ListAdapter listAdapter = listView.getAdapter();
        Object obj = listAdapter.getItem(position);

        if (obj != null) {
            if (obj instanceof View.OnLongClickListener) {
                View.OnLongClickListener longListener = (View.OnLongClickListener) obj;
                return longListener.onLongClick(view);
            } else if (obj instanceof PreferenceHint) {
                PreferenceHint hintObj = (PreferenceHint) obj;
                if (hintObj.hasHint()) {
                    HashMap<String, Object> properties = new HashMap<>();
                    properties.put("hint_shown", hintObj.getHint());
                    AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_HINT_TOAST_SHOWN, mSite,
                            properties);
                    ToastUtils.showToast(getActivity(), hintObj.getHint(), ToastUtils.Duration.SHORT);
                }
                return true;
            }
        }

        return false;
    }

    @Override
    public void onDismiss(DialogInterface dialog) {
        if (mEditingList == mSiteSettings.getModerationKeys()) {
            onPreferenceChange(mModerationHoldPref, mEditingList.size());
        } else if (mEditingList == mSiteSettings.getDenylistKeys()) {
            onPreferenceChange(mDenylistPref, mEditingList.size());
        } else if (mEditingList == mSiteSettings.getJetpackAllowlistKeys()) {
            onPreferenceChange(mJpAllowlistPref, mEditingList.size());
        }
        mEditingList = null;
    }

    @Override
    public void onSaveError(Exception error) {
        if (!isAdded()) {
            return;
        }
        ToastUtils.showToast(getActivity(), R.string.error_post_remote_site_settings);
        getActivity().finish();
    }

    @Override
    public void onFetchError(Exception error) {
        if (!isAdded()) {
            return;
        }
        ToastUtils.showToast(getActivity(), R.string.error_fetch_remote_site_settings);
    }

    @Override
    public void onSettingsUpdated() {
        if (isAdded()) {
            setPreferencesFromSiteSettings();
        }
    }

    @Override
    public void onSettingsSaved() {
        updateTitle();
        mDispatcher.dispatch(SiteActionBuilder.newFetchSiteAction(mSite));
    }

    private void updateTitle() {
        if (mSite != null) {
            SiteModel updatedSite = mSiteStore.getSiteByLocalId(mSite.getId());
            // updatedSite can be null after site deletion or site removal (.org sites)
            if (updatedSite != null) {
                updatedSite.setName(mSiteSettings.getTitle());
                // Locally save the site
                mDispatcher.dispatch(SiteActionBuilder.newUpdateSiteAction(updatedSite));
            }
        }
    }

    @Override
    public void onCredentialsValidated(Exception error) {
        if (!isAdded()) {
            return;
        }
        if (error != null) {
            ToastUtils.showToast(WordPress.getContext(), R.string.username_or_password_incorrect);
        }
    }

    private void setupPreferenceList(ListView prefList, Resources res) {
        if (prefList == null || res == null) {
            return;
        }

        // customize list dividers
        prefList.setDivider(ContextExtensionsKt.getDrawableFromAttribute(getActivity(), android.R.attr.listDivider));
        prefList.setDividerHeight(res.getDimensionPixelSize(R.dimen.site_settings_divider_height));
        // handle long clicks on preferences to display hints
        prefList.setOnItemLongClickListener(this);
        // remove footer divider bar
        prefList.setFooterDividersEnabled(false);
        prefList.setOverscrollFooter(res.getDrawable(android.R.color.transparent));
        ViewCompat.setNestedScrollingEnabled(prefList, true);
    }

    /**
     * Helper method to retrieve {@link Preference} references and initialize any data.
     */
    public void initPreferences() {
        mTitlePref = (EditTextPreference) getChangePref(R.string.pref_key_site_title);
        mTaglinePref = (EditTextPreference) getChangePref(R.string.pref_key_site_tagline);
        mAddressPref = (EditTextPreference) getChangePref(R.string.pref_key_site_address);
        mPrivacyPref = (DetailListPreference) getChangePref(R.string.pref_key_site_visibility);
        mLanguagePref = (DetailListPreference) getChangePref(R.string.pref_key_site_language);
        mUsernamePref = (EditTextPreference) getChangePref(R.string.pref_key_site_username);
        mPasswordPref = (EditTextPreferenceWithValidation) getChangePref(R.string.pref_key_site_password);
        mPasswordPref.setValidationType(ValidationType.PASSWORD_SELF_HOSTED);
        mPasswordPref.setDialogMessage(R.string.site_settings_update_password_message);
        mPasswordPref.setOnPreferenceChangeListener(this);
        mCategoryPref = (DetailListPreference) getChangePref(R.string.pref_key_site_category);
        mTagsPref = getClickPref(R.string.pref_key_site_tags);
        mFormatPref = (DetailListPreference) getChangePref(R.string.pref_key_site_format);
        mAllowCommentsPref = (WPSwitchPreference) getChangePref(R.string.pref_key_site_allow_comments);
        mAllowCommentsNested = (WPSwitchPreference) getChangePref(R.string.pref_key_site_allow_comments_nested);
        mSendPingbacksPref = (WPSwitchPreference) getChangePref(R.string.pref_key_site_send_pingbacks);
        mSendPingbacksNested = (WPSwitchPreference) getChangePref(R.string.pref_key_site_send_pingbacks_nested);
        mReceivePingbacksPref = (WPSwitchPreference) getChangePref(R.string.pref_key_site_receive_pingbacks);
        mReceivePingbacksNested = (WPSwitchPreference) getChangePref(R.string.pref_key_site_receive_pingbacks_nested);
        mIdentityRequiredPreference = (WPSwitchPreference) getChangePref(R.string.pref_key_site_identity_required);
        mUserAccountRequiredPref = (WPSwitchPreference) getChangePref(R.string.pref_key_site_user_account_required);
        mSortByPref = (DetailListPreference) getChangePref(R.string.pref_key_site_sort_by);
        mAllowlistPref = (DetailListPreference) getChangePref(R.string.pref_key_site_allowlist);
        mMorePreference = (PreferenceScreen) getClickPref(R.string.pref_key_site_more_discussion);
        mRelatedPostsPref = getClickPref(R.string.pref_key_site_related_posts);
        mCloseAfterPref = getClickPref(R.string.pref_key_site_close_after);
        mPagingPref = getClickPref(R.string.pref_key_site_paging);
        mThreadingPref = getClickPref(R.string.pref_key_site_threading);
        mMultipleLinksPref = getClickPref(R.string.pref_key_site_multiple_links);
        mModerationHoldPref = getClickPref(R.string.pref_key_site_moderation_hold);
        mDenylistPref = getClickPref(R.string.pref_key_site_denylist);
        mStartOverPref = getClickPref(R.string.pref_key_site_start_over);
        mStartOverSettingsScreen = (PreferenceScreen) getClickPref(R.string.pref_key_site_start_over_screen);
        mExportSitePref = getClickPref(R.string.pref_key_site_export_site);
        mDeleteSitePref = getClickPref(R.string.pref_key_site_delete_site);
        mJpSecuritySettings = (PreferenceScreen) getClickPref(R.string.pref_key_jetpack_security_screen);
        mJpMonitorActivePref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_monitor_uptime);
        mJpMonitorEmailNotesPref =
                (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_send_email_notifications);
        mJpMonitorWpNotesPref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_send_wp_notifications);
        mJpSsoPref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_allow_wpcom_sign_in);
        mJpBruteForcePref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_prevent_brute_force);
        mJpMatchEmailPref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_match_via_email);
        mJpUseTwoFactorPref = (WPSwitchPreference) getChangePref(R.string.pref_key_jetpack_require_two_factor);
        mJpAllowlistPref = (WPPreference) getClickPref(R.string.pref_key_jetpack_brute_force_allowlist);
        mWeekStartPref = (DetailListPreference) getChangePref(R.string.pref_key_site_week_start);
        mDateFormatPref = (WPPreference) getChangePref(R.string.pref_key_site_date_format);
        mTimeFormatPref = (WPPreference) getChangePref(R.string.pref_key_site_time_format);
        mPostsPerPagePref = getClickPref(R.string.pref_key_site_posts_per_page);
        mTimezonePref = getClickPref(R.string.pref_key_site_timezone);
        mBloggingRemindersPref = getClickPref(R.string.pref_key_blogging_reminders);
        mBloggingPromptsPref = (WPSwitchPreference) getChangePref(R.string.pref_key_blogging_prompts);
        mHomepagePref = (WPPreference) getChangePref(R.string.pref_key_homepage_settings);
        updateHomepageSummary();
        mAmpPref = (WPSwitchPreference) getChangePref(R.string.pref_key_site_amp);
        mSiteQuotaSpacePref = (QuotaPreference) getChangePref(R.string.pref_key_site_quota_space);
        sortLanguages();
        mGutenbergDefaultForNewPosts =
                (WPSwitchPreference) getChangePref(R.string.pref_key_gutenberg_default_for_new_posts);
        mGutenbergDefaultForNewPosts.setChecked(SiteUtils.isBlockEditorDefaultForNewPost(mSite));

        mUseThemeStylesPref =
                (WPSwitchPreference) getChangePref(R.string.pref_key_use_theme_styles);
        mUseThemeStylesPref.setChecked(mSiteSettings.getUseThemeStyles());

        mUseThirdPartyBlocksPref =
                (WPSwitchPreference) getChangePref(R.string.pref_key_use_third_party_blocks);
        mUseThirdPartyBlocksPref.setChecked(mSiteSettings.getUseThirdPartyBlocks());

        mGutenbergKitPref =
                (WPSwitchPreference) getChangePref(R.string.pref_key_gutenberg_kit_enabled);
        mGutenbergKitPref.setChecked(mGutenbergKitFeatureChecker.isGutenbergKitEnabled(mSite));

        mSiteAcceleratorSettings = (PreferenceScreen) getClickPref(R.string.pref_key_site_accelerator_settings);
        mSiteAcceleratorSettingsNested =
                (PreferenceScreen) getClickPref(R.string.pref_key_site_accelerator_settings_nested);
        mSiteAccelerator = (WPSwitchPreference) getChangePref(R.string.pref_key_site_accelerator);
        mSiteAcceleratorNested = (WPSwitchPreference) getChangePref(R.string.pref_key_site_accelerator_nested);
        mServeImagesFromOurServers =
                (WPSwitchPreference) getChangePref(R.string.pref_key_serve_images_from_our_servers);
        mServeImagesFromOurServersNested =
                (WPSwitchPreference) getChangePref(R.string.pref_key_serve_images_from_our_servers_nested);
        mServeStaticFilesFromOurServers =
                (WPSwitchPreference) getChangePref(R.string.pref_key_serve_static_files_from_our_servers);
        mServeStaticFilesFromOurServersNested =
                (WPSwitchPreference) getChangePref(R.string.pref_key_serve_static_files_from_our_servers_nested);

        mAdFreeVideoHosting = (WPSwitchPreference) getChangePref(R.string.pref_key_ad_free_video_hosting);
        mAdFreeVideoHostingNested = (WPSwitchPreference) getChangePref(R.string.pref_key_ad_free_video_hosting_nested);

        mImprovedSearch = (WPSwitchPreference) getChangePref(R.string.pref_key_improved_search);

        mJetpackPerformanceMoreSettings =
                (PreferenceScreen) getClickPref(R.string.pref_key_jetpack_performance_more_settings);
        mCategoriesPref = getClickPref(R.string.pref_key_site_categories);

        boolean isAccessedViaWPComRest = SiteUtils.isAccessedViaWPComRest(mSite);

        // .com sites hide the Account category, self-hosted sites hide the Related Posts preference
        if (!isAccessedViaWPComRest) {
            // self-hosted, non-jetpack site
            removeNonSelfHostedPreferences();
        } else if (mSite.isJetpackConnected()) {
            // jetpack site
            removeNonJetpackPreferences();
        } else {
            // wp.com site
            removeNonWPComPreferences();
        }

        if (!mSite.isUsingWpComRestApi()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_homepage, R.string.pref_key_homepage_settings);
        }

        // Hidden states come only from feature flags, so removing these rows once at inflation is enough.
        if (mEditorCapabilityResolver.resolveThemeStyles(mSite).isHidden()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_editor, R.string.pref_key_use_theme_styles);
        }
        if (mEditorCapabilityResolver.resolveThirdPartyBlocks(mSite).isHidden()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_editor,
                    R.string.pref_key_use_third_party_blocks);
        }
        refreshEditorCapabilityPrefs();

        // hide the GutenbergKit switch unless the remote rollout flag is on
        if (!mGutenbergKitFeatureChecker.isGutenbergKitRemoteFeatureEnabled()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_editor,
                    R.string.pref_key_gutenberg_kit_enabled);
        } else {
            refreshGutenbergKitToggleAvailability();
        }

        // hide Admin options depending of capabilities on this site
        if ((!isAccessedViaWPComRest && !mSite.isSelfHostedAdmin())
            || (isAccessedViaWPComRest && !mSite.getHasCapabilityManageOptions())) {
            hideAdminRequiredPreferences();
        }

        // the WordPress app does not ship the Jetpack-powered settings
        final boolean jetpackFeaturesRemoved = !mBuildConfigWrapper.isJetpackApp();

        // hide site accelerator jetpack settings if plugin version < 5.8
        if (jetpackFeaturesRemoved || (
                !supportsJetpackSiteAcceleratorSettings(mSite)
                && mSite.getPlanId() != PlansConstants.BUSINESS_PLAN_ID)) {
            removeJetpackSiteAcceleratorSettings();
        }
        if (!mSite.isJetpackConnected() || (mSite.getPlanId() != PlansConstants.JETPACK_BUSINESS_PLAN_ID
                                            && mSite.getPlanId() != PlansConstants.JETPACK_PREMIUM_PLAN_ID
                                            && mSite.getPlanId() != PlansConstants.BUSINESS_PLAN_ID)) {
            removeJetpackMediaSettings();
        } else if (mSiteQuotaSpacePref != null) {
            // Premium plans show quota but don't need the long press hint
            mSiteQuotaSpacePref.setHint(null);
        }

        // Simple WPCom Sites now always default to Gutenberg Editor
        if (SiteUtils.alwaysDefaultToGutenberg(mSite)) {
            removeEditorPreferences();
        }

        // Hide "Manage" Categories if feature is not enabled
        if (!mManageCategoriesFeatureConfig.isEnabled()) {
            removeCategoriesPreference();
        }
        if (jetpackFeaturesRemoved) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_writing,
                    R.string.pref_key_site_related_posts);
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                    R.string.pref_key_jetpack_settings);
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                    R.string.pref_key_jetpack_performance_settings);
            WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_settings,
                    R.string.pref_key_ad_free_video_hosting);
            WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_more_settings,
                    R.string.pref_key_jetpack_performance_media_settings);
        }

        initBloggingSection();
        removeEmptyCategories();
        initTaxonomies();
    }

    /**
     * On Aztec-default sites the GBKit toggle is shown disabled with an explanatory summary —
     * switching mobileEditor to "gutenberg" is a prerequisite. The state must refresh whenever
     * site settings change (e.g., the user just flipped "Use block editor as default for new
     * posts" on this screen), not only at first inflation.
     */
    private void refreshGutenbergKitToggleAvailability() {
        if (mGutenbergKitPref == null || mSite == null) return;
        if (mSiteSettingsProvider.isBlockEditorDefault(mSite)) {
            mGutenbergKitPref.setEnabled(true);
            mGutenbergKitPref.setSummary(R.string.site_settings_gutenberg_kit_use_new_editor_summary);
        } else {
            mGutenbergKitPref.setEnabled(false);
            mGutenbergKitPref.setSummary(
                    getString(R.string.site_settings_gutenberg_kit_use_new_editor_summary) + "\n\n"
                            + getString(R.string.site_settings_gutenberg_kit_use_new_editor_unsupported,
                                    getString(R.string.site_settings_gutenberg_default_for_new_posts)));
        }
    }

    /**
     * Theme styles and third-party blocks depend on "Use the new editor", so refresh them whenever it changes to
     * keep their enabled state and explanation in step.
     */
    private void refreshEditorCapabilityPrefs() {
        if (mSite == null) return;
        applyEditorCapabilityState(mUseThemeStylesPref, mEditorCapabilityResolver.resolveThemeStyles(mSite),
                R.string.site_settings_use_theme_styles_summary,
                R.string.site_settings_use_theme_styles_unsupported);
        applyEditorCapabilityState(mUseThirdPartyBlocksPref, mEditorCapabilityResolver.resolveThirdPartyBlocks(mSite),
                R.string.site_settings_use_third_party_blocks_summary,
                R.string.site_settings_use_third_party_blocks_unsupported);
    }

    private void applyEditorCapabilityState(@Nullable WPSwitchPreference pref, @NonNull EditorCapabilityState state,
                                            @StringRes int summaryRes, @StringRes int capabilityMissingRes) {
        if (pref == null || state.isHidden()) return;
        String note = null;
        if (state instanceof EditorCapabilityState.Unsupported) {
            if (((EditorCapabilityState.Unsupported) state).getReason()
                == EditorCapabilityState.UnsupportedReason.NewEditorOff) {
                note = getString(R.string.site_settings_editor_requires_new_editor,
                        getString(R.string.site_settings_gutenberg_kit_use_new_editor));
            } else {
                note = getString(capabilityMissingRes);
            }
        } else if (state.getAdvisory() == EditorCapabilityState.AdvisoryReason.ThemeNotBlockTheme) {
            note = getString(R.string.site_settings_use_theme_styles_not_block_theme);
        }
        pref.setEnabled(!state.isUnsupported());
        pref.setSummary(note == null ? getString(summaryRes) : getString(summaryRes) + "\n\n" + note);
    }

    private void initTaxonomies() {
        mTaxonomiesNavMenuViewModel = new ViewModelProvider(getAppCompatActivity(), mViewModelFactory)
                .get(TaxonomiesNavMenuViewModel.class);
        mTaxonomiesNavMenuViewModel.getTaxonomies().observe(getAppCompatActivity(), this::showTaxonomies);
        mTaxonomiesNavMenuViewModel.fetchTaxonomies(mSite);
    }

    private void showTaxonomies(List<TaxonomyTypeDetailsWithEditContext> taxonomies) {
        if (taxonomies.isEmpty()) {
            return;
        }
        PreferenceGroup siteScreen = (PreferenceGroup) findPreference(getString(R.string.pref_key_site_screen));
        if (siteScreen != null) {
            // Create taxonomies preference group
            final String taxonomiesPrefKey = getString(R.string.pref_key_taxonomies);
            PreferenceGroup taxonomiesPreference = (PreferenceGroup) findPreference(taxonomiesPrefKey);
            if (taxonomiesPreference != null) {
                WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_taxonomies);
            }
            taxonomiesPreference = new PreferenceCategory(getActivity());
            taxonomiesPreference.setTitle(getString(R.string.taxonomies_title));
            taxonomiesPreference.setKey(taxonomiesPrefKey);
            siteScreen.addPreference(taxonomiesPreference);

            for (TaxonomyTypeDetailsWithEditContext taxonomy : taxonomies) {
                Preference pref = new Preference(getActivity());
                pref.setTitle(taxonomy.getName());
                pref.setKey(taxonomy.getSlug());
                pref.setOnPreferenceClickListener(preference -> {
                    ActivityLauncher.showTermsList(getActivity(), taxonomy.getSlug(), taxonomy.getName(),
                            taxonomy.getHierarchical());
                    return false;
                }
                );
                taxonomiesPreference.addPreference(pref);
            }
        }
    }

    private void updateHomepageSummary() {
        if (mSite.isUsingWpComRestApi()) {
            if (mSite.getShowOnFront() != null) {
                if (mSite.getShowOnFront().equals(ShowOnFront.POSTS.getValue())) {
                    mHomepagePref.setSummary(R.string.site_settings_classic_blog);
                } else {
                    mHomepagePref.setSummary(R.string.site_settings_static_homepage);
                }
            }
        } else {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_homepage_settings);
        }
    }

    private void setupJetpackSearch() {
        boolean isJetpackBusiness = mSite != null && mSite.isJetpackConnected()
                                    && mSite.getPlanId() == PlansConstants.JETPACK_BUSINESS_PLAN_ID;
        if (isJetpackBusiness || mSiteSettings.getJetpackSearchSupported()) {
            mImprovedSearch
                    .setChecked(mSiteSettings.isImprovedSearchEnabled() || mSiteSettings.getJetpackSearchEnabled());
        } else {
            removeJetpackSearchSettings();
        }
    }

    public void setEditingEnabled(boolean enabled) {
        // excludes mAddressPref, mMorePreference, mJpSecuritySettings
        final Preference[] editablePreference = {
                mTitlePref, mTaglinePref, mPrivacyPref, mLanguagePref, mUsernamePref,
                mPasswordPref, mCategoryPref, mCategoriesPref, mTagsPref, mFormatPref, mAllowCommentsPref,
                mAllowCommentsNested, mSendPingbacksPref, mSendPingbacksNested, mReceivePingbacksPref,
                mReceivePingbacksNested, mIdentityRequiredPreference, mUserAccountRequiredPref,
                mSortByPref, mAllowlistPref, mRelatedPostsPref, mCloseAfterPref, mPagingPref,
                mThreadingPref, mMultipleLinksPref, mModerationHoldPref, mDenylistPref, mWeekStartPref,
                mDateFormatPref, mTimeFormatPref, mTimezonePref, mBloggingRemindersPref, mPostsPerPagePref, mAmpPref,
                mDeleteSitePref, mJpMonitorActivePref, mJpMonitorEmailNotesPref, mJpSsoPref,
                mJpMonitorWpNotesPref, mJpBruteForcePref, mJpAllowlistPref, mJpMatchEmailPref, mJpUseTwoFactorPref,
                mGutenbergDefaultForNewPosts, mUseThemeStylesPref, mUseThirdPartyBlocksPref,
                mGutenbergKitPref, mHomepagePref, mBloggingPromptsPref
        };

        for (Preference preference : editablePreference) {
            if (preference != null) {
                preference.setEnabled(enabled);
            }
        }

        mEditingEnabled = enabled;
    }

    private void showPostsPerPageDialog() {
        Bundle args = new Bundle();
        args.putBoolean(NumberPickerDialog.SHOW_SWITCH_KEY, false);
        args.putString(NumberPickerDialog.TITLE_KEY, getString(R.string.site_settings_posts_per_page_title));
        args.putInt(NumberPickerDialog.MIN_VALUE_KEY, 1);
        args.putInt(NumberPickerDialog.MAX_VALUE_KEY, getResources().getInteger(R.integer.posts_per_page_limit));
        args.putInt(NumberPickerDialog.CUR_VALUE_KEY, mSiteSettings.getPostsPerPage());
        showNumberPickerDialog(args, POSTS_PER_PAGE_REQUEST_CODE, "posts-per-page-dialog");
    }

    private void showRelatedPostsDialog() {
        DialogFragment relatedPosts = new RelatedPostsDialog();
        Bundle args = new Bundle();
        args.putBoolean(RelatedPostsDialog.SHOW_RELATED_POSTS_KEY, mSiteSettings.getShowRelatedPosts());
        args.putBoolean(RelatedPostsDialog.SHOW_HEADER_KEY, mSiteSettings.getShowRelatedPostHeader());
        args.putBoolean(RelatedPostsDialog.SHOW_IMAGES_KEY, mSiteSettings.getShowRelatedPostImages());
        relatedPosts.setArguments(args);
        relatedPosts.setTargetFragment(this, RELATED_POSTS_REQUEST_CODE);
        relatedPosts.show(getFragmentManager(), "related-posts");
    }

    private void showNumberPickerDialog(Bundle args, int requestCode, String tag) {
        showNumberPickerDialog(args, requestCode, tag, null);
    }

    private void showNumberPickerDialog(Bundle args, int requestCode, String tag, Formatter format) {
        NumberPickerDialog dialog = new NumberPickerDialog();
        dialog.setNumberFormat(format);
        dialog.setArguments(args);
        dialog.setTargetFragment(this, requestCode);
        dialog.show(getFragmentManager(), tag);
    }

    private void showPagingDialog() {
        Bundle args = new Bundle();
        args.putBoolean(NumberPickerDialog.SHOW_SWITCH_KEY, true);
        args.putBoolean(NumberPickerDialog.SWITCH_ENABLED_KEY, mSiteSettings.getShouldPageComments());
        args.putString(NumberPickerDialog.SWITCH_TITLE_KEY, getString(R.string.site_settings_paging_title));
        args.putString(NumberPickerDialog.SWITCH_DESC_KEY, getString(R.string.site_settings_paging_dialog_description));
        args.putString(NumberPickerDialog.TITLE_KEY, getString(R.string.site_settings_paging_title));
        args.putString(NumberPickerDialog.HEADER_TEXT_KEY, getString(R.string.site_settings_paging_dialog_header));
        args.putInt(NumberPickerDialog.MIN_VALUE_KEY, 1);
        args.putInt(NumberPickerDialog.MAX_VALUE_KEY, getResources().getInteger(R.integer.paging_limit));
        args.putInt(NumberPickerDialog.CUR_VALUE_KEY, mSiteSettings.getPagingCount());
        showNumberPickerDialog(args, PAGING_REQUEST_CODE, "paging-dialog");
    }

    private void showThreadingDialog() {
        Bundle args = new Bundle();
        args.putBoolean(NumberPickerDialog.SHOW_SWITCH_KEY, true);
        args.putBoolean(NumberPickerDialog.SWITCH_ENABLED_KEY, mSiteSettings.getShouldThreadComments());
        args.putString(NumberPickerDialog.SWITCH_TITLE_KEY, getString(R.string.site_settings_threading_title));
        args.putString(NumberPickerDialog.SWITCH_DESC_KEY,
                getString(R.string.site_settings_threading_dialog_description));
        args.putString(NumberPickerDialog.TITLE_KEY, getString(R.string.site_settings_threading_title));
        args.putString(NumberPickerDialog.HEADER_TEXT_KEY, getString(R.string.site_settings_threading_dialog_header));
        args.putInt(NumberPickerDialog.MIN_VALUE_KEY, 2);
        args.putInt(NumberPickerDialog.MAX_VALUE_KEY, getResources().getInteger(R.integer.threading_limit));
        args.putInt(NumberPickerDialog.CUR_VALUE_KEY, mSiteSettings.getThreadingLevels());
        showNumberPickerDialog(args, THREADING_REQUEST_CODE, "threading-dialog",
                value -> mSiteSettings.getThreadingDescriptionForLevel(value));
    }

    private void showExportContentDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
        builder.setTitle(R.string.export_your_content);
        String email = mAccountStore.getAccount().getEmail();
        builder.setMessage(getString(R.string.export_your_content_message, email));
        builder.setPositiveButton(R.string.site_settings_export_content_title, (dialog, which) -> {
            AnalyticsUtils.trackWithSiteDetails(Stat.SITE_SETTINGS_EXPORT_SITE_REQUESTED, mSite);
            exportSite();
        });
        builder.setNegativeButton(R.string.cancel, null);

        builder.show();
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_EXPORT_SITE_ACCESSED, mSite);
    }

    private void showDateOrTimeFormatDialog(@NonNull FormatType formatType) {
        String formatString =
                formatType == FormatType.DATE_FORMAT ? mSiteSettings.getDateFormat() : mSiteSettings.getTimeFormat();
        SiteSettingsFormatDialog dialog = SiteSettingsFormatDialog.newInstance(formatType, formatString);
        int requestCode = formatType == FormatType.DATE_FORMAT ? DATE_FORMAT_REQUEST_CODE : TIME_FORMAT_REQUEST_CODE;
        dialog.setTargetFragment(this, requestCode);
        dialog.show(getFragmentManager(), "format-dialog-tag");
    }

    private void setupTimezoneBottomSheet() {
        if (mTimezonePref == null || !isAdded()) {
            return;
        }

        SiteSettingsTimezoneBottomSheet bottomSheet = SiteSettingsTimezoneBottomSheet.newInstance();
        bottomSheet.setTimezoneSettingCallback(this);
        bottomSheet.show((getAppCompatActivity()).getSupportFragmentManager(), TIMEZONE_BOTTOM_SHEET_TAG);
    }

    private void initBloggingSection() {
        initBloggingReminders();
        initBloggingPrompts();

        // check if there's still any blogging settings visible, if not remove the whole section
        final PreferenceCategory blogging = (PreferenceCategory) findPreference(getString(R.string.pref_key_blogging));
        if (blogging.getPreferenceCount() == 0) removeBloggingSection();
    }

    private void initBloggingReminders() {
        if (mBloggingRemindersPref == null || !isAdded()) {
            return;
        }

        if (!BuildConfig.IS_JETPACK_APP) {
            removeBloggingRemindersSettings();
        } else {
            mBloggingRemindersViewModel = new ViewModelProvider(getAppCompatActivity(), mViewModelFactory)
                    .get(BloggingRemindersViewModel.class);
            BloggingReminderUtils.observeBottomSheet(
                    mBloggingRemindersViewModel.isBottomSheetShowing(),
                    getAppCompatActivity(),
                    BLOGGING_REMINDERS_BOTTOM_SHEET_TAG,
                    () -> getAppCompatActivity().getSupportFragmentManager()
            );
            mBloggingRemindersViewModel
                    .getBlogSettingsUiState(mSite.getId())
                    .observe(getAppCompatActivity(), s -> {
                        if (mBloggingRemindersPref != null) {
                            final CharSequence summary = mUiHelpers.getTextOfUiString(getActivity(), s);
                            mBloggingRemindersPref.setSummary(summary);
                        }
                    });
        }
    }

    private void setupBloggingRemindersBottomSheet() {
        if (mBloggingRemindersPref == null || !isAdded() || mSite == null || mBloggingRemindersViewModel == null) {
            return;
        }
        mBloggingRemindersViewModel.onBlogSettingsItemClicked(mSite.getId());
    }

    private void initBloggingPrompts() {
        if (!mPromptsSettingsHelper.shouldShowPromptsSetting()) {
            removeBloggingPromptsSettings();
            return;
        }

        mPromptsSettingsHelper
                .getPromptsCardEnabledLiveData(mSite.getId())
                .observe(getAppCompatActivity(), isEnabled -> {
                    if (mBloggingPromptsPref != null) {
                        mBloggingPromptsPref.setChecked(isEnabled);
                    }
                });
    }

    private void showHomepageSettings() {
        HomepageSettingsDialog homepageSettingsDialog = HomepageSettingsDialog.Companion.newInstance(mSite);
        homepageSettingsDialog
                .show((getAppCompatActivity()).getSupportFragmentManager(), "homepage-settings-dialog-tag");
    }

    private void dismissProgressDialog(ProgressDialog progressDialog) {
        if (progressDialog != null && progressDialog.isShowing()) {
            try {
                progressDialog.dismiss();
            } catch (IllegalArgumentException e) {
                // dialog doesn't exist
            }
        }
    }

    private void requestPurchasesForDeletionCheck() {
        final ProgressDialog progressDialog =
                ProgressDialog.show(getActivity(), "", getString(R.string.checking_purchases), true, false);
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_PURCHASES_REQUESTED, mSite);
        WordPress.getRestClientUtils().getSitePurchases(mSite.getSiteId(), response -> {
            dismissProgressDialog(progressDialog);
            if (isAdded()) {
                showPurchasesOrDeleteSiteDialog(response);
            }
        }, error -> {
            dismissProgressDialog(progressDialog);
            if (isAdded()) {
                ToastUtils.showToast(getActivity(), getString(R.string.purchases_request_error));
                AppLog.e(AppLog.T.API,
                        "Error occurred while requesting purchases for deletion check: " + error.toString());
            }
        });
    }

    private void showPurchasesOrDeleteSiteDialog(JSONObject response) {
        try {
            JSONArray purchases = response.getJSONArray(PURCHASE_ORIGINAL_RESPONSE_KEY);
            if (hasActivePurchases(purchases)) {
                showPurchasesDialog();
            } else {
                showDeleteSiteWarningDialog();
            }
        } catch (JSONException e) {
            AppLog.e(AppLog.T.API, "Error occurred while trying to delete site: " + e.toString());
        }
    }

    private void showPurchasesDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
        builder.setTitle(R.string.premium_upgrades_title);
        builder.setMessage(R.string.premium_upgrades_message);
        builder.setPositiveButton(R.string.show_purchases, (dialog, which) -> {
            AnalyticsUtils.trackWithSiteDetails(
                    Stat.SITE_SETTINGS_DELETE_SITE_PURCHASES_SHOW_CLICKED, mSite);
            WPWebViewActivity.openUrlByUsingGlobalWPCOMCredentials(getActivity(), WORDPRESS_PURCHASES_URL);
        });
        builder.setNegativeButton(getString(R.string.cancel), (dialog, which) -> dialog.dismiss());
        builder.show();
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_PURCHASES_SHOWN, mSite);
    }

    private boolean hasActivePurchases(JSONArray purchases) throws JSONException {
        for (int i = 0; i < purchases.length(); i++) {
            JSONObject purchase = purchases.getJSONObject(i);
            int active = purchase.getInt(PURCHASE_ACTIVE_KEY);

            if (active == 1) {
                return true;
            }
        }

        return false;
    }

    private void showDeleteSiteWarningDialog() {
        if (!isAdded() || mIsFragmentPaused) {
            return;
        }

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
        builder.setTitle(R.string.delete_site_warning_title);
        String text = getString(R.string.delete_site_warning, "<b>" + UrlUtils.getHost(mSite.getUrl()) + "</b>")
                      + "<br><br>"
                      + "<i>" + getString(R.string.delete_site_warning_subtitle) + "</i>";
        builder.setMessage(HtmlUtils.fromHtml(text));
        builder.setPositiveButton(R.string.yes, (dialog, which) -> showDeleteSiteDialog());
        builder.setNegativeButton(R.string.cancel, null);
        builder.show();
    }

    private void showDeleteSiteDialog() {
        if (mIsFragmentPaused) {
            return; // Do not show the DeleteSiteDialogFragment if the fragment was paused.
        }
        // DialogFragment internally uses commit(), and not commitAllowingStateLoss, crashing the app in case like that.
        Bundle args = new Bundle();
        args.putString(DeleteSiteDialogFragment.SITE_DOMAIN_KEY, UrlUtils.getHost(mSite.getUrl()));
        DeleteSiteDialogFragment deleteSiteDialogFragment = new DeleteSiteDialogFragment();
        deleteSiteDialogFragment.setArguments(args);
        deleteSiteDialogFragment.setTargetFragment(this, DELETE_SITE_REQUEST_CODE);
        deleteSiteDialogFragment.show(getFragmentManager(), DELETE_SITE_TAG);
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_ACCESSED, mSite);
    }

    private void showCloseAfterDialog() {
        Bundle args = new Bundle();
        args.putBoolean(NumberPickerDialog.SHOW_SWITCH_KEY, true);
        args.putBoolean(NumberPickerDialog.SWITCH_ENABLED_KEY, mSiteSettings.getShouldCloseAfter());
        args.putString(NumberPickerDialog.SWITCH_TITLE_KEY,
                getString(R.string.site_settings_close_after_dialog_switch_text));
        args.putString(NumberPickerDialog.SWITCH_DESC_KEY,
                getString(R.string.site_settings_close_after_dialog_description));
        args.putString(NumberPickerDialog.TITLE_KEY, getString(R.string.site_settings_close_after_dialog_title));
        args.putString(NumberPickerDialog.HEADER_TEXT_KEY, getString(R.string.site_settings_close_after_dialog_header));
        args.putInt(NumberPickerDialog.MIN_VALUE_KEY, 1);
        args.putInt(NumberPickerDialog.MAX_VALUE_KEY, getResources().getInteger(R.integer.close_after_limit));
        args.putInt(NumberPickerDialog.CUR_VALUE_KEY, mSiteSettings.getCloseAfter());
        showNumberPickerDialog(args, CLOSE_AFTER_REQUEST_CODE, "close-after-dialog");
    }

    private void showMultipleLinksDialog() {
        Bundle args = new Bundle();
        args.putBoolean(NumberPickerDialog.SHOW_SWITCH_KEY, false);
        args.putString(NumberPickerDialog.TITLE_KEY, getString(R.string.site_settings_multiple_links_title));
        args.putInt(NumberPickerDialog.MIN_VALUE_KEY, 0);
        args.putInt(NumberPickerDialog.MAX_VALUE_KEY, getResources().getInteger(R.integer.max_links_limit));
        args.putInt(NumberPickerDialog.CUR_VALUE_KEY, mSiteSettings.getMultipleLinks());
        showNumberPickerDialog(args, MULTIPLE_LINKS_REQUEST_CODE, "multiple-links-dialog");
    }

    public void setPreferencesFromSiteSettings() {
        changeEditTextPreferenceValue(mTitlePref, mSiteSettings.getTitle());
        changeEditTextPreferenceValue(mTaglinePref, mSiteSettings.getTagline());
        changeEditTextPreferenceValue(mAddressPref, mSiteSettings.getAddress());
        changeEditTextPreferenceValue(mUsernamePref, mSiteSettings.getUsername());
        changeEditTextPreferenceValue(mPasswordPref, mSiteSettings.getPassword());
        changeLanguageValue(mSiteSettings.getLanguageCode());
        setDetailListPreferenceValue(mPrivacyPref,
                String.valueOf(mSiteSettings.getPrivacy()),
                mSiteSettings.getPrivacyDescription());
        setCategories();
        setPostFormats();
        setAllowComments(mSiteSettings.getAllowComments());
        setSendPingbacks(mSiteSettings.getSendPingbacks());
        setReceivePingbacks(mSiteSettings.getReceivePingbacks());
        setDetailListPreferenceValue(mSortByPref,
                String.valueOf(mSiteSettings.getCommentSorting()),
                mSiteSettings.getSortingDescription());
        int approval = mSiteSettings.getManualApproval()
                ? mSiteSettings.getUseCommentAllowlist() ? 0
                : -1 : 1;
        setDetailListPreferenceValue(mAllowlistPref, String.valueOf(approval), getAllowlistSummary(approval));
        String s = StringUtils.getQuantityString(getActivity(), R.string.site_settings_multiple_links_summary_zero,
                R.string.site_settings_multiple_links_summary_one,
                R.string.site_settings_multiple_links_summary_other,
                mSiteSettings.getMultipleLinks());
        mMultipleLinksPref.setSummary(s);
        mIdentityRequiredPreference.setChecked(mSiteSettings.getIdentityRequired());
        mUserAccountRequiredPref.setChecked(mSiteSettings.getUserAccountRequired());
        mThreadingPref.setSummary(mSiteSettings.getThreadingDescription());
        mCloseAfterPref.setSummary(mSiteSettings.getCloseAfterDescriptionForPeriod());
        mPagingPref.setSummary(mSiteSettings.getPagingDescription());
        mRelatedPostsPref.setSummary(mSiteSettings.getRelatedPostsDescription());
        mModerationHoldPref.setSummary(mSiteSettings.getModerationHoldDescription());
        mDenylistPref.setSummary(mSiteSettings.getDenylistDescription());
        mJpMonitorActivePref.setChecked(mSiteSettings.isJetpackMonitorEnabled());
        mJpMonitorEmailNotesPref.setChecked(mSiteSettings.shouldSendJetpackMonitorEmailNotifications());
        mJpMonitorWpNotesPref.setChecked(mSiteSettings.shouldSendJetpackMonitorWpNotifications());
        mJpBruteForcePref.setChecked(mSiteSettings.isJetpackProtectEnabled());
        mJpSsoPref.setChecked(mSiteSettings.isJetpackSsoEnabled());
        mJpMatchEmailPref.setChecked(mSiteSettings.isJetpackSsoMatchEmailEnabled());
        mJpUseTwoFactorPref.setChecked(mSiteSettings.isJetpackSsoTwoFactorEnabled());
        mJpAllowlistPref.setSummary(mSiteSettings.getJetpackProtectAllowlistSummary());
        mWeekStartPref.setValue(mSiteSettings.getStartOfWeek());
        mWeekStartPref.setSummary(mWeekStartPref.getEntry());
        mGutenbergDefaultForNewPosts.setChecked(SiteUtils.isBlockEditorDefaultForNewPost(mSite));
        mUseThemeStylesPref.setChecked(mSiteSettings.getUseThemeStyles());
        mUseThirdPartyBlocksPref.setChecked(mSiteSettings.getUseThirdPartyBlocks());
        if (mGutenbergKitPref != null) {
            mGutenbergKitPref.setChecked(mGutenbergKitFeatureChecker.isGutenbergKitEnabled(mSite));
            refreshGutenbergKitToggleAvailability();
        }
        refreshEditorCapabilityPrefs();
        setAdFreeHostingChecked(mSiteSettings.isAdFreeHostingEnabled());
        boolean checked = mSiteSettings.isImprovedSearchEnabled() || mSiteSettings.getJetpackSearchEnabled();
        mImprovedSearch.setChecked(checked);

        updateSiteAccelerator();
        setServeImagesFromOurServersChecked(mSiteSettings.isServeImagesFromOurServersEnabled());
        setServeStaticFilesFromOurServersChecked(mSiteSettings.isServeStaticFilesFromOurServersEnabled());

        if (mSiteSettings.getAmpSupported()) {
            mAmpPref.setChecked(mSiteSettings.getAmpEnabled());
        } else {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_traffic);
        }

        setupJetpackSearch();

        // Remove More Jetpack performance settings when the search is not visible
        if (!isShowingImproveSearchPreference()) {
            removeMoreJetpackSettings();
        }

        setDateTimeFormatPref(FormatType.DATE_FORMAT, mDateFormatPref, mSiteSettings.getDateFormat());
        setDateTimeFormatPref(FormatType.TIME_FORMAT, mTimeFormatPref, mSiteSettings.getTimeFormat());

        mPostsPerPagePref.setSummary(String.valueOf(mSiteSettings.getPostsPerPage()));
        setTimezonePref(mSiteSettings.getTimezone());
        updateQuotaSpacePreference();
    }

    private void updateQuotaSpacePreference() {
        if (mSiteQuotaSpacePref == null) {
            return;
        }
        mSiteQuotaSpacePref.setSummary(mSiteSettings.getQuotaDiskSpace());
        if (mSite != null && mSite.hasDiskSpaceQuotaInformation()) {
            mSiteQuotaSpacePref.setProgress((int) mSite.getSpacePercentUsed());
        }
    }

    private boolean isShowingImproveSearchPreference() {
        return mJetpackPerformanceMoreSettings.findPreference(getString(R.string.pref_key_jetpack_search_settings))
               != null;
    }

    private void updateSiteAccelerator() {
        boolean siteAcceleratorEnabled = mSiteSettings.isServeImagesFromOurServersEnabled() || mSiteSettings
                .isServeStaticFilesFromOurServersEnabled();
        setSiteAcceleratorSettingsSummary(siteAcceleratorEnabled ? R.string.site_settings_site_accelerator_on
                : R.string.site_settings_site_accelerator_off);
        setSiteAcceleratorChecked(siteAcceleratorEnabled);
        ListAdapter adapter = mSiteAcceleratorSettings.getRootAdapter();
        if (adapter instanceof BaseAdapter) {
            ((BaseAdapter) adapter).notifyDataSetChanged();
        }
        ListAdapter adapterNested = mSiteAcceleratorSettingsNested.getRootAdapter();
        if (adapterNested instanceof BaseAdapter) {
            ((BaseAdapter) adapterNested).notifyDataSetChanged();
        }
    }

    private void setSiteAcceleratorSettingsSummary(int summaryRes) {
        mSiteAcceleratorSettings.setSummary(summaryRes);
        mSiteAcceleratorSettingsNested.setSummary(summaryRes);
    }

    private void setSiteAcceleratorChecked(boolean checked) {
        mSiteAccelerator.setChecked(checked);
        mSiteAcceleratorNested.setChecked(checked);
    }

    private void setAdFreeHostingChecked(boolean checked) {
        mSiteSettings.enableAdFreeHosting(checked);
        mAdFreeVideoHosting.setChecked(checked);
        mAdFreeVideoHostingNested.setChecked(checked);
    }

    private void setServeImagesFromOurServersChecked(boolean checked) {
        mSiteSettings.enableServeImagesFromOurServers(checked);
        mServeImagesFromOurServers.setChecked(checked);
        mServeImagesFromOurServersNested.setChecked(checked);
    }

    private void setServeStaticFilesFromOurServersChecked(boolean checked) {
        mSiteSettings.enableServeStaticFilesFromOurServers(checked);
        mServeStaticFilesFromOurServers.setChecked(checked);
        mServeStaticFilesFromOurServersNested.setChecked(checked);
    }

    private void setDateTimeFormatPref(FormatType formatType, WPPreference formatPref, String formatValue) {
        String[] entries = formatType.getEntries(getActivity());
        String[] values = formatType.getValues(getActivity());

        // return predefined format if there's a match
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(formatValue)) {
                formatPref.setSummary(entries[i]);
                return;
            }
        }

        // not a predefined format, so it must be custom
        formatPref.setSummary(R.string.site_settings_format_entry_custom);
    }

    private void setTimezonePref(String timezoneValue) {
        if (timezoneValue == null) {
            return;
        }

        String timezone = timezoneValue.replace("_", " ");
        int index = timezone.lastIndexOf("/");
        if (index > -1) {
            mTimezonePref.setSummary(timezone.substring(index + 1));
        } else {
            mTimezonePref.setSummary(timezone);
        }
    }

    private void setBloggingRemindersValue(String value) {
        if (value == null) {
            return;
        }
        mBloggingRemindersPref.setSummary(value);
    }

    private void setCategories() {
        // Ignore if there are no changes
        if (mSiteSettings.isSameCategoryList(mCategoryPref.getEntryValues())) {
            mCategoryPref.setValue(String.valueOf(mSiteSettings.getDefaultCategory()));
            mCategoryPref.setSummary(mSiteSettings.getDefaultCategoryForDisplay());
            return;
        }

        SparseArrayCompat<String> categories = mSiteSettings.getCategoryNames();
        CharSequence[] entries = new CharSequence[categories.size()];
        CharSequence[] values = new CharSequence[categories.size()];
        int i = 0;
        int numOfCategories = categories.size();
        for (int j = 0; j < numOfCategories; j++) {
            int key = categories.keyAt(j);
            entries[i] = categories.get(key);
            values[i] = String.valueOf(key);
            if (key == UNCATEGORIZED_CATEGORY_ID) {
                CharSequence temp = entries[0];
                entries[0] = entries[i];
                entries[i] = temp;
                temp = values[0];
                values[0] = values[i];
                values[i] = temp;
            }
            ++i;
        }

        mCategoryPref.setEntries(entries);
        mCategoryPref.setEntryValues(values);
        mCategoryPref.setValue(String.valueOf(mSiteSettings.getDefaultCategory()));
        mCategoryPref.setSummary(mSiteSettings.getDefaultCategoryForDisplay().replace("%", "%%"));
    }

    private void setPostFormats() {
        // Ignore if there are no changes
        if (mSiteSettings.isSameFormatList(mFormatPref.getEntryValues())) {
            mFormatPref.setValue(mSiteSettings.getDefaultPostFormat());
            mFormatPref.setSummary(mSiteSettings.getDefaultPostFormatDisplay());
            return;
        }

        // clone the post formats map
        final Map<String, String> postFormats = new HashMap<>(mSiteSettings.getFormats());

        // transform the keys and values into arrays and set the ListPreference's data
        mFormatPref.setEntries(postFormats.values().toArray(new String[0]));
        mFormatPref.setEntryValues(postFormats.keySet().toArray(new String[0]));
        mFormatPref.setValue(mSiteSettings.getDefaultPostFormat());
        mFormatPref.setSummary(mSiteSettings.getDefaultPostFormatDisplay());
    }

    private void setAllowComments(boolean newValue) {
        mSiteSettings.setAllowComments(newValue);
        mAllowCommentsPref.setChecked(newValue);
        mAllowCommentsNested.setChecked(newValue);
    }

    private void setSendPingbacks(boolean newValue) {
        mSiteSettings.setSendPingbacks(newValue);
        mSendPingbacksPref.setChecked(newValue);
        mSendPingbacksNested.setChecked(newValue);
    }

    private void setReceivePingbacks(boolean newValue) {
        mSiteSettings.setReceivePingbacks(newValue);
        mReceivePingbacksPref.setChecked(newValue);
        mReceivePingbacksNested.setChecked(newValue);
    }

    public void setDetailListPreferenceValue(DetailListPreference pref, String value, String summary) {
        pref.setValue(value);
        pref.setSummary(summary);
        pref.refreshAdapter();
    }

    /**
     * Helper method to perform validation and set multiple properties on an EditTextPreference.
     * If newValue is equal to the current preference text no action will be taken.
     */
    public void changeEditTextPreferenceValue(EditTextPreference pref, String newValue) {
        if (newValue == null || pref == null || pref.getEditText().isInEditMode()) {
            return;
        }

        if (!newValue.equals(pref.getSummary())) {
            String formattedValue = StringEscapeUtils.unescapeHtml4(newValue.replaceFirst(ADDRESS_FORMAT_REGEX, ""));

            pref.setText(formattedValue);
            pref.setSummary(formattedValue);
        }
    }

    /**
     * Detail strings for the dialog are generated in the selected language.
     *
     * @param newValue languageCode
     */
    private void changeLanguageValue(String newValue) {
        if (mLanguagePref == null || newValue == null) {
            return;
        }

        if (TextUtils.isEmpty(mLanguagePref.getSummary())
            || !newValue.equals(mLanguagePref.getValue())) {
            mLanguagePref.setValue(newValue);
            String summary = LocaleManager.getLanguageString(newValue, LocaleManager.languageLocale(newValue));
            mLanguagePref.setSummary(summary);
            mLanguagePref.refreshAdapter();
        }
    }

    private void sortLanguages() {
        if (mLanguagePref == null) {
            return;
        }

        Triple<String[], String[], String[]> supportedLocales = LocaleManager
                .createSortedLanguageDisplayStrings(mLanguagePref.getEntryValues(), LocaleManager.languageLocale(null));
        if (supportedLocales != null) {
            String[] sortedEntries = supportedLocales.component1();
            String[] sortedValues = supportedLocales.component2();
            String[] localizedEntries = supportedLocales.component3();

            mLanguagePref.setEntries(sortedEntries);
            mLanguagePref.setEntryValues(sortedValues);
            mLanguagePref.setDetails(localizedEntries);
        }
    }

    private String getAllowlistSummary(int value) {
        if (isAdded()) {
            switch (value) {
                case -1:
                    return getString(R.string.site_settings_allowlist_none_summary);
                case 0:
                    return getString(R.string.site_settings_allowlist_known_summary);
                case 1:
                    return getString(R.string.site_settings_allowlist_all_summary);
            }
        }
        return "";
    }

    private void updateAllowlistSettings(int val) {
        mSiteSettings.setManualApproval(val == -1);
        mSiteSettings.setUseCommentAllowlist(val == 0);
        setDetailListPreferenceValue(mAllowlistPref,
                String.valueOf(val),
                getAllowlistSummary(val));
    }

    private void handleStartOver() {
        // Only paid plans should be handled here, free plans should be redirected to website from "Start Over" button
        if (mSite == null || mSite.getHasFreePlan()) {
            return;
        }
        final Intent intent = new Intent(Intent.ACTION_SENDTO);
        intent.setData(Uri.parse("mailto:"));
        intent.putExtra(Intent.EXTRA_EMAIL, new String[]{"help@wordpress.com"});
        intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.start_over_email_subject,
                SiteUtils.getHomeURLOrHostName(mSite)));
        intent.putExtra(Intent.EXTRA_TEXT, getString(R.string.start_over_email_body, mSite.getUrl()));
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.contact_support)));
        } catch (android.content.ActivityNotFoundException ex) {
            ToastUtils.showToast(getActivity(), R.string.start_over_email_intent_error);
        }
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_START_OVER_CONTACT_SUPPORT_CLICKED,
                mSite);
    }

    private void showListEditorDialog(int titleRes, int headerRes) {
        mDialog = new Dialog(getActivity(), R.style.WordPress);
        mDialog.setOnDismissListener(this);
        mDialog.setTitle(titleRes);
        mDialog.setContentView(getListEditorView(getString(headerRes)));
        mDialog.show();
        WPActivityUtils.addToolbarToDialog(this, mDialog, getString(titleRes));
    }

    private View getListEditorView(String headerText) {
        View view = View.inflate(getActivity(), R.layout.list_editor, null);
        ((TextView) view.findViewById(R.id.list_editor_header_text)).setText(headerText);

        mAdapter = null;
        final EmptyViewRecyclerView list = view.findViewById(R.id.list);
        list.setLayoutManager(
                new SmoothScrollLinearLayoutManager(
                        getActivity(),
                        LinearLayoutManager.VERTICAL,
                        false,
                        getResources().getInteger(android.R.integer.config_mediumAnimTime)
                )
        );
        list.setAdapter(getAdapter());
        list.setEmptyView(view.findViewById(R.id.empty_view));
        list.addOnItemTouchListener(
                new RecyclerViewItemClickListener(
                        getActivity(),
                        list,
                        new RecyclerViewItemClickListener.OnItemClickListener() {
                            @Override
                            public void onItemClick(View view, int position) {
                                if (mActionMode != null) {
                                    getAdapter().toggleItemSelected(position);
                                    mActionMode.invalidate();
                                    if (getAdapter().getItemsSelected().size() <= 0) {
                                        mActionMode.finish();
                                    }
                                }
                            }

                            @Override
                            public void onLongItemClick(View view, int position) {
                                if (mActionMode == null) {
                                    if (view.isHapticFeedbackEnabled()) {
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                                    }

                                    mDialog.getWindow().getDecorView().startActionMode(new ActionModeCallback());
                                    getAdapter().setItemSelected(position);
                                    mActionMode.invalidate();
                                }
                            }
                        }
                )
        );
        FloatingActionButton button = view.findViewById(R.id.fab_button);
        button.setOnClickListener(v -> {
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
            final EditText input = new EditText(getActivity());
            input.setWidth(getResources().getDimensionPixelSize(R.dimen.list_editor_input_max_width));
            input.setHint(R.string.site_settings_list_editor_input_hint);
            builder.setPositiveButton(android.R.string.ok, (dialog, which) -> {
                String entry = input.getText().toString();
                if (!TextUtils.isEmpty(entry) && !mEditingList.contains(entry)) {
                    // don't modify mEditingList if it's not a reference to the JP allowlist keys
                    if (mEditingList == mSiteSettings.getJetpackAllowlistKeys() && !isValidIpOrRange(entry)) {
                        ToastUtils.showToast(getActivity(), R.string.invalid_ip_or_range);
                        return;
                    }

                    mEditingList.add(entry);
                    getAdapter().notifyItemInserted(getAdapter().getItemCount() - 1);
                    list.post(() -> list.smoothScrollToPosition(getAdapter().getItemCount() - 1)
                    );
                    mSiteSettings.saveSettings();
                    AnalyticsUtils.trackWithSiteDetails(Stat.SITE_SETTINGS_ADDED_LIST_ITEM,
                            mSite);
                }
            });
            builder.setNegativeButton(R.string.cancel, null);
            final AlertDialog alertDialog = builder.create();
            int spacing = getResources().getDimensionPixelSize(R.dimen.dlp_padding_start);
            alertDialog.setView(input, spacing, spacing, spacing, 0);
            alertDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            alertDialog.getWindow().setSoftInputMode(LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            alertDialog.setOnDismissListener(
                    dialog -> alertDialog.getWindow().setSoftInputMode(LayoutParams.SOFT_INPUT_STATE_HIDDEN));
            alertDialog.show();
        });
        button.setOnLongClickListener(view1 -> {
            if (view1.isHapticFeedbackEnabled()) {
                view1.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }

            Toast.makeText(view1.getContext(), R.string.add, Toast.LENGTH_SHORT).show();
            return true;
        });
        ViewExtensionsKt.redirectContextClickToLongPressListener(button);

        return view;
    }

    /**
     * Verifies that a given string can correctly be interpreted as an IP address or an IP range.
     */
    private boolean isValidIpOrRange(String entry) {
        // empty strings are not valid
        if (TextUtils.isEmpty(entry)) {
            return false;
        }

        // remove whitespace
        entry = entry.replaceAll("\\s", "");

        // if entry is a range it will be formatted as two IP addresses separated by a '-'
        String[] ipStrings = entry.split("-");

        // entry is not well-formed if there are more than 2 ipStrings (a range) or no ipStrings
        if (ipStrings.length > 2 || ipStrings.length < 1) {
            return false;
        }

        // if any IP string is not a valid IP address then entry is not valid
        for (String ip : ipStrings) {
            if (!ValidationUtils.validateIPv4(ip)) {
                return false;
            }
        }

        return true;
    }

    public boolean shouldShowListPreference(DetailListPreference preference) {
        return preference != null && preference.getEntries() != null && preference.getEntries().length > 0;
    }

    private void setupJetpackSecurityScreen() {
        if (mJpSecuritySettings == null || !isAdded()) {
            return;
        }
        Dialog dialog = mJpSecuritySettings.getDialog();
        if (dialog != null) {
            setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
            addToolbarToJpSecuritySettings();
        }
    }

    private void setupSiteAcceleratorScreen() {
        if (mSiteAcceleratorSettings == null || !isAdded()) {
            return;
        }
        Dialog dialog = mSiteAcceleratorSettings.getDialog();
        if (dialog != null) {
            setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
            addToolbarToSiteAcceleratorSettings();
        }
    }

    private void setupJetpackMoreSettingsScreen() {
        if (mJetpackPerformanceMoreSettings == null || !isAdded()) {
            return;
        }
        Dialog dialog = mJetpackPerformanceMoreSettings.getDialog();
        if (dialog != null) {
            setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
            addToolbarToJetpackMoreSettings();
        }
    }

    private void setupNestedSiteAcceleratorScreen() {
        if (mSiteAcceleratorSettingsNested == null || !isAdded()) {
            return;
        }
        Dialog dialog = mSiteAcceleratorSettingsNested.getDialog();
        if (dialog != null) {
            setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
            addToolbarToSiteAcceleratorSettingsNested();
        }
    }

    private boolean setupMorePreferenceScreen() {
        if (mMorePreference == null || !isAdded()) {
            return false;
        }
        Dialog dialog = mMorePreference.getDialog();
        if (dialog != null) {
            setupPreferenceList(dialog.findViewById(android.R.id.list), getResources());
            addToolbarToMorePreference();
            return true;
        }
        return false;
    }

    private void hideAdminRequiredPreferences() {
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_general);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_discussion);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_writing, R.string.pref_key_site_category);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_writing, R.string.pref_key_site_format);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_writing, R.string.pref_key_site_related_posts);
    }

    private boolean isEmptyCategory(@StringRes int section) {
        PreferenceCategory pref = (PreferenceCategory) findPreference(getString(section));
        return (pref != null && pref.getPreferenceCount() == 0);
    }

    private void removeEmptyCategories() {
        if (isEmptyCategory(R.string.pref_key_site_general)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_general);
        }
        if (isEmptyCategory(R.string.pref_key_blogging)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_blogging);
        }
        if (isEmptyCategory(R.string.pref_key_homepage)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_homepage);
        }
        if (isEmptyCategory(R.string.pref_key_site_account)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_account);
        }
        if (isEmptyCategory(R.string.pref_key_site_editor)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_editor);
        }
        if (isEmptyCategory(R.string.pref_key_site_writing)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_writing);
        }
        if (isEmptyCategory(R.string.pref_key_site_quota)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_quota);
        }
        if (isEmptyCategory(R.string.pref_key_site_traffic)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_traffic);
        }
        if (isEmptyCategory(R.string.pref_key_jetpack_performance_settings)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                    R.string.pref_key_jetpack_performance_settings);
        }
        if (isEmptyCategory(R.string.pref_key_site_discussion)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                    R.string.pref_key_site_discussion);
        }
        if (isEmptyCategory(R.string.pref_key_jetpack_settings)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                    R.string.pref_key_jetpack_settings);
        }
        if (isEmptyCategory(R.string.pref_key_site_advanced)) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_advanced);
        }
    }

    private void removeNonSelfHostedPreferences() {
        // Hide username/password preferences for sites using application passwords
        if (mSite.isUsingSelfHostedRestApi()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_account);
        } else {
            mUsernamePref.setEnabled(true);
            mPasswordPref.setEnabled(true);
        }
        PreferenceGroup group = (PreferenceGroup) findPreference(getString(R.string.pref_key_site_general));
        if (group != null) {
            group.removeAll();
        }
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_writing);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_discussion);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_advanced);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_quota);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_jetpack_settings);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                R.string.pref_key_jetpack_performance_settings);
    }

    private void removeNonJetpackPreferences() {
        removePrivateOptionFromPrivacySetting();
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_advanced);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_account);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_general, R.string.pref_key_site_language);
        if (!mSite.hasDiskSpaceQuotaInformation()) {
            WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_quota);
        }
    }

    private void removeJetpackSiteAcceleratorSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_settings,
                R.string.pref_key_site_accelerator_settings);
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_and_speed_settings,
                R.string.pref_key_site_accelerator_settings_nested);
    }

    private void removeJetpackMediaSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_settings,
                R.string.pref_key_ad_free_video_hosting);
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_more_settings,
                R.string.pref_key_jetpack_performance_media_settings);
    }

    private void removeJetpackSearchSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_more_settings,
                R.string.pref_key_jetpack_search_settings);
    }

    private void removeMoreJetpackSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_jetpack_performance_settings,
                R.string.pref_key_jetpack_performance_more_settings);
    }

    private void removeBloggingRemindersSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_blogging, R.string.pref_key_blogging_reminders);
    }

    private void removeBloggingPromptsSettings() {
        WPPrefUtils.removePreference(this, R.string.pref_key_blogging, R.string.pref_key_blogging_prompts);
    }

    private void removeBloggingSection() {
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_blogging);
    }

    private void removePrivateOptionFromPrivacySetting() {
        if (mPrivacyPref == null) {
            return;
        }

        final CharSequence[] entries = mPrivacyPref.getEntries();
        mPrivacyPref.remove(ArrayUtils.indexOf(entries, getString(R.string.site_settings_privacy_private_summary)));
    }

    private void removeNonWPComPreferences() {
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_site_account);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen, R.string.pref_key_jetpack_settings);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                R.string.pref_key_jetpack_performance_media_settings);
        WPPrefUtils.removePreference(this, R.string.pref_key_site_screen,
                R.string.pref_key_jetpack_performance_settings);
    }

    private void removeEditorPreferences() {
        WPPrefUtils.removePreference(this, R.string.pref_key_site_editor,
                R.string.pref_key_gutenberg_default_for_new_posts);
    }

    private void removeCategoriesPreference() {
        WPPrefUtils.removePreference(this, R.string.pref_key_site_writing, R.string.pref_key_site_categories);
    }

    private Preference getChangePref(int id) {
        return WPPrefUtils.getPrefAndSetChangeListener(this, id, this);
    }

    private Preference getClickPref(int id) {
        return WPPrefUtils.getPrefAndSetClickListener(this, id, this);
    }

    private void exportSite() {
        if (mSite.isWPCom()) {
            final ProgressDialog progressDialog = ProgressDialog
                    .show(getActivity(), "", getActivity().getString(R.string.exporting_content_progress), true, true);
            WordPress.getRestClientUtils().exportContentAll(mSite.getSiteId(), response -> {
                if (isAdded()) {
                    AnalyticsUtils.trackWithSiteDetails(
                            Stat.SITE_SETTINGS_EXPORT_SITE_RESPONSE_OK, mSite);
                    dismissProgressDialog(progressDialog);
                    WPSnackbar.make(getView(), R.string.export_email_sent, Snackbar.LENGTH_LONG).show();
                }
            }, error -> {
                if (isAdded()) {
                    HashMap<String, Object> errorProperty = new HashMap<>();
                    errorProperty.put(ANALYTICS_ERROR_PROPERTY_KEY, error.getMessage());
                    AnalyticsUtils.trackWithSiteDetails(
                            Stat.SITE_SETTINGS_EXPORT_SITE_RESPONSE_ERROR,
                            mSite, errorProperty);
                    dismissProgressDialog(progressDialog);
                }
            });
        }
    }

    private void deleteSite() {
        if (mSite.isWPCom()) {
            mDeleteSiteProgressDialog =
                    ProgressDialog.show(getActivity(), "", getString(R.string.delete_site_progress), true, false);
            AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_REQUESTED, mSite);
            mDispatcher.dispatch(SiteActionBuilder.newDeleteSiteAction(mSite));
        }
    }

    public void handleSiteDeleted() {
        AnalyticsUtils.trackWithSiteDetails(AnalyticsTracker.Stat
                .SITE_SETTINGS_DELETE_SITE_RESPONSE_OK, mSite);
        dismissProgressDialog(mDeleteSiteProgressDialog);
        mDeleteSiteProgressDialog = null;
        mSite = null;
    }

    public void handleDeleteSiteError(DeleteSiteError error) {
        AppLog.e(AppLog.T.SETTINGS, "SiteDeleted error: " + error.type);

        HashMap<String, Object> errorProperty = new HashMap<>();
        errorProperty.put(ANALYTICS_ERROR_PROPERTY_KEY, error.message);
        AnalyticsUtils.trackWithSiteDetails(
                AnalyticsTracker.Stat.SITE_SETTINGS_DELETE_SITE_RESPONSE_ERROR, mSite,
                errorProperty);
        dismissProgressDialog(mDeleteSiteProgressDialog);
        mDeleteSiteProgressDialog = null;

        showDeleteSiteErrorDialog();
    }

    private void showDeleteSiteErrorDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(getActivity());
        builder.setTitle(R.string.error_deleting_site);
        builder.setMessage(R.string.error_deleting_site_summary);
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss());
        builder.setPositiveButton(R.string.contact_support,
                (dialog, which) -> mZendeskHelper.createNewTicket(getActivity(), Origin.DELETE_SITE, mSite));
        builder.show();
    }

    private MultiSelectRecyclerViewAdapter getAdapter() {
        if (mAdapter == null) {
            mAdapter = new MultiSelectRecyclerViewAdapter(mEditingList);
        }

        return mAdapter;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSiteChanged(OnSiteChanged event) {
        if (!event.isError() && mSite != null) {
            mSite = mSiteStore.getSiteByLocalId(mSite.getId());
            updateHomepageSummary();
        }
    }

    // Changing "Use Block Editor" decides whether "Use the new editor" is available, so refresh it as soon as
    // the store applies the change instead of waiting on the settings save round-trip.
    @SuppressWarnings("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSiteEditorsChanged(OnSiteEditorsChanged event) {
        if (!event.isError() && mSite != null && event.site.getId() == mSite.getId()) {
            mSite = mSiteStore.getSiteByLocalId(mSite.getId());
            refreshGutenbergKitToggleAvailability();
        }
    }

    // Using an interface callback, cause this SiteSettingsFragment is a extending deprecated PreferenceFragment.  So,
    // can't use neither setTargetFragment nor onActivityResult before re-writing this!
    @Override
    public void onSelectTimezone(@NonNull String timezone) {
        mSiteSettings.setTimezone(timezone);
        onPreferenceChange(mTimezonePref, timezone);
    }

    private final class ActionModeCallback implements ActionMode.Callback {
        @Override
        public boolean onActionItemClicked(@NonNull ActionMode mode, @NonNull MenuItem item) {
            int itemId = item.getItemId();
            if (itemId == R.id.menu_delete) {
                SparseBooleanArray checkedItems = getAdapter().getItemsSelected();

                HashMap<String, Object> properties = new HashMap<>();
                properties.put("num_items_deleted", checkedItems.size());
                AnalyticsUtils.trackWithSiteDetails(
                        AnalyticsTracker.Stat.SITE_SETTINGS_DELETED_LIST_ITEMS,
                        mSite, properties);

                for (int i = checkedItems.size() - 1; i >= 0; i--) {
                    final int index = checkedItems.keyAt(i);

                    if (checkedItems.get(index)) {
                        mEditingList.remove(index);
                    }
                }

                mSiteSettings.saveSettings();
                mActionMode.finish();
                return true;
            } else if (itemId == R.id.menu_select_all) {
                for (int i = 0; i < getAdapter().getItemCount(); i++) {
                    getAdapter().setItemSelected(i);
                }

                mActionMode.invalidate();
                return true;
            } else {
                return false;
            }
        }

        @Override
        public boolean onCreateActionMode(@NonNull ActionMode mode, @NonNull Menu menu) {
            mActionMode = mode;
            MenuInflater inflater = mode.getMenuInflater();
            inflater.inflate(R.menu.list_editor, menu);

            // we cant use support version of action mode, since we start it on view
            // because of this we need to apply icon tint manually (it's supported only from api 26+)
            MenuItem selectAll = menu.findItem(R.id.menu_select_all);
            MenuItem delete = menu.findItem(R.id.menu_delete);
            MenuItemCompat.setIconTintList(selectAll,
                    ContextExtensionsKt.getColorStateListFromAttribute(getActivity(), R.attr.wpColorActionModeIcon));
            MenuItemCompat.setIconTintList(delete,
                    ContextExtensionsKt.getColorStateListFromAttribute(getActivity(), R.attr.wpColorActionModeIcon));

            return true;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            getAdapter().removeItemsSelected();
            mActionMode = null;
        }

        @Override
        public boolean onPrepareActionMode(@NonNull ActionMode mode, @NonNull Menu menu) {
            mode.setTitle(getString(
                    R.string.site_settings_list_editor_action_mode_title,
                    getAdapter().getItemsSelected().size())
            );
            return true;
        }

        @SuppressWarnings("unused")
        @Subscribe(threadMode = ThreadMode.MAIN)
        public void onSiteChanged(OnSiteChanged event) {
            if (!event.isError()) {
                mSite = mSiteStore.getSiteByLocalId(mSite.getId());
            }
        }
    }

    /**
     * Show Disconnect button for development purposes. Only available in debug builds on Jetpack sites.
     */
    private boolean shouldShowDisconnect() {
        return BuildConfig.DEBUG && mSite.isJetpackConnected() && mSite.isUsingWpComRestApi();
    }
}
