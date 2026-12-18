package org.wordpress.android.ui.accounts;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.core.view.WindowCompat;
import androidx.annotation.Nullable;
import androidx.browser.auth.AuthTabIntent;
import androidx.browser.auth.AuthTabIntent.AuthResult;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.wordpress.android.R;
import org.wordpress.android.analytics.AnalyticsTracker;
import org.wordpress.android.fluxc.Dispatcher;
import org.wordpress.android.fluxc.action.AccountAction;
import org.wordpress.android.fluxc.generated.AccountActionBuilder;
import org.wordpress.android.fluxc.generated.SiteActionBuilder;
import org.wordpress.android.fluxc.model.SiteModel;
import org.wordpress.android.fluxc.store.AccountStore;
import org.wordpress.android.fluxc.store.AccountStore.OnAccountChanged;
import org.wordpress.android.fluxc.store.SiteStore;
import org.wordpress.android.fluxc.store.SiteStore.OnSiteChanged;
import org.wordpress.android.util.SiteUtils;
import org.wordpress.android.ui.accounts.login.AuthTab;
import org.wordpress.android.ui.accounts.login.LoginBrowserTracker;
import org.wordpress.android.ui.accounts.login.LoginAnalyticsTracker;
import org.wordpress.android.ui.accounts.login.applicationpassword.LoginSiteApplicationPasswordFragment;
import org.wordpress.android.support.SupportRouting;
import org.wordpress.android.support.ZendeskExtraTags;
import org.wordpress.android.ui.ActivityLauncher;
import org.wordpress.android.ui.accounts.HelpActivity.Origin;
import org.wordpress.android.ui.accounts.UnifiedLoginTracker.Flow;
import org.wordpress.android.ui.accounts.UnifiedLoginTracker.Step;
import org.wordpress.android.ui.accounts.login.LoginPrologueRevampedFragment;
import org.wordpress.android.ui.accounts.login.OAuthCallbackStatus;
import org.wordpress.android.ui.accounts.login.WPcomLoginHelper;
import org.wordpress.android.ui.accounts.login.WPcomLoginSessionExpiredException;
import org.wordpress.android.ui.accounts.login.WPcomLoginStateMismatchException;
import org.wordpress.android.ui.main.BaseAppCompatActivity;
import org.wordpress.android.ui.main.ChooseSiteActivity;
import org.wordpress.android.ui.notifications.services.NotificationsUpdateServiceStarter;
import org.wordpress.android.ui.prefs.AppPrefs;
import org.wordpress.android.ui.reader.repository.ReaderTagsAndSitesUpdater;
import org.wordpress.android.ui.reader.repository.UpdateTask;
import org.wordpress.android.util.AppLog;
import org.wordpress.android.util.AppLog.T;
import org.wordpress.android.util.ToastUtils;
import org.wordpress.android.util.ToastUtils.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class LoginActivity extends BaseAppCompatActivity {
    public static final String ARG_JETPACK_CONNECT_SOURCE = "ARG_JETPACK_CONNECT_SOURCE";

    private static final String KEY_UNIFIED_TRACKER_SOURCE = "KEY_UNIFIED_TRACKER_SOURCE";
    private static final String KEY_UNIFIED_TRACKER_FLOW = "KEY_UNIFIED_TRACKER_FLOW";
    private static final String KEY_IS_WAITING_FOR_SITES = "KEY_IS_WAITING_FOR_SITES";
    private static final String KEY_OLD_SITES_IDS = "KEY_OLD_SITES_IDS";
    private static final String KEY_SHARE_FLOW_LOGIN_LAUNCHED = "KEY_SHARE_FLOW_LOGIN_LAUNCHED";
    private static final String KEY_FETCHING_PRIMARY_SITE = "KEY_FETCHING_PRIMARY_SITE";
    private static final String KEY_WPCOM_OAUTH_TAB_LAUNCHED = "KEY_WPCOM_OAUTH_TAB_LAUNCHED";
    private static final String KEY_WPCOM_OAUTH_TAB_SHOWN = "KEY_WPCOM_OAUTH_TAB_SHOWN";

    private int mFragmentContainerId;
    private View mLoadingOverlay;

    /**
     * Check if there's a pending share flow. Used by
     * ApplicationPasswordLoginActivity to determine whether to
     * navigate to main activity or just finish.
     */
    public static boolean consumeShareFlowPending() {
        return AppPrefs.consumeShareFlowPending();
    }

    private LoginFlow mLoginFlow;
    @Inject protected WPcomLoginHelper mLoginHelper;

    @Inject protected LoginAnalyticsTracker mLoginAnalyticsTracker;
    @Inject UnifiedLoginTracker mUnifiedLoginTracker;
    @Inject ReaderTagsAndSitesUpdater mReaderTagsAndSitesUpdater;
    @Inject protected SiteStore mSiteStore;
    @Inject protected AccountStore mAccountStore;
    @Inject protected Dispatcher mDispatcher;

    // Flag to track when we're waiting for account/sites to load after OAuth login
    private boolean mIsWaitingForSitesToLoad = false;
    // Flag to track that the user actually launched a login during share flow
    private boolean mShareFlowLoginLaunched = false;
    // Flag to track when the in-flight site fetch targets the user's primary blog (via /me),
    // so a failure can fall back to fetching the full site list. Assumes no other code path
    // dispatches a site fetch during the post-OAuth login window — OnSiteChanged has no
    // causeOfChange, so a spurious event here would be mistaken for our primary-site result.
    private boolean mFetchingPrimarySite = false;
    private ArrayList<Integer> mOldSitesIdsForLoginUpdate;
    // Flags for the WordPress.com OAuth Custom Tab when it is the flow's initial screen. The tab
    // is launched from onCreate and this activity has no UI of its own behind it, so when the user
    // comes back without completing the login there is nothing left to show. These let us tell
    // that case apart from the first resume (which happens before the tab is on top) and finish
    // instead of showing a blank screen. Both are cleared once a callback arrives, so an
    // in-flight login is never mistaken for a cancellation. See CMM-2503.
    private boolean mWpcomOAuthTabLaunched = false;
    private boolean mWpcomOAuthTabShown = false;
    // Access token as it was when this instance was created. A login that completed in a different
    // activity instance - e.g. the user moved the page to the browser's own task with "Open in
    // browser" - must not be reported back to the caller as a cancellation. Deliberately not
    // persisted: a recreated instance re-reads the current token, and putting a token in the saved
    // state bundle would write it to disk.
    @Nullable private String mAccessTokenAtStart;
    // The WordPress.com page opens in an Auth Tab when the browser supports it, which returns the
    // OAuth callback here as an activity result
    private final ActivityResultLauncher<Intent> mAuthTabLauncher =
            AuthTabIntent.registerActivityResultLauncher(this, this::onAuthTabResult);

    @Inject SupportRouting mSupportRouting;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Enable edge-to-edge display
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        mAccessTokenAtStart = mAccountStore.getAccessToken();

        // Attempt Login if this activity was created in response to a user confirming login
        String dataString = getIntent().getDataString();
        if (mLoginHelper.hasOAuthCallback(dataString)) {
            getIntent().setData(null);
            setContentView(R.layout.login_loading);
            mLoginHelper.tryLoginWithDataString(
                    dataString,
                    () -> loggedInAndFinish(new ArrayList<>(), true),
                    error -> showLoginError(error)
            );
            return;
        } else {
            // Not an OAuth callback - clear any pending login flow
            AppPrefs.setPendingLoginFlow(null);
        }

        // Start preloading the WordPress.com login page if needed – this avoids visual hitches
        // when displaying that screen
        mLoginHelper.bindCustomTabsService(this);

        // go no further if the user is already logged in and this is the login screen shown at startup
        LoginFlow loginFlow = getLoginFlow();
        if ((mLoginHelper.isLoggedIn()) && (loginFlow == LoginFlow.PROLOGUE)) {
            // Show loading UI while we fetch account and sites in the background
            setContentView(R.layout.login_loading);
            this.loggedInAndFinish(new ArrayList<Integer>(), true);
            return;
        }

        LoginFlowThemeHelper.injectMissingCustomAttributes(getTheme());

        ViewGroup.LayoutParams matchParent = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );

        FrameLayout rootContainer = new FrameLayout(this);
        rootContainer.setLayoutParams(matchParent);

        FrameLayout fragmentContainer = new FrameLayout(this);
        mFragmentContainerId = R.id.fragment_container;
        fragmentContainer.setId(mFragmentContainerId);
        fragmentContainer.setFitsSystemWindows(false);
        fragmentContainer.setLayoutParams(matchParent);
        rootContainer.addView(fragmentContainer);

        mLoadingOverlay = LayoutInflater.from(this)
                .inflate(R.layout.login_loading, rootContainer, false);
        mLoadingOverlay.setVisibility(View.GONE);
        rootContainer.addView(mLoadingOverlay);

        setContentView(rootContainer);

        if (savedInstanceState == null) {
            mLoginAnalyticsTracker.trackLoginAccessed();

            mUnifiedLoginTracker.setSource(loginFlow.getAnalyticsSource());

            switch (loginFlow.getInitialScreen()) {
                case PROLOGUE:
                    showFragment(new LoginPrologueRevampedFragment(), LoginPrologueRevampedFragment.TAG);
                    break;
                case WPCOM_OAUTH:
                    // This flow has no UI of its own: the WordPress.com page opens in a Custom
                    // Tab on top of an empty activity. Flag it so we can finish when the user
                    // comes back without logging in, rather than showing them a blank screen.
                    // Flows that open the same page from a fragment (the prologue, the site
                    // address form) are not flagged: they have a screen to come back to.
                    mWpcomOAuthTabLaunched = true;
                    showWPcomLoginScreen(this);
                    break;
                case SELF_HOSTED:
                    showFragment(
                            new LoginSiteApplicationPasswordFragment(),
                            LoginSiteApplicationPasswordFragment.TAG
                    );
                    break;
            }
        } else {
            String source = savedInstanceState.getString(KEY_UNIFIED_TRACKER_SOURCE);
            if (source != null) {
                mUnifiedLoginTracker.setSource(source);
            }
            mUnifiedLoginTracker.setFlow(savedInstanceState.getString(KEY_UNIFIED_TRACKER_FLOW));
            mIsWaitingForSitesToLoad = savedInstanceState.getBoolean(KEY_IS_WAITING_FOR_SITES);
            mShareFlowLoginLaunched = savedInstanceState.getBoolean(KEY_SHARE_FLOW_LOGIN_LAUNCHED);
            mFetchingPrimarySite = savedInstanceState.getBoolean(KEY_FETCHING_PRIMARY_SITE);
            mOldSitesIdsForLoginUpdate = savedInstanceState.getIntegerArrayList(KEY_OLD_SITES_IDS);
            mWpcomOAuthTabLaunched = savedInstanceState.getBoolean(KEY_WPCOM_OAUTH_TAB_LAUNCHED);
            mWpcomOAuthTabShown = savedInstanceState.getBoolean(KEY_WPCOM_OAUTH_TAB_SHOWN);
        }

        // If we're waiting for sites (e.g. after config change during post-OAuth fetch),
        // show the loading overlay instead of the fragment container
        if (mIsWaitingForSitesToLoad) {
            showLoadingOverlay();
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_UNIFIED_TRACKER_SOURCE, mUnifiedLoginTracker.getSource().getValue());
        Flow flow = mUnifiedLoginTracker.getFlow();
        if (flow != null) {
            outState.putString(KEY_UNIFIED_TRACKER_FLOW, flow.getValue());
        }
        outState.putBoolean(KEY_IS_WAITING_FOR_SITES, mIsWaitingForSitesToLoad);
        outState.putBoolean(KEY_SHARE_FLOW_LOGIN_LAUNCHED, mShareFlowLoginLaunched);
        outState.putBoolean(KEY_FETCHING_PRIMARY_SITE, mFetchingPrimarySite);
        outState.putIntegerArrayList(KEY_OLD_SITES_IDS, mOldSitesIdsForLoginUpdate);
        outState.putBoolean(KEY_WPCOM_OAUTH_TAB_LAUNCHED, mWpcomOAuthTabLaunched);
        outState.putBoolean(KEY_WPCOM_OAUTH_TAB_SHOWN, mWpcomOAuthTabShown);
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        handleNewIntent(intent);
    }

    private void onAuthTabResult(@NonNull AuthResult result) {
        if (result.resultCode == AuthTabIntent.RESULT_OK && result.resultUri != null) {
            // Keep the original extras: they carry the login flow, and a recreated instance has
            // already cleared the pending flow saved in AppPrefs
            Intent intent = new Intent(getIntent()).setAction(Intent.ACTION_VIEW).setData(result.resultUri);
            handleNewIntent(intent);
        }
        // Still set means no login is under way (the tab was cancelled, or returned an error or a
        // callback we ignored). The no-UI flow has nothing to show, and onResume only notices if
        // the tab stopped this activity first, so finish here.
        if (mWpcomOAuthTabLaunched) {
            mWpcomOAuthTabLaunched = false;
            mWpcomOAuthTabShown = false;
            setResult(hasNewAccessToken() ? Activity.RESULT_OK : Activity.RESULT_CANCELED);
            finish();
        }
    }

    private void handleNewIntent(@NonNull Intent intent) {
        // A callback for a login this app didn't start (a stray or forged link, or a repeat of
        // one already used) must not disturb this screen: a login in progress here can still
        // complete. Ignore it before it replaces the intent, the flow, the flags or the UI. An
        // expired login the app did start goes on, so the user is told to try again.
        String dataString = intent.getDataString();
        boolean isOAuthCallback = mLoginHelper.hasOAuthCallback(dataString);
        if (isOAuthCallback && mLoginHelper.checkCallback(dataString) == OAuthCallbackStatus.UNKNOWN) {
            AppLog.w(T.MAIN, "Ignoring a WordPress.com login callback this app didn't start");
            return;
        }

        setIntent(intent);
        mLoginFlow = null;

        // Handle OAuth callback when activity is reused (singleTop)
        if (isOAuthCallback) {
            // The login is under way, so this is no longer an abandoned tab. Clearing the flags
            // here is also what survives a recreation during the post-OAuth account/site fetch
            // (rotation, a theme change, "don't keep activities"): they are persisted, so the
            // rebuilt activity starts out knowing the callback already arrived.
            mWpcomOAuthTabLaunched = false;
            mWpcomOAuthTabShown = false;
            intent.setData(null);
            if (mLoadingOverlay != null) {
                showLoadingOverlay();
            } else {
                setContentView(R.layout.login_loading);
            }
            mLoginHelper.tryLoginWithDataString(
                    dataString,
                    () -> loggedInAndFinish(new ArrayList<>(), true),
                    error -> showLoginError(error)
            );
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mDispatcher.register(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        mDispatcher.unregister(this);
        if (mWpcomOAuthTabLaunched) {
            // The Custom Tab (or the external browser) is now on top of us, so the next resume
            // means the user came back from it
            mWpcomOAuthTabShown = true;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mLoginHelper.dispose();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Check if self-hosted login completed while in share flow
        // ApplicationPasswordLoginActivity finishes back here after successful login
        if (getLoginFlow() == LoginFlow.SHARE_INTENT
                && mShareFlowLoginLaunched
                && mSiteStore.hasSite()) {
            setResult(Activity.RESULT_OK);
            finish();
            return;
        }

        // The user came back from the WordPress.com Custom Tab and no OAuth callback reached this
        // instance. This activity shows nothing in that flow, so finish either way rather than
        // leaving the user on a blank screen. A token that appeared meanwhile means the login
        // completed in another instance - e.g. the user moved the page to the browser's own task
        // with "Open in browser" - and the caller is owed that success. See CMM-2503.
        if (mWpcomOAuthTabShown) {
            mWpcomOAuthTabLaunched = false;
            mWpcomOAuthTabShown = false;
            setResult(hasNewAccessToken() ? Activity.RESULT_OK : Activity.RESULT_CANCELED);
            finish();
        }
    }

    /**
     * True when a WordPress.com access token appeared since this instance was created, i.e. the
     * login completed somewhere other than this activity.
     */
    private boolean hasNewAccessToken() {
        String token = mAccountStore.getAccessToken();
        return token != null && !token.isEmpty() && !token.equals(mAccessTokenAtStart);
    }

    @SuppressWarnings("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onAccountChanged(OnAccountChanged event) {
        if (mIsWaitingForSitesToLoad && mAccountStore.hasAccessToken()) {
            if (event.isError()) {
                AppLog.e(T.MAIN, "Account fetch failed: " + event.error.type + " - " + event.error.message);
                String errMsg = this.getString(R.string.error_fetching_account, event.error.message);
                ToastUtils.showToast(this, errMsg, Duration.LONG);
            } else if (event.causeOfChange == AccountAction.FETCH_ACCOUNT) {
                // Account fetched. To avoid the slow full /me/sites fetch for users with many
                // sites, fetch only the primary blog returned by /me. Fall back to the full list
                // if there's no primary blog or the targeted fetch fails (see onSiteChanged).
                long primarySiteId = mAccountStore.getAccount().getPrimarySiteId();
                if (primarySiteId > 0) {
                    AppLog.i(T.MAIN, "Account fetched, fetching primary site " + primarySiteId);
                    dispatchFetchPrimarySite(primarySiteId);
                } else {
                    AppLog.i(T.MAIN, "Account fetched with no primary site, fetching all sites");
                    dispatchFetchAllSites();
                }
            }
        }
    }

    @SuppressWarnings("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSiteChanged(OnSiteChanged event) {
        if (!mIsWaitingForSitesToLoad) {
            return;
        }
        if (mFetchingPrimarySite) {
            mFetchingPrimarySite = false;
            if (event.isError()) {
                AppLog.w(T.MAIN, "Primary site fetch failed: " + event.error.type
                        + ", falling back to fetching all sites");
                dispatchFetchAllSites();
                return;
            }
            AppLog.i(T.MAIN, "Primary site fetched, proceeding to main activity");
            // Kick off a background fetch of the remaining sites so the user can move on without
            // waiting. SiteStore will populate independently; LoginActivity ignores the result
            // because finishLoginAfterSitesLoaded() clears mIsWaitingForSitesToLoad below.
            dispatchFetchAllSites();
        } else {
            if (event.isError()) {
                AppLog.e(T.MAIN, "Site fetch failed: " + event.error.type);
            }
            AppLog.i(T.MAIN, "Sites loaded, proceeding to main activity");
        }
        finishLoginAfterSitesLoaded();
    }

    private void dispatchFetchPrimarySite(long primarySiteId) {
        mFetchingPrimarySite = true;
        SiteModel primarySite = new SiteModel();
        primarySite.setSiteId(primarySiteId);
        primarySite.setIsWPCom(true);
        primarySite.setOrigin(SiteModel.ORIGIN_WPCOM_REST);
        mDispatcher.dispatch(SiteActionBuilder.newFetchSiteAction(primarySite));
    }

    private void dispatchFetchAllSites() {
        mDispatcher.dispatch(SiteActionBuilder.newFetchSitesAction(SiteUtils.getFetchSitesPayload()));
    }

    private void finishLoginAfterSitesLoaded() {
        mIsWaitingForSitesToLoad = false;
        ArrayList<Integer> oldSitesIds = mOldSitesIdsForLoginUpdate != null
                ? mOldSitesIdsForLoginUpdate
                : new ArrayList<>();
        mOldSitesIdsForLoginUpdate = null;
        loggedInAndFinish(oldSitesIds, false);
    }

    /**
     * Navigates to the main activity and finishes the login flow.
     * This is the common exit point for successful logins.
     */
    private void navigateToMainActivityOrFinish() {
        startPostLoginServices();

        LoginFlow.CompletionBehavior behavior = getLoginFlow().getCompletionBehavior();
        if (behavior == LoginFlow.CompletionBehavior.MAIN_ACTIVITY) {
            // Select the primary site after WP.com login
            ActivityLauncher.showMainActivity(this, true);
        }
        // For FINISH and FINISH_WITH_SITE, just finish and let the caller handle navigation
        setResult(Activity.RESULT_OK);
        finish();
    }

    private void showPrologueScreen() {
        LoginFlowThemeHelper.injectMissingCustomAttributes(getTheme());
        FrameLayout fragmentContainer = new FrameLayout(this);
        mFragmentContainerId = R.id.fragment_container;
        fragmentContainer.setId(mFragmentContainerId);
        fragmentContainer.setFitsSystemWindows(false);
        fragmentContainer.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        setContentView(fragmentContainer);
        showFragment(
                new LoginPrologueRevampedFragment(),
                LoginPrologueRevampedFragment.TAG
        );
    }

    private void showLoadingOverlay() {
        if (mLoadingOverlay != null) {
            mLoadingOverlay.setVisibility(View.VISIBLE);
        }
        View fragmentContainer = findViewById(mFragmentContainerId);
        if (fragmentContainer != null) {
            fragmentContainer.setVisibility(View.GONE);
        }
    }

    private void showLoginError(@NonNull Exception error) {
        AppLog.e(T.MAIN, "OAuth login failed", error);

        View progressBar = findViewById(R.id.progress_bar);
        View loadingText = findViewById(R.id.loading_text);
        TextView errorText = findViewById(R.id.error_text);
        View retryButton = findViewById(R.id.retry_button);

        if (progressBar != null) progressBar.setVisibility(View.GONE);
        if (loadingText != null) loadingText.setVisibility(View.GONE);

        if (errorText != null) {
            // A callback for a login the app no longer recognizes - replaced too long ago, already
            // used, or not started here - is, for a real user, a stale login: ask them to start again.
            boolean isStaleLogin = error instanceof WPcomLoginSessionExpiredException
                    || error instanceof WPcomLoginStateMismatchException;
            errorText.setText(getString(isStaleLogin
                    ? R.string.login_session_expired
                    : R.string.error_generic_network));
            errorText.setVisibility(View.VISIBLE);
        }

        if (retryButton != null) {
            retryButton.setVisibility(View.VISIBLE);
            retryButton.setOnClickListener(v -> showPrologueScreen());
        }
    }

    private void showFragment(@NonNull Fragment fragment, @NonNull String tag) {
        FragmentTransaction fragmentTransaction = getSupportFragmentManager().beginTransaction();
        fragmentTransaction.replace(mFragmentContainerId, fragment, tag);
        fragmentTransaction.commit();
    }

    private void slideInFragment(@NonNull Fragment fragment, boolean shouldAddToBackStack, @NonNull String tag) {
        FragmentTransaction fragmentTransaction = getSupportFragmentManager().beginTransaction();
        fragmentTransaction.setCustomAnimations(R.anim.activity_slide_in_from_right, R.anim.activity_slide_out_to_left,
                R.anim.activity_slide_in_from_left, R.anim.activity_slide_out_to_right);
        fragmentTransaction.replace(mFragmentContainerId, fragment, tag);
        if (shouldAddToBackStack) {
            fragmentTransaction.addToBackStack(null);
        }
        fragmentTransaction.commitAllowingStateLoss();
    }

    public LoginFlow getLoginFlow() {
        if (mLoginFlow != null) {
            // returned the cached value
            return mLoginFlow;
        }

        // compute and cache the Login flow
        mLoginFlow = LoginFlow.fromIntent(getIntent());

        // If the flow is PROLOGUE (default) but we have a pending flow from an OAuth callback,
        // use that instead
        String pendingFlowName = AppPrefs.getPendingLoginFlow();
        if (mLoginFlow == LoginFlow.PROLOGUE
                && pendingFlowName != null) {
            try {
                mLoginFlow = LoginFlow.valueOf(pendingFlowName);
            } catch (IllegalArgumentException ignored) {
                // Invalid value, stick with PROLOGUE
            }
            AppPrefs.setPendingLoginFlow(null);
        }

        return mLoginFlow;
    }

    private void loggedInAndFinish(ArrayList<Integer> oldSitesIds, boolean doLoginUpdate) {
        // If doLoginUpdate is true, we need to fetch account and sites before navigating.
        // This happens after WordPress.com OAuth login where we only have the token.
        if (doLoginUpdate) {
            AppLog.i(T.MAIN, "Fetching account and sites before proceeding");
            mIsWaitingForSitesToLoad = true;
            mOldSitesIdsForLoginUpdate = oldSitesIds;
            mDispatcher.dispatch(AccountActionBuilder.newFetchAccountAction());
            return; // Wait for onAccountChanged -> onSiteChanged before navigating
        }

        LoginFlow.CompletionBehavior behavior = getLoginFlow().getCompletionBehavior();
        switch (behavior) {
            case FINISH_WITH_SITE:
                // Handle self-hosted site login - find the newly added site and return its ID
                finishWithNewlyAddedSiteId(oldSitesIds);
                break;
            case MAIN_ACTIVITY:
            case FINISH:
            default:
                // For all other modes, use the common navigation logic
                navigateToMainActivityOrFinish();
                break;
        }
    }

    /**
     * Finds the newly added self-hosted site and finishes with its ID in the result intent.
     */
    private void finishWithNewlyAddedSiteId(ArrayList<Integer> oldSitesIds) {
        ArrayList<Integer> newSitesIds = new ArrayList<>();
        for (SiteModel site : mSiteStore.getSites()) {
            newSitesIds.add(site.getId());
        }
        newSitesIds.removeAll(oldSitesIds);

        if (!newSitesIds.isEmpty()) {
            Intent intent = new Intent();
            intent.putExtra(ChooseSiteActivity.KEY_SITE_LOCAL_ID, newSitesIds.get(0));
            setResult(Activity.RESULT_OK, intent);
        } else {
            AppLog.e(T.MAIN, "Couldn't detect newly added self-hosted site. "
                             + "Expected at least 1 site ID but was 0.");
            ToastUtils.showToast(this, R.string.site_picker_failed_selecting_added_site);
            setResult(Activity.RESULT_OK);
        }
        finish();
    }

    public void showWPcomLoginScreen(@NonNull Context context) {
        AnalyticsTracker.track(AnalyticsTracker.Stat.LOGIN_WPCOM_WEBVIEW);
        mUnifiedLoginTracker.setFlowAndStep(Flow.WORDPRESS_COM_WEB, Step.WPCOM_WEB_START);

        // Save the current login flow so it survives the OAuth
        // callback (which creates a new activity instance)
        AppPrefs.setPendingLoginFlow(getLoginFlow().name());

        Uri loginUri = mLoginHelper.startLogin();
        if (AuthTab.launch(this, mAuthTabLauncher, loginUri, mLoginHelper.getRedirectScheme())) {
            LoginBrowserTracker.track(LoginBrowserTracker.Flow.WPCOM, LoginBrowserTracker.Method.AUTH_TAB);
            return;
        }

        CustomTabsIntent intent = getCustomTabsIntent();
        try {
            intent.launchUrl(this, loginUri);
            LoginBrowserTracker.track(LoginBrowserTracker.Flow.WPCOM, LoginBrowserTracker.Method.CUSTOM_TAB);
        } catch (ActivityNotFoundException e) {
            AppLog.e(AppLog.T.UTILS, "No activity available to open the login uri", e);
            ActivityLauncher.openUrlExternal(this, loginUri.toString());
            // openUrlExternal sends the same ACTION_VIEW intent, so it fails the same way and only
            // shows a toast. Nothing will ever cover this activity, so onStop never runs and the
            // no-UI OAuth flow would be stranded on the empty screen - finish instead.
            if (mWpcomOAuthTabLaunched) {
                setResult(Activity.RESULT_CANCELED);
                finish();
            }
        } catch (SecurityException e) {
            AppLog.e(AppLog.T.UTILS, "Error opening login uri in CustomTabsIntent, attempting external browser", e);
            LoginBrowserTracker.track(LoginBrowserTracker.Flow.WPCOM, LoginBrowserTracker.Method.EXTERNAL_BROWSER);
            ActivityLauncher.openUrlExternal(this, loginUri.toString());
        }
    }

    @NonNull private CustomTabsIntent getCustomTabsIntent() {
        return new CustomTabsIntent.Builder()
                .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                .setStartAnimations(this, R.anim.activity_slide_in_from_right, R.anim.activity_slide_out_to_left)
                .setExitAnimations(this, R.anim.activity_slide_in_from_left, R.anim.activity_slide_out_to_right)
                .setUrlBarHidingEnabled(true)
                .setInstantAppsEnabled(false)
                .setShowTitle(false)
                .build();
    }

    public void loginViaSiteAddress() {
        // Track if we're in a share flow so ApplicationPasswordLoginActivity knows to just finish
        if (getLoginFlow() == LoginFlow.SHARE_INTENT) {
            AppPrefs.setShareFlowPending(true);
            mShareFlowLoginLaunched = true;
        }
        slideInFragment(new LoginSiteApplicationPasswordFragment(), true, LoginSiteApplicationPasswordFragment.TAG);
    }

    private void viewHelp(Origin origin) {
        List<String> extraSupportTags = getLoginFlow() == LoginFlow.JETPACK_STATS ? Collections
                .singletonList(ZendeskExtraTags.connectingJetpack) : null;
        ActivityLauncher.viewHelp(this, origin, null, extraSupportTags, mSupportRouting);
    }

    public void helpSiteAddress() {
        viewHelp(Origin.LOGIN_SITE_ADDRESS);
    }

    public void startPostLoginServices() {
        // Get reader tags so they're available as soon as the Reader is accessed - done for
        // both wp.com and self-hosted (self-hosted = "logged out" reader) - note that this
        // uses the application context since the activity is finished immediately below
        mReaderTagsAndSitesUpdater.update(EnumSet.of(UpdateTask.TAGS));

        // Start Notification service
        NotificationsUpdateServiceStarter.startService(getApplicationContext());
    }
}
