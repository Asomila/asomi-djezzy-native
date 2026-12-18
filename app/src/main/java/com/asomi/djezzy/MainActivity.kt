package com.asomi.djezzy

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private enum class AppTab { HOME, ACCOUNTS, SETTINGS, ABOUT }

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var storage: StorageManager
    private val djezzyApi = DjezzyApiClient()
    private val workerApi = WorkerApiClient()
    private lateinit var island: DynamicIslandController

    private var currentConfig: AppConfig = AppConfig()
    private var currentTab: AppTab = AppTab.HOME
    private var isAddingAccount: Boolean = false
    private var aboutOpenedFromSettings: Boolean = false
    private var pendingOtpPhone07: String = ""
    private var otpResendTimer: CountDownTimer? = null
    private var canResendOtp: Boolean = true
    private var isBusy: Boolean = false
    @Volatile
    private var isFetchingConfig: Boolean = false
    private var mgmJob: Job? = null
    private var splashDone: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val countdownRunnable = object : Runnable {
        override fun run() {
            updateCountdownDisplays()
            mainHandler.postDelayed(this, 1000L)
        }
    }

    // Shell / Overlays
    private lateinit var splashOverlay: View
    private lateinit var splashLogoWrap: View
    private lateinit var islandHost: View
    private lateinit var btnTopBack: View
    private lateinit var ivHeaderLogo: View
    private lateinit var tvTopBarTitle: TextView
    private lateinit var mainScroll: ScrollView
    private lateinit var contentColumn: ViewGroup
    private lateinit var bottomNav: View
    private lateinit var maintenanceOverlay: View

    // Banners & States
    private lateinit var updateBanner: View
    private lateinit var offlineBanner: View
    private lateinit var tvAnnouncement: TextView
    private lateinit var shimmerContainer: View
    private lateinit var tvLoadingLabel: TextView

    // Containers
    private lateinit var authContainer: View
    private lateinit var dashboardContainer: View
    private lateinit var accountsPageContainer: View
    private lateinit var settingsPageContainer: View
    private lateinit var aboutPageContainer: View

    // Auth Views
    private lateinit var btnCancelAddAccount: View
    private lateinit var stepPhoneBox: View
    private lateinit var stepOtpBox: View
    private lateinit var etPhone: EditText
    private lateinit var etOtp: EditText
    private lateinit var tvOtpTarget: TextView
    private lateinit var pbSendOtp: View
    private lateinit var tvSendOtpLabel: TextView
    private lateinit var pbVerifyOtp: View
    private lateinit var tvVerifyOtpLabel: TextView
    private lateinit var btnResendOtp: TextView
    private lateinit var authSavedAccountsWrap: View
    private lateinit var authSavedChipsRow: LinearLayout

    // Dashboard Views
    private lateinit var accountsSwitcherRow: LinearLayout
    private lateinit var tvActivePhone: TextView
    private lateinit var tvBalanceValue: TextView
    private lateinit var tvDataValidity: TextView
    private lateinit var pbBalance: View
    private lateinit var ivRefreshBalance: View
    private lateinit var ivDashSync: ImageView
    private lateinit var tvSyncStatus: TextView
    private lateinit var tvDashPendingDetail: TextView
    private lateinit var tvHeroTitle: TextView
    private lateinit var tvHeroDesc: TextView
    private lateinit var tvHeroSizeBadge: TextView
    private lateinit var tvHeroCountdown: TextView
    private lateinit var offersListContainer: LinearLayout
    private lateinit var offersEmptyState: View
    private lateinit var offersErrorState: View
    private lateinit var tvOffersErrorMsg: TextView
    private lateinit var tvVersionFooter: TextView

    // Accounts Tab Views
    private lateinit var tvAccountsCountSummary: TextView
    private lateinit var accountsPageList: LinearLayout
    private lateinit var accountsEmptyState: View

    // Settings Tab Views
    private lateinit var tvSettingsPendingCount: TextView
    private lateinit var tvSettingsLastUpdate: TextView
    private lateinit var ivSettingsConn: ImageView
    private lateinit var tvSettingsConnState: TextView
    private lateinit var switchHaptics: SwitchCompat
    private lateinit var switchAutoBalance: SwitchCompat
    private lateinit var tvSettingsVersion: TextView
    private lateinit var pbCheckUpdate: View
    private lateinit var ivCheckUpdateArrow: View

    // About Tab Views (ONLY place showing Developer Telegram)
    private lateinit var tvAboutAppName: TextView
    private lateinit var tvAboutVersion: TextView
    private lateinit var tvAboutDeveloper: TextView
    private lateinit var tvAboutBuild: TextView
    private lateinit var tvAboutTelegram: TextView

    // Maintenance Retry Controls
    private lateinit var btnRetryMaintenance: View
    private lateinit var pbRetryMaintenance: View
    private lateinit var tvRetryMaintenanceLabel: TextView

    // Bottom Navigation Views
    private lateinit var ivNavHome: ImageView
    private lateinit var tvNavHome: TextView
    private lateinit var ivNavAccounts: ImageView
    private lateinit var tvNavAccounts: TextView
    private lateinit var ivNavSettings: ImageView
    private lateinit var tvNavSettings: TextView
    private lateinit var ivNavAbout: ImageView
    private lateinit var tvNavAbout: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        storage = StorageManager(this)
        Haptics.enabled = storage.isHapticsEnabled()
        currentConfig = storage.loadConfig()

        bindViews()
        setupListeners()
        setupBackNavigation()
        applyConfigToUi(currentConfig)
        updateConnectivityUi()
        updatePendingLogsBadge()
        refreshScreenState()

        // Start crisp Splash animation while fetching config in parallel
        playSplashAndReveal()
        mainHandler.post(countdownRunnable)
        fetchConfigAndSync()
    }

    override fun onResume() {
        super.onResume()
        updateConnectivityUi()
        if (splashDone) fetchConfigAndSync()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        otpResendTimer?.cancel()
        mgmJob?.cancel()
        island.release()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun bindViews() {
        splashOverlay = findViewById(R.id.splashOverlay)
        splashLogoWrap = findViewById(R.id.splashLogoWrap)
        islandHost = findViewById(R.id.islandHost)
        btnTopBack = findViewById(R.id.btnTopBack)
        ivHeaderLogo = findViewById(R.id.ivHeaderLogo)
        tvTopBarTitle = findViewById(R.id.tvTopBarTitle)
        mainScroll = findViewById(R.id.mainScroll)
        contentColumn = findViewById(R.id.contentColumn)
        bottomNav = findViewById(R.id.bottomNav)
        maintenanceOverlay = findViewById(R.id.maintenanceOverlay)

        island = DynamicIslandController(
            findViewById(R.id.islandHost),
            findViewById(R.id.dynamicIsland),
            findViewById(R.id.islandDot),
            findViewById(R.id.islandProgress),
            findViewById(R.id.islandTitle),
            findViewById(R.id.islandSubtitle),
            findViewById(R.id.islandBadge)
        )

        updateBanner = findViewById(R.id.updateBanner)
        offlineBanner = findViewById(R.id.offlineBanner)
        tvAnnouncement = findViewById(R.id.tvAnnouncement)
        shimmerContainer = findViewById(R.id.shimmerContainer)
        tvLoadingLabel = findViewById(R.id.tvLoadingLabel)

        authContainer = findViewById(R.id.authContainer)
        dashboardContainer = findViewById(R.id.dashboardContainer)
        accountsPageContainer = findViewById(R.id.accountsPageContainer)
        settingsPageContainer = findViewById(R.id.settingsPageContainer)
        aboutPageContainer = findViewById(R.id.aboutPageContainer)

        btnCancelAddAccount = findViewById(R.id.btnCancelAddAccount)
        stepPhoneBox = findViewById(R.id.stepPhoneBox)
        stepOtpBox = findViewById(R.id.stepOtpBox)
        etPhone = findViewById(R.id.etPhone)
        etOtp = findViewById(R.id.etOtp)
        tvOtpTarget = findViewById(R.id.tvOtpTarget)
        pbSendOtp = findViewById(R.id.pbSendOtp)
        tvSendOtpLabel = findViewById(R.id.tvSendOtpLabel)
        pbVerifyOtp = findViewById(R.id.pbVerifyOtp)
        tvVerifyOtpLabel = findViewById(R.id.tvVerifyOtpLabel)
        btnResendOtp = findViewById(R.id.btnResendOtp)
        authSavedAccountsWrap = findViewById(R.id.authSavedAccountsWrap)
        authSavedChipsRow = findViewById(R.id.authSavedChipsRow)

        accountsSwitcherRow = findViewById(R.id.accountsSwitcherRow)
        tvActivePhone = findViewById(R.id.tvActivePhone)
        tvBalanceValue = findViewById(R.id.tvBalanceValue)
        tvDataValidity = findViewById(R.id.tvDataValidity)
        pbBalance = findViewById(R.id.pbBalance)
        ivRefreshBalance = findViewById(R.id.ivRefreshBalance)
        ivDashSync = findViewById(R.id.ivDashSync)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvDashPendingDetail = findViewById(R.id.tvDashPendingDetail)
        tvHeroTitle = findViewById(R.id.tvHeroTitle)
        tvHeroDesc = findViewById(R.id.tvHeroDesc)
        tvHeroSizeBadge = findViewById(R.id.tvHeroSizeBadge)
        tvHeroCountdown = findViewById(R.id.tvHeroCountdown)
        offersListContainer = findViewById(R.id.offersListContainer)
        offersEmptyState = findViewById(R.id.offersEmptyState)
        offersErrorState = findViewById(R.id.offersErrorState)
        tvOffersErrorMsg = findViewById(R.id.tvOffersErrorMsg)
        tvVersionFooter = findViewById(R.id.tvVersionFooter)

        tvAccountsCountSummary = findViewById(R.id.tvAccountsCountSummary)
        accountsPageList = findViewById(R.id.accountsPageList)
        accountsEmptyState = findViewById(R.id.accountsEmptyState)

        tvSettingsPendingCount = findViewById(R.id.tvSettingsPendingCount)
        tvSettingsLastUpdate = findViewById(R.id.tvSettingsLastUpdate)
        ivSettingsConn = findViewById(R.id.ivSettingsConn)
        tvSettingsConnState = findViewById(R.id.tvSettingsConnState)
        switchHaptics = findViewById(R.id.switchHaptics)
        switchAutoBalance = findViewById(R.id.switchAutoBalance)
        tvSettingsVersion = findViewById(R.id.tvSettingsVersion)
        pbCheckUpdate = findViewById(R.id.pbCheckUpdate)
        ivCheckUpdateArrow = findViewById(R.id.ivCheckUpdateArrow)

        tvAboutAppName = findViewById(R.id.tvAboutAppName)
        tvAboutVersion = findViewById(R.id.tvAboutVersion)
        tvAboutDeveloper = findViewById(R.id.tvAboutDeveloper)
        tvAboutBuild = findViewById(R.id.tvAboutBuild)
        tvAboutTelegram = findViewById(R.id.tvAboutTelegram)

        btnRetryMaintenance = findViewById(R.id.btnRetryMaintenance)
        pbRetryMaintenance = findViewById(R.id.pbRetryMaintenance)
        tvRetryMaintenanceLabel = findViewById(R.id.tvRetryMaintenanceLabel)

        ivNavHome = findViewById(R.id.ivNavHome)
        tvNavHome = findViewById(R.id.tvNavHome)
        ivNavAccounts = findViewById(R.id.ivNavAccounts)
        tvNavAccounts = findViewById(R.id.tvNavAccounts)
        ivNavSettings = findViewById(R.id.ivNavSettings)
        tvNavSettings = findViewById(R.id.tvNavSettings)
        ivNavAbout = findViewById(R.id.ivNavAbout)
        tvNavAbout = findViewById(R.id.tvNavAbout)

        switchHaptics.isChecked = storage.isHapticsEnabled()
        switchAutoBalance.isChecked = storage.isAutoBalanceEnabled()

        val verText = String.format(Locale.US, "الإصدار %s", BuildConfig.VERSION_NAME)
        findViewById<TextView>(R.id.tvSplashVersion).text = verText
        tvVersionFooter.text = "مزامنة تلقائية بالخلفية عند توفر الإنترنت"
        tvSettingsVersion.text = String.format(Locale.US, "الإصدار الحالي: v%s", BuildConfig.VERSION_NAME)
        tvSettingsLastUpdate.text = storage.getLastConfigUpdatedLabel()

        // Populate About page (ONLY place exposing Developer Telegram)
        tvAboutVersion.text = String.format(Locale.US, "الإصدار v%s", BuildConfig.VERSION_NAME)
        tvAboutDeveloper.text = "ASOMI"
        tvAboutBuild.text = String.format(Locale.US, "Build %d", BuildConfig.VERSION_CODE)
        tvAboutTelegram.text = BuildConfig.DEV_TELEGRAM
    }

    private fun setupListeners() {
        // Header & Status Pill
        findViewById<View>(R.id.dynamicIsland).applyTactilePress {
            if (storage.getPendingLogs().isNotEmpty()) triggerManualSync() else showAccountsBottomSheet()
        }
        findViewById<View>(R.id.btnHeaderRefresh).applyTactilePress {
            when (currentTab) {
                AppTab.HOME -> {
                    fetchConfigAndSync(showToast = true, showErrorInline = true)
                    if (storage.getActiveAccount() != null) refreshActiveBalance()
                }
                AppTab.ACCOUNTS -> renderAccountsPage()
                AppTab.SETTINGS -> {
                    updateConnectivityUi()
                    updatePendingLogsBadge()
                    fetchConfigAndSync(showToast = true)
                }
                AppTab.ABOUT -> {
                    tvAboutAppName.text = currentConfig.appName
                }
            }
        }
        btnTopBack.applyTactilePress { handleBackAction() }

        // Banners
        findViewById<View>(R.id.btnOpenUpdate).applyTactilePress { showUpdateBottomSheet() }
        findViewById<View>(R.id.btnOfflineRetry).applyTactilePress {
            updateConnectivityUi()
            fetchConfigAndSync(showToast = true, showErrorInline = true)
        }
        btnRetryMaintenance.applyTactilePress { retryFromMaintenance() }

        // Auth Screen
        btnCancelAddAccount.applyTactilePress {
            isAddingAccount = false
            switchAuthStep(false)
            refreshScreenState(forceAuthScreen = false)
        }
        findViewById<View>(R.id.btnSendOtp).applyTactilePress {
            val phone = djezzyApi.formatLocal07(etPhone.text.toString())
            if (!phone.startsWith("07") || phone.length != 10) {
                Haptics.error(this)
                showResultSheet(false, "رقم غير صحيح", "يرجى إدخال رقم جيزي جزائري يبدأ بـ 07 ويتكون من 10 أرقام.")
                return@applyTactilePress
            }
            requestOtp(phone)
        }
        findViewById<View>(R.id.btnPasteOtp).applyTactilePress { pasteOtpFromClipboard() }
        findViewById<View>(R.id.btnVerifyOtp).applyTactilePress {
            val otp = etOtp.text.toString().filter { it.isDigit() }
            if (otp.length != 6) {
                Haptics.error(this)
                showToast("الرمز يجب أن يتكون من 6 أرقام")
                return@applyTactilePress
            }
            verifyOtpAndSave(pendingOtpPhone07, otp)
        }
        btnResendOtp.applyTactilePress {
            if (canResendOtp && pendingOtpPhone07.isNotBlank()) requestOtp(pendingOtpPhone07)
        }
        findViewById<View>(R.id.btnChangePhone).applyTactilePress { switchAuthStep(false) }

        // Dashboard
        findViewById<View>(R.id.btnRefreshBalance).applyTactilePress { refreshActiveBalance() }
        findViewById<View>(R.id.cardDashSync).applyTactilePress { triggerManualSync() }
        findViewById<View>(R.id.btnManageAccounts).applyTactilePress { selectTab(AppTab.ACCOUNTS) }
        findViewById<View>(R.id.btnActivateMain).applyTactilePress { confirmAndActivateMainOffer() }
        findViewById<View>(R.id.btnRefreshConfig).applyTactilePress {
            fetchConfigAndSync(showToast = true, showErrorInline = true)
        }
        findViewById<View>(R.id.btnEmptyRetryOffers).applyTactilePress {
            fetchConfigAndSync(showToast = true, showErrorInline = true)
        }
        findViewById<View>(R.id.btnErrorRetryOffers).applyTactilePress {
            fetchConfigAndSync(showToast = true, showErrorInline = true)
        }
        findViewById<View>(R.id.btnForceSync).applyTactilePress { triggerManualSync() }

        // Accounts Tab
        findViewById<View>(R.id.btnPageAddAccount).applyTactilePress { openAddAccountFlow() }

        // Settings Tab
        findViewById<View>(R.id.btnSettingsSyncNow).applyTactilePress { triggerManualSync() }
        findViewById<View>(R.id.btnSettingsRefreshOffers).applyTactilePress {
            fetchConfigAndSync(showToast = true, showErrorInline = false)
        }
        switchHaptics.setOnCheckedChangeListener { _, isChecked ->
            storage.setHapticsEnabled(isChecked)
            Haptics.enabled = isChecked
            if (isChecked) Haptics.tap(switchHaptics)
        }
        switchAutoBalance.setOnCheckedChangeListener { _, isChecked ->
            storage.setAutoBalanceEnabled(isChecked)
            Haptics.tap(switchAutoBalance)
        }
        findViewById<View>(R.id.btnSettingsCheckUpdate).applyTactilePress { checkUpdateManually() }
        findViewById<View>(R.id.btnSettingsOpenAbout).applyTactilePress {
            aboutOpenedFromSettings = true
            selectTab(AppTab.ABOUT)
        }

        // About Tab (Clickable Telegram link ONLY here)
        findViewById<View>(R.id.btnAboutTelegram).applyTactilePress { openDeveloperTelegram() }
        tvAboutTelegram.setOnClickListener { openDeveloperTelegram() }

        // Bottom Navigation
        findViewById<View>(R.id.navHome).applyTactilePress {
            aboutOpenedFromSettings = false
            selectTab(AppTab.HOME)
        }
        findViewById<View>(R.id.navAccounts).applyTactilePress {
            aboutOpenedFromSettings = false
            selectTab(AppTab.ACCOUNTS)
        }
        findViewById<View>(R.id.navSettings).applyTactilePress {
            aboutOpenedFromSettings = false
            selectTab(AppTab.SETTINGS)
        }
        findViewById<View>(R.id.navAbout).applyTactilePress {
            aboutOpenedFromSettings = false
            selectTab(AppTab.ABOUT)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!handleBackAction()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun handleBackAction(): Boolean {
        if (isAddingAccount && storage.getAccounts().isNotEmpty()) {
            if (stepOtpBox.visibility == View.VISIBLE) {
                switchAuthStep(false)
                return true
            }
            isAddingAccount = false
            refreshScreenState(false)
            return true
        }
        if (authContainer.visibility == View.VISIBLE && stepOtpBox.visibility == View.VISIBLE) {
            switchAuthStep(false)
            return true
        }
        if (currentTab == AppTab.ABOUT && aboutOpenedFromSettings) {
            aboutOpenedFromSettings = false
            selectTab(AppTab.SETTINGS)
            return true
        }
        if (storage.getActiveAccount() != null && currentTab != AppTab.HOME) {
            selectTab(AppTab.HOME)
            return true
        }
        return false
    }

    private fun playSplashAndReveal() {
        splashOverlay.visibility = View.VISIBLE
        splashLogoWrap.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(480L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()

        mainHandler.postDelayed({
            if (!canShowUi()) return@postDelayed
            splashOverlay.animate()
                .alpha(0f)
                .setDuration(260L)
                .withEndAction {
                    splashOverlay.visibility = View.GONE
                    splashDone = true
                }
                .start()
        }, 1050L)
    }

    // =========================================================================
    // Navigation & Screen State
    // =========================================================================

    private fun selectTab(tab: AppTab) {
        currentTab = tab
        if (isAddingAccount) {
            isAddingAccount = false
            switchAuthStep(false)
        }
        refreshScreenState(false)
        mainScroll.smoothScrollTo(0, 0)
    }

    private fun openAddAccountFlow() {
        isAddingAccount = true
        switchAuthStep(false)
        etPhone.setText("")
        etOtp.setText("")
        refreshScreenState(forceAuthScreen = true)
        mainScroll.smoothScrollTo(0, 0)
    }

    private fun refreshScreenState(forceAuthScreen: Boolean = false) {
        TransitionManager.beginDelayedTransition(contentColumn, AutoTransition().setDuration(210L))
        val active = storage.getActiveAccount()
        val showAuth = active == null || forceAuthScreen || isAddingAccount

        if (showAuth) {
            islandHost.visibility = View.GONE
            bottomNav.visibility = View.GONE
            authContainer.visibility = View.VISIBLE
            dashboardContainer.visibility = View.GONE
            accountsPageContainer.visibility = View.GONE
            settingsPageContainer.visibility = View.GONE
            aboutPageContainer.visibility = View.GONE
            offlineBanner.visibility = View.GONE
            btnCancelAddAccount.visibility = if (storage.getAccounts().isNotEmpty()) View.VISIBLE else View.GONE
            renderSavedChipsInAuth()
        } else {
            islandHost.visibility = View.VISIBLE
            bottomNav.visibility = View.VISIBLE
            authContainer.visibility = View.GONE

            dashboardContainer.visibility = if (currentTab == AppTab.HOME) View.VISIBLE else View.GONE
            accountsPageContainer.visibility = if (currentTab == AppTab.ACCOUNTS) View.VISIBLE else View.GONE
            settingsPageContainer.visibility = if (currentTab == AppTab.SETTINGS) View.VISIBLE else View.GONE
            aboutPageContainer.visibility = if (currentTab == AppTab.ABOUT) View.VISIBLE else View.GONE

            val showBack = currentTab == AppTab.ABOUT && aboutOpenedFromSettings
            btnTopBack.visibility = if (showBack) View.VISIBLE else View.GONE
            ivHeaderLogo.visibility = if (showBack) View.GONE else View.VISIBLE

            tvTopBarTitle.text = when (currentTab) {
                AppTab.HOME -> currentConfig.appName
                AppTab.ACCOUNTS -> "إدارة الحسابات"
                AppTab.SETTINGS -> "الإعدادات"
                AppTab.ABOUT -> "حول التطبيق"
            }

            updateBottomNavSelection()
            updateConnectivityUi()

            if (active != null) {
                tvActivePhone.text = active.phone07
                tvBalanceValue.text = active.lastBalance
                tvDataValidity.text = active.lastValidity
            }

            when (currentTab) {
                AppTab.HOME -> {
                    renderAccountSwitcherBar()
                    updateCountdownDisplays()
                }
                AppTab.ACCOUNTS -> renderAccountsPage()
                AppTab.SETTINGS -> {
                    tvSettingsLastUpdate.text = storage.getLastConfigUpdatedLabel()
                    updatePendingLogsBadge()
                }
                AppTab.ABOUT -> {
                    tvAboutAppName.text = currentConfig.appName
                }
            }
        }
    }

    private fun updateBottomNavSelection() {
        val cyan = ContextCompat.getColor(this, R.color.accent_cyan)
        val muted = ContextCompat.getColor(this, R.color.text_muted)
        val activePill = ContextCompat.getDrawable(this, R.drawable.bg_nav_active_pill)

        fun styleItem(iv: ImageView, tv: TextView, selected: Boolean) {
            iv.setColorFilter(if (selected) cyan else muted)
            iv.background = if (selected) activePill else null
            tv.setTextColor(if (selected) cyan else muted)
        }

        styleItem(ivNavHome, tvNavHome, currentTab == AppTab.HOME)
        styleItem(ivNavAccounts, tvNavAccounts, currentTab == AppTab.ACCOUNTS)
        styleItem(ivNavSettings, tvNavSettings, currentTab == AppTab.SETTINGS)
        styleItem(ivNavAbout, tvNavAbout, currentTab == AppTab.ABOUT)
    }

    private fun switchAuthStep(showOtp: Boolean) {
        TransitionManager.beginDelayedTransition(contentColumn, AutoTransition().setDuration(200L))
        stepPhoneBox.visibility = if (showOtp) View.GONE else View.VISIBLE
        stepOtpBox.visibility = if (showOtp) View.VISIBLE else View.GONE
        if (!showOtp) {
            otpResendTimer?.cancel()
            canResendOtp = true
        }
    }

    private fun renderSavedChipsInAuth() {
        val accounts = storage.getAccounts()
        authSavedChipsRow.removeAllViews()
        if (accounts.isEmpty()) {
            authSavedAccountsWrap.visibility = View.GONE
            return
        }
        authSavedAccountsWrap.visibility = View.VISIBLE
        for (acc in accounts) {
            val chip = createAccountChip(acc.phone07, false)
            chip.applyTactilePress {
                storage.setActivePhone(acc.phone07)
                isAddingAccount = false
                refreshScreenState(false)
            }
            authSavedChipsRow.addView(chip)
        }
    }

    private fun renderAccountSwitcherBar() {
        val accounts = storage.getAccounts()
        val activePhone = storage.getActiveAccount()?.phone07
        accountsSwitcherRow.removeAllViews()

        for (acc in accounts) {
            val isActive = acc.phone07 == activePhone
            val chip = createAccountChip(acc.phone07, isActive)
            chip.applyTactilePress {
                if (!isActive) switchToAccount(acc)
            }
            accountsSwitcherRow.addView(chip)
        }

        val addChip = TextView(this).apply {
            text = "+ جديد"
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
            background = ContextCompat.getDrawable(context, R.drawable.bg_account_chip_idle)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }
        addChip.applyTactilePress { openAddAccountFlow() }
        accountsSwitcherRow.addView(addChip)
    }

    private fun createAccountChip(phone07: String, isActive: Boolean): TextView {
        return TextView(this).apply {
            text = phone07
            textDirection = View.TEXT_DIRECTION_LTR
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, if (isActive) R.color.accent_cyan else R.color.text_secondary))
            typeface = ResourcesCompat.getFont(context, if (isActive) R.font.cairo_extrabold else R.font.cairo_bold)
            background = ContextCompat.getDrawable(
                context, if (isActive) R.drawable.bg_account_chip_active else R.drawable.bg_account_chip_idle
            )
            setPadding(dp(13), dp(7), dp(13), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }
    }

    private fun switchToAccount(acc: AccountSession) {
        storage.setActivePhone(acc.phone07)
        Haptics.success(this)
        isAddingAccount = false
        currentTab = AppTab.HOME
        refreshScreenState(false)
        island.render(IslandMode.SUCCESS, acc.phone07.takeLast(4), "تم التبديل إلى ${acc.phone07}")
        if (storage.isAutoBalanceEnabled() && isInternetAvailable()) {
            refreshActiveBalance()
        }
    }

    // =========================================================================
    // Multi-Account Management Page
    // =========================================================================

    private fun renderAccountsPage() {
        val accounts = storage.getAccounts()
        val activePhone = storage.getActiveAccount()?.phone07
        tvAccountsCountSummary.text = when (accounts.size) {
            0 -> "لا توجد حسابات محفوظة"
            1 -> "حساب واحد محفوظ"
            2 -> "حسابان محفوظان"
            else -> "${accounts.size} حسابات محفوظة"
        }

        accountsPageList.removeAllViews()
        if (accounts.isEmpty()) {
            accountsEmptyState.visibility = View.VISIBLE
            return
        }
        accountsEmptyState.visibility = View.GONE

        for (acc in accounts) {
            val isCurrent = acc.phone07 == activePhone
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(
                    context, if (isCurrent) R.drawable.bg_hero_card else R.drawable.bg_surface_card
                )
                setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            // Top row: Icon + Number + Active Badge
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_sim)
                setColorFilter(ContextCompat.getColor(context, if (isCurrent) R.color.accent_cyan else R.color.accent_indigo))
                background = ContextCompat.getDrawable(
                    context, if (isCurrent) R.drawable.bg_icon_tile_cyan else R.drawable.bg_icon_tile_indigo
                )
                setPadding(dp(9), dp(9), dp(9), dp(9))
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
            })

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = acc.phone07
                textDirection = View.TEXT_DIRECTION_LTR
                textSize = 16.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
            })
            info.addView(TextView(this).apply {
                text = "الرصيد: ${acc.lastBalance} • ${acc.lastValidity}"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            top.addView(info)

            if (isCurrent) {
                top.addView(TextView(this).apply {
                    text = "نشط"
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(context, R.color.status_success_text))
                    typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
                    background = ContextCompat.getDrawable(context, R.drawable.bg_badge_green)
                    setPadding(dp(10), dp(3), dp(10), dp(3))
                })
            }
            card.addView(top)

            // Actions row
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }

            val btnSelect = TextView(this).apply {
                text = if (isCurrent) "فتح الرئيسية" else "تبديل لهذا الرقم"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, if (isCurrent) R.color.accent_cyan else R.color.on_cyan))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                background = ContextCompat.getDrawable(
                    context, if (isCurrent) R.drawable.bg_btn_tonal else R.drawable.bg_btn_primary
                )
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            }
            btnSelect.applyTactilePress {
                if (isCurrent) selectTab(AppTab.HOME) else switchToAccount(acc)
            }
            actions.addView(btnSelect)

            val btnDel = TextView(this).apply {
                text = "حذف"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.status_error_text))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
                background = ContextCompat.getDrawable(context, R.drawable.bg_btn_danger)
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)
                ).apply { marginStart = dp(10) }
            }
            btnDel.applyTactilePress { confirmDeleteAccount(acc) }
            actions.addView(btnDel)

            card.addView(actions)
            accountsPageList.addView(card)
        }
    }

    private fun confirmDeleteAccount(acc: AccountSession, afterDelete: (() -> Unit)? = null) {
        showConfirmSheet(
            title = "حذف الحساب المحفوظ",
            subtitle = "سيتم حذف جلسة الرقم من هذا الجهاز فقط",
            message = "هل أنت متأكد من حذف الرقم ${acc.phone07}؟\nيمكنك إضافته مجدداً في أي وقت عبر رمز OTP.",
            proceedLabel = "حذف الحساب",
            isDestructive = true,
            iconRes = R.drawable.ic_trash
        ) {
            storage.removeAccount(acc.phone07)
            showToast("تم حذف الحساب ${acc.phone07}")
            afterDelete?.invoke()
            refreshScreenState()
        }
    }

    // =========================================================================
    // OTP & Authentication Engine (Unchanged Logic + Real Loading States)
    // =========================================================================

    private fun requestOtp(phone07: String) {
        if (isBusy) return
        setLoading(true, "جاري إرسال رمز التحقق إلى $phone07...")
        pbSendOtp.visibility = View.VISIBLE
        tvSendOtpLabel.text = "جاري الإرسال..."
        findViewById<View>(R.id.btnSendOtp).isEnabled = false

        uiScope.launch {
            val result = withContext(Dispatchers.IO) { djezzyApi.sendOtp(phone07) }
            setLoading(false)
            pbSendOtp.visibility = View.GONE
            tvSendOtpLabel.text = "إرسال رمز التحقق"
            findViewById<View>(R.id.btnSendOtp).isEnabled = true

            if (result.success) {
                Haptics.success(this@MainActivity)
                pendingOtpPhone07 = phone07
                tvOtpTarget.text = "أدخل الرمز المرسل إلى $phone07"
                switchAuthStep(true)
                startOtpResendTimer()
                showToast("تم إرسال رمز التحقق بنجاح")
            } else {
                Haptics.error(this@MainActivity)
                showResultSheet(
                    success = false,
                    title = result.title,
                    message = result.message,
                    statusCode = result.httpCode,
                    onRetry = { requestOtp(phone07) }
                )
            }
        }
    }

    private fun pasteOtpFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            showToast("الحافظة فارغة")
            return
        }
        val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        val match = Regex("\\d{6}").find(text) ?: Regex("\\d{4,6}").find(text)
        if (match != null) {
            etOtp.setText(match.value)
            etOtp.setSelection(match.value.length)
            Haptics.success(this)
            showToast("تم لصق الرمز")
        } else {
            Haptics.error(this)
            showToast("لم يُعثر على رمز رقمي في الحافظة")
        }
    }

    private fun startOtpResendTimer() {
        otpResendTimer?.cancel()
        canResendOtp = false
        btnResendOtp.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
        otpResendTimer = object : CountDownTimer(60_000L, 1000L) {
            override fun onTick(ms: Long) {
                btnResendOtp.text = String.format(Locale.US, "إعادة الإرسال (%ds)", (ms / 1000L).toInt())
            }
            override fun onFinish() {
                canResendOtp = true
                btnResendOtp.text = "إعادة إرسال الرمز"
                btnResendOtp.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))
            }
        }.start()
    }

    private fun verifyOtpAndSave(phone07: String, otp: String) {
        if (isBusy) return
        setLoading(true, "جاري التحقق من الرمز...")
        pbVerifyOtp.visibility = View.VISIBLE
        tvVerifyOtpLabel.text = "جاري التحقق..."
        findViewById<View>(R.id.btnVerifyOtp).isEnabled = false

        uiScope.launch {
            val result = withContext(Dispatchers.IO) { djezzyApi.verifyOtp(phone07, otp) }
            setLoading(false)
            pbVerifyOtp.visibility = View.GONE
            tvVerifyOtpLabel.text = "تأكيد الدخول وحفظ الرقم"
            findViewById<View>(R.id.btnVerifyOtp).isEnabled = true

            if (result.success) {
                Haptics.success(this@MainActivity)
                otpResendTimer?.cancel()
                val msisdn = djezzyApi.normalizeMsisdn(phone07)
                storage.saveOrUpdateAccount(
                    AccountSession(phone07, msisdn, result.accessToken, result.refreshToken),
                    setActive = true
                )
                isAddingAccount = false
                currentTab = AppTab.HOME
                recordAndSyncLog(msisdn, "تسجيل دخول", "ناجح")
                refreshScreenState(false)
                island.render(IslandMode.SUCCESS, "متصل", "تم حفظ جلسة $phone07")
                if (storage.isAutoBalanceEnabled()) refreshActiveBalance()
            } else {
                Haptics.error(this@MainActivity)
                showResultSheet(
                    success = false,
                    title = result.title,
                    message = result.message,
                    statusCode = result.httpCode
                )
            }
        }
    }

    // =========================================================================
    // Djezzy Balance & Offer Activations (Unchanged Engine + Confirm Sheets)
    // =========================================================================

    private fun refreshActiveBalance() {
        val acc = storage.getActiveAccount() ?: return
        if (isBusy) return
        setLoading(true, "جاري فحص رصيد ${acc.phone07}...")
        pbBalance.visibility = View.VISIBLE
        ivRefreshBalance.visibility = View.GONE
        findViewById<View>(R.id.btnRefreshBalance).isEnabled = false

        uiScope.launch {
            val info = withContext(Dispatchers.IO) { djezzyApi.fetchBalance(acc.msisdn, acc.accessToken) }
            setLoading(false)
            pbBalance.visibility = View.GONE
            ivRefreshBalance.visibility = View.VISIBLE
            findViewById<View>(R.id.btnRefreshBalance).isEnabled = true

            if (info.success) {
                storage.updateAccountBalance(acc.phone07, info.mainBalance, info.validity)
                tvBalanceValue.text = info.mainBalance
                tvDataValidity.text = info.validity
                Haptics.success(this@MainActivity)
                island.render(IslandMode.SUCCESS, "متصل", "آخر فحص للرصيد: الآن")
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "تعذّر الفحص", "تحقق من شريحة جيزي أو جدّد الجلسة")
                showResultSheet(
                    success = false,
                    title = "تعذّر جلب الرصيد",
                    message = info.validity,
                    onRetry = { refreshActiveBalance() }
                )
            }
        }
    }

    private fun confirmAndActivateMainOffer() {
        val acc = storage.getActiveAccount() ?: return
        val code = currentConfig.offerCode.ifBlank { "GIFTWALKWIN6GDAY" }
        val meta = parseOfferMeta(currentConfig.offerTitle, code, "", "main")
        showConfirmSheet(
            title = "تأكيد تفعيل العرض المميز",
            subtitle = "الرقم النشط: ${acc.phone07}",
            message = "العرض: ${meta.cleanTitle}\nالحجم: ${meta.dataVolume}\nالصلاحية: ${meta.validityLabel}\n\nسيتم إرسال طلب التفعيل مباشرة عبر شريحتك.",
            proceedLabel = "تأكيد التفعيل",
            isDestructive = false,
            iconRes = R.drawable.ic_bolt
        ) {
            activateMainOfferNow()
        }
    }

    private fun activateMainOfferNow() {
        val acc = storage.getActiveAccount() ?: return
        if (isBusy) return
        val code = currentConfig.offerCode.ifBlank { "GIFTWALKWIN6GDAY" }
        val title = currentConfig.offerTitle
        val cleanTitle = cleanDisplayText(title)
        setLoading(true, "جاري تفعيل $cleanTitle...")

        uiScope.launch {
            val res = withContext(Dispatchers.IO) {
                djezzyApi.activateMainOffer(acc.msisdn, acc.accessToken, code, title)
            }
            setLoading(false)
            recordAndSyncLog(acc.msisdn, title, if (res.success) "ناجح" else "فاشل")
            if (res.success) {
                Haptics.success(this@MainActivity)
                val cooldownMs = currentConfig.cooldownHours.coerceAtLeast(1) * 3600_000L
                storage.setMainOfferCooldown(acc.phone07, System.currentTimeMillis() + cooldownMs)
                updateCountdownDisplays()
                island.render(IslandMode.SUCCESS, "تم التفعيل", cleanTitle)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "لم يكتمل", res.title)
            }
            showResultSheet(
                success = res.success,
                title = res.title,
                message = res.message,
                statusCode = res.httpCode,
                onRetry = if (!res.success && res.httpCode != 409) ({ activateMainOfferNow() }) else null
            )
        }
    }

    private fun confirmAndActivateOffer(offer: OfferItem, meta: OfferDisplayMeta) {
        val acc = storage.getActiveAccount() ?: return
        if (offer.type == "mgm") {
            showMgmBottomSheet(offer)
            return
        }
        showConfirmSheet(
            title = "تأكيد تفعيل الباقة",
            subtitle = "الرقم النشط: ${acc.phone07}",
            message = "الباقة: ${meta.cleanTitle}\nالحجم: ${meta.dataVolume}\nالسعر: ${meta.priceLabel}\nالصلاحية: ${meta.validityLabel}",
            proceedLabel = "تأكيد التفعيل",
            isDestructive = false,
            iconRes = R.drawable.ic_bolt
        ) {
            activateOfferItem(offer, meta)
        }
    }

    private fun activateOfferItem(offer: OfferItem, meta: OfferDisplayMeta) {
        val acc = storage.getActiveAccount() ?: return
        if (isBusy) return
        setLoading(true, "جاري تفعيل ${meta.cleanTitle}...")

        uiScope.launch {
            val res = withContext(Dispatchers.IO) {
                if (offer.type == "main") {
                    djezzyApi.activateMainOffer(acc.msisdn, acc.accessToken, offer.code, offer.name)
                } else {
                    djezzyApi.activateProductOffer(acc.msisdn, acc.accessToken, offer.code, offer.name)
                }
            }
            setLoading(false)
            recordAndSyncLog(acc.msisdn, offer.name, if (res.success) "ناجح" else "فاشل")
            if (res.success) {
                Haptics.success(this@MainActivity)
                island.render(IslandMode.SUCCESS, "تم التفعيل", meta.cleanTitle)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "تعذّر التفعيل", meta.cleanTitle)
            }
            showResultSheet(
                success = res.success,
                title = res.title,
                message = res.message,
                statusCode = res.httpCode,
                onRetry = if (!res.success && res.httpCode != 409) ({ activateOfferItem(offer, meta) }) else null
            )
        }
    }

    // =========================================================================
    // Config Fetch, Maintenance Recovery, Offers Parsing & WorkManager Sync
    // =========================================================================

    private fun retryFromMaintenance() {
        pbRetryMaintenance.visibility = View.VISIBLE
        tvRetryMaintenanceLabel.text = "جاري الفحص..."
        btnRetryMaintenance.isEnabled = false

        fetchConfigAndSync(showToast = true, fromMaintenance = true) {
            pbRetryMaintenance.visibility = View.GONE
            tvRetryMaintenanceLabel.text = "إعادة الفحص الآن"
            btnRetryMaintenance.isEnabled = true
        }
    }

    private fun checkUpdateManually() {
        pbCheckUpdate.visibility = View.VISIBLE
        ivCheckUpdateArrow.visibility = View.GONE
        findViewById<View>(R.id.btnSettingsCheckUpdate).isEnabled = false

        uiScope.launch {
            val raw = withContext(Dispatchers.IO) { workerApi.fetchConfigRaw() }
            pbCheckUpdate.visibility = View.GONE
            ivCheckUpdateArrow.visibility = View.VISIBLE
            findViewById<View>(R.id.btnSettingsCheckUpdate).isEnabled = true

            if (!raw.isNullOrBlank()) {
                storage.saveConfigJson(raw)
                currentConfig = storage.parseConfig(raw)
                tvSettingsLastUpdate.text = storage.getLastConfigUpdatedLabel()
                applyConfigToUi(currentConfig)
                if (hasAvailableUpdate(currentConfig)) {
                    showUpdateBottomSheet()
                } else {
                    Haptics.success(this@MainActivity)
                    showResultSheet(
                        success = true,
                        title = "التطبيق محدّث",
                        message = String.format(Locale.US, "أنت تستخدم أحدث إصدار متوفر حالياً (v%s).", BuildConfig.VERSION_NAME)
                    )
                }
            } else {
                Haptics.error(this@MainActivity)
                showResultSheet(
                    success = false,
                    title = "تعذّر التحقق من التحديثات",
                    message = "تحقق من اتصال الإنترنت ثم أعد المحاولة.",
                    onRetry = { checkUpdateManually() }
                )
            }
        }
    }

    private fun fetchConfigAndSync(
        showToast: Boolean = false,
        showErrorInline: Boolean = false,
        fromMaintenance: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        if (isFetchingConfig && onDone == null) return
        isFetchingConfig = true

        uiScope.launch {
            val raw = withContext(Dispatchers.IO) { workerApi.fetchConfigRaw() }
            isFetchingConfig = false

            if (!raw.isNullOrBlank()) {
                storage.saveConfigJson(raw)
                currentConfig = storage.parseConfig(raw)
                offersErrorState.visibility = View.GONE
                tvSettingsLastUpdate.text = storage.getLastConfigUpdatedLabel()
                applyConfigToUi(currentConfig)
                if (showToast) {
                    val msg = if (fromMaintenance && currentConfig.maintenance) {
                        "لا يزال وضع الصيانة مفعّلاً — حاول بعد لحظات"
                    } else {
                        "تم تحديث قائمة العروض"
                    }
                    showToast(msg)
                }
            } else if (showErrorInline || showToast) {
                if (showErrorInline && currentTab == AppTab.HOME) {
                    offersErrorState.visibility = View.VISIBLE
                    tvOffersErrorMsg.text = if (isInternetAvailable()) {
                        "تعذّر الوصول للخادم مؤقتاً — يتم عرض الباقات المحفوظة"
                    } else {
                        "لا يوجد اتصال بالإنترنت — يتم عرض الباقات المحفوظة"
                    }
                }
                if (showToast) showToast("تعذّر تحديث العروض — تحقق من الإنترنت")
            }

            updateConnectivityUi()
            onDone?.invoke()

            val pending = storage.getPendingLogs()
            if (pending.isNotEmpty()) {
                val synced = withContext(Dispatchers.IO) { workerApi.sendLogsBatch(pending) }
                if (synced != null) {
                    storage.removeSyncedLogs(synced)
                } else {
                    LogSyncWorker.scheduleSync(this@MainActivity)
                }
                updatePendingLogsBadge()
            }
        }
    }

    private fun hasAvailableUpdate(cfg: AppConfig): Boolean {
        return cfg.apkUrl.isNotBlank() &&
            (cfg.latestVersionCode > BuildConfig.VERSION_CODE ||
                (cfg.latestVersion.isNotBlank() && cfg.latestVersion != BuildConfig.VERSION_NAME))
    }

    private fun applyConfigToUi(cfg: AppConfig) {
        findViewById<TextView>(R.id.tvAuthBrand).text = cfg.appName
        tvAboutAppName.text = cfg.appName
        if (currentTab == AppTab.HOME && storage.getActiveAccount() != null && !isAddingAccount) {
            tvTopBarTitle.text = cfg.appName
        }

        val heroMeta = parseOfferMeta(cfg.offerTitle, cfg.offerCode, "مجاني", "main")
        tvHeroTitle.text = heroMeta.cleanTitle
        tvHeroSizeBadge.text = heroMeta.dataVolume
        tvHeroDesc.text = "تفعيل فوري من الشريحة • ${heroMeta.validityLabel}"

        maintenanceOverlay.visibility = if (cfg.maintenance) View.VISIBLE else View.GONE

        if (cfg.announcement.isNotBlank()) {
            tvAnnouncement.visibility = View.VISIBLE
            tvAnnouncement.text = cfg.announcement
        } else {
            tvAnnouncement.visibility = View.GONE
        }

        if (hasAvailableUpdate(cfg)) {
            updateBanner.visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvUpdateTitle).text = "تحديث جديد v${cfg.latestVersion} متوفر"
            findViewById<TextView>(R.id.tvUpdateSubtitle).text =
                cfg.updateNotes.ifBlank { "اضغط لتحميل الإصدار الجديد بدون حذف حساباتك" }
            if (cfg.forceUpdate && splashDone) showUpdateBottomSheet()
        } else {
            updateBanner.visibility = View.GONE
        }

        renderDynamicOffers(cfg.offers)
    }

    private fun cleanDisplayText(raw: String): String {
        val cleaned = raw.replace(Regex("[\\p{So}\\p{Sk}\\uFE0F\\u200D]+"), "").trim()
        return if (cleaned.isNotEmpty()) cleaned.replace(Regex("\\s{2,}"), " ") else raw.trim()
    }

    private fun parseOfferMeta(rawName: String, code: String, rawPrice: String, type: String): OfferDisplayMeta {
        val cleanTitle = cleanDisplayText(rawName)
        val sizeMatch = Regex("(\\d+(?:[.,]\\d+)?\\s*(?:GB|GO|MB|MO))", RegexOption.IGNORE_CASE).find(cleanTitle)
        val dataVolume = when {
            sizeMatch != null -> sizeMatch.value.uppercase(Locale.US)
                .replace("GO", "GB")
                .replace("MO", "MB")
                .replace(" ", "")
            cleanTitle.contains("IMTIYAZ", ignoreCase = true) -> "IMTIYAZ"
            else -> "باقة"
        }

        val priceLabel = rawPrice.trim().ifBlank { "مجاني" }
        val isFree = priceLabel.contains("مجان") || priceLabel.equals("free", ignoreCase = true) || priceLabel == "0 DA"

        val codeUpper = code.uppercase(Locale.US)
        val validityLabel = when {
            type == "mgm" -> "مكافأة دعوات"
            codeUpper.contains("DAY") || cleanTitle.contains("يوم") -> "يومي (24 ساعة)"
            codeUpper.contains("MONTHLY") || codeUpper.contains("2C2000") || cleanTitle.contains("شهري") -> "شهري (30 يوماً)"
            codeUpper.contains("WEEK") || type == "main" -> "أسبوعي / حسب العرض"
            else -> "حسب شروط العرض"
        }

        return OfferDisplayMeta(
            cleanTitle = cleanTitle,
            dataVolume = dataVolume,
            priceLabel = priceLabel,
            validityLabel = validityLabel,
            isFree = isFree
        )
    }

    private fun renderDynamicOffers(offers: List<OfferItem>) {
        offersListContainer.removeAllViews()
        if (offers.isEmpty()) {
            offersEmptyState.visibility = View.VISIBLE
            return
        }
        offersEmptyState.visibility = View.GONE

        for (offer in offers) {
            val meta = parseOfferMeta(offer.name, offer.code, offer.price, offer.type)
            val isMgm = offer.type == "mgm"

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(context, R.drawable.bg_surface_card)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            // Header row: icon tile + title/validity + size badge
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            header.addView(ImageView(this).apply {
                setImageResource(if (isMgm) R.drawable.ic_gift else R.drawable.ic_signal)
                setColorFilter(ContextCompat.getColor(context, if (isMgm) R.color.accent_indigo else R.color.accent_cyan))
                background = ContextCompat.getDrawable(
                    context, if (isMgm) R.drawable.bg_icon_tile_indigo else R.drawable.bg_icon_tile_cyan
                )
                setPadding(dp(9), dp(9), dp(9), dp(9))
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
            })

            val titleCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            titleCol.addView(TextView(this).apply {
                text = meta.cleanTitle
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
            })
            titleCol.addView(TextView(this).apply {
                text = meta.validityLabel
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            })
            header.addView(titleCol)

            header.addView(TextView(this).apply {
                text = meta.dataVolume
                textDirection = View.TEXT_DIRECTION_LTR
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, if (isMgm) R.color.white else R.color.accent_cyan))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                background = ContextCompat.getDrawable(
                    context, if (isMgm) R.drawable.bg_badge_indigo else R.drawable.bg_badge_cyan
                )
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
            card.addView(header)

            // Bottom meta & action row: Price pill + Activate button
            val bottom = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }

            val priceCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
            }
            priceCol.addView(TextView(this).apply {
                text = "السعر"
                textSize = 10f
                setTextColor(ContextCompat.getColor(context, R.color.text_muted))
            })
            priceCol.addView(TextView(this).apply {
                text = meta.priceLabel
                textSize = 13.5f
                setTextColor(
                    ContextCompat.getColor(
                        context, if (meta.isFree) R.color.status_success_text else R.color.text_primary
                    )
                )
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
            })
            bottom.addView(priceCol)

            val btnActivate = TextView(this).apply {
                text = if (isMgm) "تشغيل الدعوات" else "تفعيل الباقة"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, if (isMgm) R.color.white else R.color.on_cyan))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                background = ContextCompat.getDrawable(
                    context, if (isMgm) R.drawable.bg_btn_indigo else R.drawable.bg_btn_primary
                )
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.3f)
            }
            btnActivate.applyTactilePress { confirmAndActivateOffer(offer, meta) }
            bottom.addView(btnActivate)

            card.addView(bottom)
            offersListContainer.addView(card)
        }
    }

    private fun recordAndSyncLog(msisdn: String, offer: String, status: String) {
        val online = isInternetAvailable()
        storage.enqueueLog(msisdn, offer, status, !online)
        updatePendingLogsBadge()
        LogSyncWorker.scheduleSync(this)

        uiScope.launch {
            for (waitMs in listOf(0L, 12000L)) {
                if (waitMs > 0) delay(waitMs)
                val pending = storage.getPendingLogs()
                if (pending.isEmpty()) break
                val synced = withContext(Dispatchers.IO) { workerApi.sendLogsBatch(pending) }
                if (synced != null) {
                    storage.removeSyncedLogs(synced)
                    updatePendingLogsBadge()
                    break
                }
            }
        }
    }

    private fun triggerManualSync() {
        val pending = storage.getPendingLogs()
        if (pending.isEmpty()) {
            showToast("جميع السجلات متزامنة بالفعل")
            return
        }
        island.render(IslandMode.LOADING, "مزامنة...", "جاري إرسال ${pending.size} سجل")
        LogSyncWorker.scheduleSync(this)
        uiScope.launch {
            val synced = withContext(Dispatchers.IO) { workerApi.sendLogsBatch(pending) }
            if (synced != null) {
                storage.removeSyncedLogs(synced)
                Haptics.success(this@MainActivity)
                island.render(IslandMode.SUCCESS, "متزامن", "تم إرسال ${synced.size} سجل")
                showToast("تمت مزامنة ${synced.size} سجل بنجاح")
            } else {
                island.render(IslandMode.SYNC_PENDING, "معلّق", "بانتظار الإنترنت للمزامنة", pending.size.toString())
                showToast("لا يوجد إنترنت حالياً — محفوظة للمزامنة التلقائية")
            }
            updatePendingLogsBadge()
        }
    }

    private fun updateConnectivityUi() {
        val online = isInternetAvailable()
        if (storage.getActiveAccount() != null && !isAddingAccount) {
            offlineBanner.visibility = if (online) View.GONE else View.VISIBLE
        } else {
            offlineBanner.visibility = View.GONE
        }
        ivSettingsConn.setImageResource(if (online) R.drawable.ic_wifi_on else R.drawable.ic_wifi_off)
        ivSettingsConn.setColorFilter(
            ContextCompat.getColor(this, if (online) R.color.status_success else R.color.status_warning)
        )
        tvSettingsConnState.text = if (online) "متصل بالإنترنت" else "بدون اتصال بالإنترنت"
        tvSettingsConnState.setTextColor(
            ContextCompat.getColor(this, if (online) R.color.status_success_text else R.color.status_warning_text)
        )
    }

    private fun updatePendingLogsBadge() {
        val count = storage.getPendingLogs().size
        val online = isInternetAvailable()

        tvDashPendingDetail.text = if (count == 0) "السجلات المعلقة: 0 (مزامنة مكتملة)" else "السجلات المعلقة: $count"
        tvSettingsPendingCount.text = if (count == 0) {
            "متزامنة بالكامل • المزامنة التلقائية مفعّلة"
        } else {
            "$count سجل بانتظار المزامنة التلقائية بالخلفية"
        }

        if (count > 0) {
            tvSyncStatus.text = "معلّق ($count)"
            tvSyncStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warning_text))
            ivDashSync.setColorFilter(ContextCompat.getColor(this, R.color.status_warning))
            if (!isBusy) {
                island.render(IslandMode.SYNC_PENDING, "معلّق", "$count سجل بانتظار الإنترنت", count.toString())
            }
        } else {
            tvSyncStatus.text = if (online) "متزامن" else "بدون نت"
            tvSyncStatus.setTextColor(
                ContextCompat.getColor(this, if (online) R.color.status_success_text else R.color.status_warning_text)
            )
            ivDashSync.setColorFilter(
                ContextCompat.getColor(this, if (online) R.color.status_success else R.color.status_warning)
            )
            if (!isBusy) {
                val active = storage.getActiveAccount()
                val hasCooldown = active != null && storage.getMainOfferCooldown(active.phone07) > System.currentTimeMillis()
                if (!hasCooldown) {
                    if (online) {
                        island.render(IslandMode.IDLE, "متصل", "جاهز • مزامنة مفعّلة")
                    } else {
                        island.render(IslandMode.SYNC_PENDING, "أوفلاين", "وضع بدون إنترنت")
                    }
                }
            }
        }
    }

    private fun updateCountdownDisplays() {
        val acc = storage.getActiveAccount() ?: return
        val remaining = storage.getMainOfferCooldown(acc.phone07) - System.currentTimeMillis()
        if (remaining > 0L) {
            val totalSec = remaining / 1000L
            val d = totalSec / 86400L
            val h = (totalSec % 86400L) / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val formatted = if (d > 0) String.format(Locale.US, "%dd %02d:%02d:%02d", d, h, m, s)
            else String.format(Locale.US, "%02d:%02d:%02d", h, m, s)

            tvHeroCountdown.text = formatted
            tvHeroCountdown.background = ContextCompat.getDrawable(this, R.drawable.bg_badge_indigo)
            tvHeroCountdown.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            if (!isBusy && storage.getPendingLogs().isEmpty()) {
                island.render(IslandMode.COUNTDOWN, formatted, "العدّاد للتفعيل القادم")
            }
        } else {
            tvHeroCountdown.text = "جاهز للتفعيل"
            tvHeroCountdown.background = ContextCompat.getDrawable(this, R.drawable.bg_badge_green)
            tvHeroCountdown.setTextColor(ContextCompat.getColor(this, R.color.status_success_text))
        }
    }

    // =========================================================================
    // Professional Bottom Sheets (Confirm, Result, Accounts, MGM, Update)
    // =========================================================================

    private fun showConfirmSheet(
        title: String,
        subtitle: String,
        message: String,
        proceedLabel: String,
        isDestructive: Boolean,
        iconRes: Int,
        onConfirm: () -> Unit
    ) {
        if (!canShowUi()) return
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_confirm, null)

        val ivIcon = view.findViewById<ImageView>(R.id.confirmIcon)
        ivIcon.setImageResource(iconRes)
        if (isDestructive) {
            ivIcon.background = ContextCompat.getDrawable(this, R.drawable.bg_icon_tile_red)
            ivIcon.setColorFilter(ContextCompat.getColor(this, R.color.status_error_text))
        } else {
            ivIcon.background = ContextCompat.getDrawable(this, R.drawable.bg_icon_tile_cyan)
            ivIcon.setColorFilter(ContextCompat.getColor(this, R.color.accent_cyan))
        }

        view.findViewById<TextView>(R.id.confirmTitle).text = title
        view.findViewById<TextView>(R.id.confirmSubtitle).text = subtitle
        view.findViewById<TextView>(R.id.confirmMessage).text = message

        val btnProceed = view.findViewById<TextView>(R.id.confirmBtnProceed)
        btnProceed.text = proceedLabel
        if (isDestructive) {
            btnProceed.background = ContextCompat.getDrawable(this, R.drawable.bg_btn_danger)
            btnProceed.setTextColor(ContextCompat.getColor(this, R.color.status_error_text))
        }
        btnProceed.applyTactilePress {
            dialog.dismiss()
            onConfirm()
        }
        view.findViewById<View>(R.id.confirmBtnCancel).applyTactilePress { dialog.dismiss() }

        dialog.setContentView(view)
        dialog.show()
    }

    private fun showResultSheet(
        success: Boolean,
        title: String,
        message: String,
        statusCode: Int = 0,
        onRetry: (() -> Unit)? = null
    ) {
        if (!canShowUi()) return
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_result, null)

        val ivIcon = view.findViewById<ImageView>(R.id.sheetStatusIcon)
        val badge = view.findViewById<TextView>(R.id.sheetStatusBadge)
        val tvTitle = view.findViewById<TextView>(R.id.sheetTitle)
        val tvMsg = view.findViewById<TextView>(R.id.sheetMessage)
        val tvTech = view.findViewById<TextView>(R.id.sheetTechnical)
        val btnClose = view.findViewById<TextView>(R.id.sheetBtnClose)
        val btnAux = view.findViewById<TextView>(R.id.sheetBtnToggleTech)

        if (success) {
            ivIcon.setImageResource(R.drawable.ic_check_circle)
            ivIcon.background = ContextCompat.getDrawable(this, R.drawable.bg_icon_tile_green)
            ivIcon.setColorFilter(ContextCompat.getColor(this, R.color.status_success))
            badge.text = "نجاح العملية"
            badge.background = ContextCompat.getDrawable(this, R.drawable.bg_badge_green)
            badge.setTextColor(ContextCompat.getColor(this, R.color.status_success_text))
        } else {
            ivIcon.setImageResource(R.drawable.ic_error_circle)
            ivIcon.background = ContextCompat.getDrawable(this, R.drawable.bg_icon_tile_red)
            ivIcon.setColorFilter(ContextCompat.getColor(this, R.color.status_error_text))
            badge.text = "تنبيه / تعذّر التنفيذ"
            badge.background = ContextCompat.getDrawable(this, R.drawable.bg_status_pill_error)
            badge.setTextColor(ContextCompat.getColor(this, R.color.status_error_text))
        }

        tvTitle.text = title
        tvMsg.text = message

        // Safe status code reference ONLY — never dump raw OAuth JSON or tokens
        if (statusCode > 0) {
            tvTech.text = String.format(Locale.US, "رمز الحالة: HTTP %d", statusCode)
        } else {
            tvTech.text = ""
        }

        if (onRetry != null) {
            btnAux.visibility = View.VISIBLE
            btnAux.text = "إعادة المحاولة"
            btnAux.setTextColor(ContextCompat.getColor(this, R.color.accent_cyan))
            btnAux.applyTactilePress {
                dialog.dismiss()
                onRetry()
            }
        } else if (statusCode > 0) {
            btnAux.visibility = View.VISIBLE
            btnAux.text = "التفاصيل"
            btnAux.applyTactilePress {
                tvTech.visibility = if (tvTech.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        } else {
            btnAux.visibility = View.GONE
        }

        btnClose.applyTactilePress { dialog.dismiss() }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showAccountsBottomSheet() {
        if (!canShowUi()) return
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_accounts, null)
        val listWrap = view.findViewById<LinearLayout>(R.id.sheetAccountsList)
        val accounts = storage.getAccounts()
        val activePhone = storage.getActiveAccount()?.phone07

        if (accounts.isEmpty()) {
            listWrap.addView(TextView(this).apply {
                text = "لا توجد أرقام محفوظة حالياً."
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(dp(8), dp(18), dp(8), dp(18))
            })
        } else {
            for (acc in accounts) {
                val isCurrent = acc.phone07 == activePhone
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(
                        context, if (isCurrent) R.drawable.bg_account_chip_active else R.drawable.bg_surface_elevated
                    )
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                }

                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_sim)
                    setColorFilter(ContextCompat.getColor(context, if (isCurrent) R.color.accent_cyan else R.color.text_secondary))
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) }
                })

                val infoCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                infoCol.addView(TextView(this).apply {
                    text = if (isCurrent) "${acc.phone07} • نشط" else acc.phone07
                    textDirection = View.TEXT_DIRECTION_LTR
                    textSize = 14.5f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                })
                infoCol.addView(TextView(this).apply {
                    text = "الرصيد: ${acc.lastBalance}"
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                })
                row.addView(infoCol)

                val btnDel = ImageView(this).apply {
                    setImageResource(R.drawable.ic_trash)
                    setColorFilter(ContextCompat.getColor(context, R.color.status_error_text))
                    background = ContextCompat.getDrawable(context, R.drawable.bg_btn_danger)
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                }
                btnDel.applyTactilePress {
                    dialog.dismiss()
                    confirmDeleteAccount(acc)
                }
                row.addView(btnDel)

                row.applyTactilePress {
                    dialog.dismiss()
                    if (!isCurrent) switchToAccount(acc)
                }
                listWrap.addView(row)
            }
        }

        view.findViewById<View>(R.id.sheetBtnAddAccount).applyTactilePress {
            dialog.dismiss()
            openAddAccountFlow()
        }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showMgmBottomSheet(offer: OfferItem) {
        val acc = storage.getActiveAccount() ?: return
        if (!canShowUi()) return
        val code = offer.code.ifBlank { "MGMBONUS1Go" }
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_mgm, null)
        val etTarget = view.findViewById<EditText>(R.id.etMgmTarget)
        val tvLog = view.findViewById<TextView>(R.id.tvMgmLog)
        val pbMgm = view.findViewById<View>(R.id.pbMgm)
        val btnStart = view.findViewById<View>(R.id.btnStartMgm)
        val btnStop = view.findViewById<View>(R.id.btnStopMgm)

        fun appendLog(line: String) {
            val prev = tvLog.text.toString()
            val updated = if (prev.startsWith("جاهز")) line else "$prev\n$line"
            tvLog.text = updated.lines().takeLast(6).joinToString("\n")
        }

        btnStart.applyTactilePress {
            mgmJob?.cancel()
            btnStart.isEnabled = false
            btnStop.visibility = View.VISIBLE
            pbMgm.visibility = View.VISIBLE
            island.render(IslandMode.LOADING, "MGM...", "جاري فحص وتفعيل مكافأة 1GB")

            mgmJob = uiScope.launch {
                appendLog("• محاولة تفعيل المكافأة مباشرة...")
                val direct = withContext(Dispatchers.IO) {
                    djezzyApi.activateMgmReward(acc.msisdn, acc.accessToken, code)
                }
                var won = direct.success
                if (won) {
                    appendLog("• تمت إضافة مكافأة 1GB بنجاح")
                } else {
                    val custom = djezzyApi.formatLocal07(etTarget.text.toString())
                    val targets = if (custom.startsWith("07") && custom.length == 10) {
                        listOf(custom)
                    } else {
                        List(6) { "07" + String.format(Locale.US, "%08d", Random.nextInt(10000000, 99999999)) }
                    }
                    for ((idx, targetPhone) in targets.withIndex()) {
                        if (!isActive) break
                        appendLog("• [${idx + 1}/${targets.size}] إرسال دعوة إلى $targetPhone")
                        val invited = withContext(Dispatchers.IO) {
                            djezzyApi.sendMgmInvite(acc.msisdn, acc.accessToken, targetPhone)
                        }
                        if (invited) {
                            appendLog("• تم قبول الإرسال — جاري التفعيل...")
                            delay(1100L)
                            val act = withContext(Dispatchers.IO) {
                                djezzyApi.activateMgmReward(acc.msisdn, acc.accessToken, code)
                            }
                            if (act.success) {
                                won = true
                                appendLog("• تم تفعيل مكافأة 1GB بنجاح")
                                break
                            }
                        } else {
                            appendLog("• تعذّرت الدعوة — تجربة رقم آخر")
                        }
                        delay(700L)
                    }
                }

                btnStart.isEnabled = true
                btnStop.visibility = View.GONE
                pbMgm.visibility = View.GONE
                recordAndSyncLog(acc.msisdn, offer.name, if (won) "ناجح" else "فاشل")
                if (won) {
                    Haptics.success(this@MainActivity)
                    island.render(IslandMode.SUCCESS, "تم التفعيل", "تمت إضافة 1GB لرقم ${acc.phone07}")
                } else {
                    Haptics.error(this@MainActivity)
                    appendLog("• انتهت المحاولات — ربما استُنفد حد اليوم")
                    island.render(IslandMode.ERROR, "غير متاح", "استُنفد حد MGM اليوم أو حاول لاحقاً")
                }
            }
        }

        btnStop.applyTactilePress {
            mgmJob?.cancel()
            btnStart.isEnabled = true
            btnStop.visibility = View.GONE
            pbMgm.visibility = View.GONE
            appendLog("• تم إيقاف العملية يدوياً")
            updatePendingLogsBadge()
        }

        dialog.setOnDismissListener { mgmJob?.cancel() }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showUpdateBottomSheet() {
        if (!canShowUi()) return
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        dialog.setCancelable(!currentConfig.forceUpdate)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_update, null)
        view.findViewById<TextView>(R.id.tvUpdateVersionBadge).text =
            String.format(Locale.US, "v%s → v%s", BuildConfig.VERSION_NAME, currentConfig.latestVersion)
        view.findViewById<TextView>(R.id.tvUpdateNotes).text =
            currentConfig.updateNotes.ifBlank { "إصدار جديد متوفر بتحسينات مهمة. ثبّته مباشرة فوق النسخة الحالية." }

        val btnLater = view.findViewById<View>(R.id.btnLaterUpdate)
        if (currentConfig.forceUpdate) btnLater.visibility = View.GONE
        else btnLater.applyTactilePress { dialog.dismiss() }

        view.findViewById<View>(R.id.btnDownloadApk).applyTactilePress {
            val url = currentConfig.apkUrl.trim()
            if (url.isBlank() || !(url.startsWith("https://") || url.startsWith("http://"))) {
                showToast("رابط التحديث غير مضبوط بشكل صحيح")
                return@applyTactilePress
            }
            downloadOrOpenApk(url)
            if (!currentConfig.forceUpdate) dialog.dismiss()
        }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun downloadOrOpenApk(url: String) {
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle("تحديث ASOMI Djezzy v${currentConfig.latestVersion}")
                .setDescription("جاري تحميل التحديث...")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "ASOMI-Djezzy-v${currentConfig.latestVersion}.apk"
                )
            dm.enqueue(req)
            Haptics.success(this)
            showToast("بدأ تحميل التحديث في شريط الإشعارات")
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {
                showToast("تعذّر فتح رابط التحديث")
            }
        }
    }

    private fun openDeveloperTelegram() {
        val handle = BuildConfig.DEV_TELEGRAM.trim().removePrefix("@")
        if (handle.isBlank()) return
        val tgUri = Uri.parse("https://t.me/$handle")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, tgUri))
        } catch (_: Exception) {
            showToast("تعذّر فتح تطبيق Telegram")
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun setLoading(loading: Boolean, statusText: String = "") {
        isBusy = loading
        shimmerContainer.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading) {
            tvLoadingLabel.text = statusText.ifBlank { "جاري تنفيذ الطلب..." }
            island.render(IslandMode.LOADING, "جاري التنفيذ", statusText)
        } else {
            updatePendingLogsBadge()
        }
    }

    private fun showToast(msg: String) {
        if (!canShowUi()) return
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun canShowUi(): Boolean = !isFinishing && !isDestroyed

    private fun isInternetAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
