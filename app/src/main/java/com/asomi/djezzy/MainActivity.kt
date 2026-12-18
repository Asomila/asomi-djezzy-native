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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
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

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var storage: StorageManager
    private val djezzyApi = DjezzyApiClient()
    private val workerApi = WorkerApiClient()
    private lateinit var island: DynamicIslandController

    private var currentConfig: AppConfig = AppConfig()
    private var pendingOtpPhone07: String = ""
    private var otpResendTimer: CountDownTimer? = null
    private var canResendOtp: Boolean = true
    private var isBusy: Boolean = false
    private var mgmJob: Job? = null

    private val countdownHandler = Handler(Looper.getMainLooper())
    private val countdownRunnable = object : Runnable {
        override fun run() {
            updateCountdownDisplays()
            countdownHandler.postDelayed(this, 1000L)
        }
    }

    private lateinit var contentColumn: ViewGroup
    private lateinit var shimmerContainer: View
    private lateinit var authContainer: View
    private lateinit var dashboardContainer: View
    private lateinit var maintenanceOverlay: View
    private lateinit var updateBanner: View
    private lateinit var tvAnnouncement: TextView

    private lateinit var stepPhoneBox: View
    private lateinit var stepOtpBox: View
    private lateinit var etPhone: EditText
    private lateinit var etOtp: EditText
    private lateinit var tvOtpTarget: TextView
    private lateinit var btnResendOtp: TextView
    private lateinit var authSavedAccountsWrap: View
    private lateinit var authSavedChipsRow: LinearLayout

    private lateinit var accountsSwitcherRow: LinearLayout
    private lateinit var tvActivePhone: TextView
    private lateinit var tvBalanceValue: TextView
    private lateinit var tvDataValidity: TextView
    private lateinit var tvHeroTitle: TextView
    private lateinit var tvHeroDesc: TextView
    private lateinit var tvHeroCountdown: TextView
    private lateinit var offersListContainer: LinearLayout
    private lateinit var tvSyncStatus: TextView
    private lateinit var tvVersionFooter: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        storage = StorageManager(this)
        currentConfig = storage.loadConfig()

        bindViews()
        setupListeners()
        applyConfigToUi(currentConfig)
        refreshScreenState()
        updatePendingLogsBadge()

        countdownHandler.post(countdownRunnable)
        fetchConfigAndSync()
    }

    override fun onResume() {
        super.onResume()
        fetchConfigAndSync()
    }

    override fun onDestroy() {
        countdownHandler.removeCallbacks(countdownRunnable)
        otpResendTimer?.cancel()
        mgmJob?.cancel()
        island.release()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun bindViews() {
        island = DynamicIslandController(
            findViewById(R.id.islandHost),
            findViewById(R.id.dynamicIsland),
            findViewById(R.id.islandDot),
            findViewById(R.id.islandProgress),
            findViewById(R.id.islandTitle),
            findViewById(R.id.islandSubtitle),
            findViewById(R.id.islandBadge)
        )

        contentColumn = findViewById(R.id.contentColumn)
        shimmerContainer = findViewById(R.id.shimmerContainer)
        authContainer = findViewById(R.id.authContainer)
        dashboardContainer = findViewById(R.id.dashboardContainer)
        maintenanceOverlay = findViewById(R.id.maintenanceOverlay)
        updateBanner = findViewById(R.id.updateBanner)
        tvAnnouncement = findViewById(R.id.tvAnnouncement)

        stepPhoneBox = findViewById(R.id.stepPhoneBox)
        stepOtpBox = findViewById(R.id.stepOtpBox)
        etPhone = findViewById(R.id.etPhone)
        etOtp = findViewById(R.id.etOtp)
        tvOtpTarget = findViewById(R.id.tvOtpTarget)
        btnResendOtp = findViewById(R.id.btnResendOtp)
        authSavedAccountsWrap = findViewById(R.id.authSavedAccountsWrap)
        authSavedChipsRow = findViewById(R.id.authSavedChipsRow)

        accountsSwitcherRow = findViewById(R.id.accountsSwitcherRow)
        tvActivePhone = findViewById(R.id.tvActivePhone)
        tvBalanceValue = findViewById(R.id.tvBalanceValue)
        tvDataValidity = findViewById(R.id.tvDataValidity)
        tvHeroTitle = findViewById(R.id.tvHeroTitle)
        tvHeroDesc = findViewById(R.id.tvHeroDesc)
        tvHeroCountdown = findViewById(R.id.tvHeroCountdown)
        offersListContainer = findViewById(R.id.offersListContainer)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvVersionFooter = findViewById(R.id.tvVersionFooter)

        tvVersionFooter.text = String.format(
            Locale.US, "%s v%s (Build %d) • %s",
            currentConfig.appName, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.DEV_TELEGRAM
        )
    }

    private fun setupListeners() {
        findViewById<View>(R.id.dynamicIsland).applyTactilePress {
            if (storage.getPendingLogs().isNotEmpty()) triggerManualSync() else showAccountsBottomSheet()
        }
        findViewById<View>(R.id.btnOpenUpdate).applyTactilePress { showUpdateBottomSheet() }
        findViewById<View>(R.id.btnRetryMaintenance).applyTactilePress { fetchConfigAndSync(true) }

        findViewById<View>(R.id.btnSendOtp).applyTactilePress {
            val phone = djezzyApi.formatLocal07(etPhone.text.toString())
            if (!phone.startsWith("07") || phone.length != 10) {
                Haptics.error(this)
                showResultSheet(false, "رقم غير صحيح", "أدخل رقم جيزي جزائري صحيح يبدأ بـ 07 ويتكون من 10 أرقام.")
                return@applyTactilePress
            }
            requestOtp(phone)
        }
        findViewById<View>(R.id.btnPasteOtp).applyTactilePress { pasteOtpFromClipboard() }
        findViewById<View>(R.id.btnVerifyOtp).applyTactilePress {
            val otp = etOtp.text.toString().filter { it.isDigit() }
            if (otp.length != 6) {
                Haptics.error(this)
                Toast.makeText(this, "الرمز يجب أن يتكون من 6 أرقام", Toast.LENGTH_SHORT).show()
                return@applyTactilePress
            }
            verifyOtpAndSave(pendingOtpPhone07, otp)
        }
        btnResendOtp.applyTactilePress {
            if (canResendOtp && pendingOtpPhone07.isNotBlank()) requestOtp(pendingOtpPhone07)
        }
        findViewById<View>(R.id.btnChangePhone).applyTactilePress { switchAuthStep(false) }

        findViewById<View>(R.id.btnManageAccounts).applyTactilePress { showAccountsBottomSheet() }
        findViewById<View>(R.id.btnRefreshBalance).applyTactilePress { refreshActiveBalance() }
        findViewById<View>(R.id.btnActivateMain).applyTactilePress { activateMainOfferNow() }
        findViewById<View>(R.id.btnRefreshConfig).applyTactilePress { fetchConfigAndSync(true) }
        findViewById<View>(R.id.btnForceSync).applyTactilePress { triggerManualSync() }
    }

    private fun refreshScreenState(forceAuthScreen: Boolean = false) {
        TransitionManager.beginDelayedTransition(contentColumn, AutoTransition().setDuration(240L))
        val active = storage.getActiveAccount()
        if (active == null || forceAuthScreen) {
            authContainer.visibility = View.VISIBLE
            dashboardContainer.visibility = View.GONE
            renderSavedChipsInAuth()
            island.render(IslandMode.IDLE, currentConfig.appName, "أضف رقم جيزي للبدء")
        } else {
            authContainer.visibility = View.GONE
            dashboardContainer.visibility = View.VISIBLE
            tvActivePhone.text = active.phone07
            tvBalanceValue.text = active.lastBalance
            tvDataValidity.text = active.lastValidity
            renderAccountSwitcherBar()
            updateCountdownDisplays()
            if (!isBusy && storage.getPendingLogs().isEmpty() && storage.getMainOfferCooldown(active.phone07) <= System.currentTimeMillis()) {
                island.render(IslandMode.IDLE, "نشط • ${active.phone07}", "اتصال مباشر بدون بروكسي")
            }
        }
    }

    private fun switchAuthStep(showOtp: Boolean) {
        TransitionManager.beginDelayedTransition(contentColumn, AutoTransition().setDuration(220L))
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
                if (!isActive) {
                    storage.setActivePhone(acc.phone07)
                    Haptics.success(this)
                    refreshScreenState(false)
                    island.render(IslandMode.SUCCESS, "تم التبديل إلى ${acc.phone07}", "جاهز للتفعيل الفوري")
                }
            }
            accountsSwitcherRow.addView(chip)
        }

        val addChip = TextView(this).apply {
            text = "+ رقم جديد"
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.neon_cyan))
            typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
            background = ContextCompat.getDrawable(context, R.drawable.bg_account_chip_idle)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }
        addChip.applyTactilePress {
            switchAuthStep(false)
            etPhone.setText("")
            etOtp.setText("")
            refreshScreenState(true)
        }
        accountsSwitcherRow.addView(addChip)
    }

    private fun createAccountChip(phone07: String, isActive: Boolean): TextView {
        return TextView(this).apply {
            text = phone07
            textDirection = View.TEXT_DIRECTION_LTR
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(context, if (isActive) R.color.white else R.color.text_secondary))
            typeface = ResourcesCompat.getFont(context, if (isActive) R.font.cairo_extrabold else R.font.cairo_bold)
            background = ContextCompat.getDrawable(context, if (isActive) R.drawable.bg_account_chip_active else R.drawable.bg_account_chip_idle)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }
    }

    private fun requestOtp(phone07: String) {
        if (isBusy) return
        setLoading(true, "جاري إرسال OTP إلى $phone07...")
        uiScope.launch {
            val result = withContext(Dispatchers.IO) { djezzyApi.sendOtp(phone07) }
            setLoading(false)
            if (result.success) {
                Haptics.success(this@MainActivity)
                pendingOtpPhone07 = phone07
                tvOtpTarget.text = "أدخل الرمز المرسل إلى $phone07"
                switchAuthStep(true)
                startOtpResendTimer()
                island.render(IslandMode.SUCCESS, "تم إرسال الرمز", phone07)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "فشل إرسال OTP", result.title)
                showResultSheet(false, result.title, result.message, result.rawBody)
            }
        }
    }

    private fun pasteOtpFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            Toast.makeText(this, "الحافظة فارغة", Toast.LENGTH_SHORT).show()
            return
        }
        val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        val match = Regex("\\d{6}").find(text) ?: Regex("\\d{4,6}").find(text)
        if (match != null) {
            etOtp.setText(match.value)
            etOtp.setSelection(match.value.length)
            Haptics.success(this)
            island.render(IslandMode.SUCCESS, "تم لصق الرمز ${match.value}", "اضغط تأكيد الدخول")
        } else {
            Haptics.error(this)
            Toast.makeText(this, "لا يوجد رمز رقمي في الحافظة", Toast.LENGTH_SHORT).show()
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
                btnResendOtp.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.neon_cyan))
            }
        }.start()
    }

    private fun verifyOtpAndSave(phone07: String, otp: String) {
        if (isBusy) return
        setLoading(true, "جاري التحقق من الرمز...")
        uiScope.launch {
            val result = withContext(Dispatchers.IO) { djezzyApi.verifyOtp(phone07, otp) }
            setLoading(false)
            if (result.success) {
                Haptics.success(this@MainActivity)
                otpResendTimer?.cancel()
                val msisdn = djezzyApi.normalizeMsisdn(phone07)
                storage.saveOrUpdateAccount(
                    AccountSession(phone07, msisdn, result.accessToken, result.refreshToken),
                    setActive = true
                )
                recordAndSyncLog(msisdn, "تسجيل دخول", "ناجح")
                refreshScreenState(false)
                island.render(IslandMode.SUCCESS, "مرحباً $phone07", "تم حفظ الجلسة بنجاح")
                refreshActiveBalance()
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "فشل التحقق", result.title)
                showResultSheet(false, result.title, result.message, result.rawBody)
            }
        }
    }

    private fun refreshActiveBalance() {
        val acc = storage.getActiveAccount() ?: return
        if (isBusy) return
        setLoading(true, "جاري فحص رصيد ${acc.phone07}...")
        uiScope.launch {
            val info = withContext(Dispatchers.IO) { djezzyApi.fetchBalance(acc.msisdn, acc.accessToken) }
            setLoading(false)
            if (info.success) {
                storage.updateAccountBalance(acc.phone07, info.mainBalance, info.validity)
                tvBalanceValue.text = info.mainBalance
                tvDataValidity.text = info.validity
                Haptics.success(this@MainActivity)
                island.render(IslandMode.SUCCESS, "الرصيد: ${info.mainBalance}", info.validity)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "تعذّر فحص الرصيد", "قد تحتاج لتجديد الجلسة")
                showResultSheet(false, "تعذّر جلب الرصيد", info.validity, info.rawDetails)
            }
        }
    }

    private fun activateMainOfferNow() {
        val acc = storage.getActiveAccount() ?: return
        if (isBusy) return
        val code = currentConfig.offerCode.ifBlank { "GIFTWALKWIN6GDAY" }
        val title = currentConfig.offerTitle
        setLoading(true, "جاري تفعيل $title...")
        uiScope.launch {
            val res = withContext(Dispatchers.IO) { djezzyApi.activateMainOffer(acc.msisdn, acc.accessToken, code, title) }
            setLoading(false)
            recordAndSyncLog(acc.msisdn, title, if (res.success) "ناجح" else "فاشل")
            if (res.success) {
                Haptics.success(this@MainActivity)
                val cooldownMs = currentConfig.cooldownHours.coerceAtLeast(1) * 3600_000L
                storage.setMainOfferCooldown(acc.phone07, System.currentTimeMillis() + cooldownMs)
                updateCountdownDisplays()
                island.render(IslandMode.SUCCESS, "تم تفعيل العرض!", title)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "لم يتم التفعيل", res.title)
            }
            showResultSheet(res.success, res.title, res.message, res.rawBody)
        }
    }

    private fun activateOfferItem(offer: OfferItem) {
        val acc = storage.getActiveAccount() ?: return
        if (offer.type == "mgm") {
            showMgmBottomSheet(offer)
            return
        }
        if (isBusy) return
        setLoading(true, "جاري تفعيل ${offer.name}...")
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
                island.render(IslandMode.SUCCESS, "تم التفعيل", offer.name)
            } else {
                Haptics.error(this@MainActivity)
                island.render(IslandMode.ERROR, "تعذّر التفعيل", offer.name)
            }
            showResultSheet(res.success, res.title, res.message, res.rawBody)
        }
    }

    private fun fetchConfigAndSync(showToast: Boolean = false) {
        uiScope.launch {
            val raw = withContext(Dispatchers.IO) { workerApi.fetchConfigRaw() }
            if (!raw.isNullOrBlank()) {
                storage.saveConfigJson(raw)
                currentConfig = storage.parseConfig(raw)
                applyConfigToUi(currentConfig)
                if (showToast) Toast.makeText(this@MainActivity, "تم تحديث قائمة العروض", Toast.LENGTH_SHORT).show()
            }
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

    private fun applyConfigToUi(cfg: AppConfig) {
        findViewById<TextView>(R.id.tvAuthBrand).text = cfg.appName
        tvHeroTitle.text = cfg.offerTitle
        tvHeroDesc.text = "الكود: ${cfg.offerCode} • تفعيل مباشر عبر Walk / Product"
        maintenanceOverlay.visibility = if (cfg.maintenance) View.VISIBLE else View.GONE

        if (cfg.announcement.isNotBlank()) {
            tvAnnouncement.visibility = View.VISIBLE
            tvAnnouncement.text = cfg.announcement
        } else {
            tvAnnouncement.visibility = View.GONE
        }

        val hasUpdate = cfg.apkUrl.isNotBlank() &&
            (cfg.latestVersionCode > BuildConfig.VERSION_CODE ||
                (cfg.latestVersion.isNotBlank() && cfg.latestVersion != BuildConfig.VERSION_NAME))
        if (hasUpdate) {
            updateBanner.visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvUpdateTitle).text = "تحديث جديد v${cfg.latestVersion} متوفر"
            findViewById<TextView>(R.id.tvUpdateSubtitle).text =
                cfg.updateNotes.ifBlank { "اضغط لتحميل النسخة الجديدة بدون حذف بياناتك" }
            if (cfg.forceUpdate) showUpdateBottomSheet()
        } else {
            updateBanner.visibility = View.GONE
        }

        renderDynamicOffers(cfg.offers)
    }

    private fun renderDynamicOffers(offers: List<OfferItem>) {
        offersListContainer.removeAllViews()
        val list = if (offers.isNotEmpty()) offers else AppConfig.defaultOffers()
        for (offer in list) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(context, R.drawable.bg_glass_card)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val titleTv = TextView(this).apply {
                text = offer.name
                textSize = 14.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            topRow.addView(titleTv)

            val priceTv = TextView(this).apply {
                text = offer.price.ifBlank { "مجاني" }
                textSize = 11f
                setTextColor(ContextCompat.getColor(context, if (offer.type == "mgm") R.color.neon_pink else R.color.neon_cyan))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
                background = ContextCompat.getDrawable(context, R.drawable.bg_badge_pill)
                setPadding(dp(10), dp(3), dp(10), dp(3))
            }
            topRow.addView(priceTv)
            card.addView(topRow)

            val actionBtn = TextView(this).apply {
                text = if (offer.type == "mgm") "فتح محرك الدعوات التلقائي MGM" else "تفعيل العرض الآن"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.white))
                typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
                background = ContextCompat.getDrawable(
                    context, if (offer.type == "mgm") R.drawable.bg_pill_3d_primary else R.drawable.bg_pill_3d_cyan
                )
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                    .apply { topMargin = dp(10) }
            }
            actionBtn.applyTactilePress { activateOfferItem(offer) }
            card.addView(actionBtn)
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
            Toast.makeText(this, "جميع السجلات متزامنة بالفعل", Toast.LENGTH_SHORT).show()
            return
        }
        island.render(IslandMode.LOADING, "جاري مزامنة ${pending.size} سجل...")
        LogSyncWorker.scheduleSync(this)
        uiScope.launch {
            val synced = withContext(Dispatchers.IO) { workerApi.sendLogsBatch(pending) }
            if (synced != null) {
                storage.removeSyncedLogs(synced)
                Haptics.success(this@MainActivity)
                island.render(IslandMode.SUCCESS, "تمت المزامنة بنجاح", "أُرسل ${synced.size} سجل للإدارة")
            } else {
                island.render(IslandMode.SYNC_PENDING, "بانتظار الإنترنت للمزامنة", "سيُرسل تلقائياً عبر WorkManager", pending.size.toString())
            }
            updatePendingLogsBadge()
        }
    }

    private fun updatePendingLogsBadge() {
        val count = storage.getPendingLogs().size
        tvSyncStatus.text = String.format(
            Locale.US, "السجلات المعلقة: %d (%s)",
            count, if (count == 0) "متزامن بالكامل" else "WorkManager جاهز بالخلفية"
        )
        if (!isBusy && count > 0) {
            island.render(IslandMode.SYNC_PENDING, "سجلات بانتظار المزامنة", "اضغط للمزامنة أو تُرسل تلقائياً", count.toString())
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

            tvHeroCountdown.text = "المتبقي: $formatted"
            tvHeroCountdown.setTextColor(ContextCompat.getColor(this, R.color.neon_purple))
            if (!isBusy && storage.getPendingLogs().isEmpty()) {
                island.render(IslandMode.COUNTDOWN, "العدّاد للتفعيل القادم", formatted, acc.phone07.takeLast(4))
            }
        } else {
            tvHeroCountdown.text = "جاهز للتفعيل"
            tvHeroCountdown.setTextColor(ContextCompat.getColor(this, R.color.neon_emerald))
        }
    }

    private fun showResultSheet(success: Boolean, title: String, message: String, technical: String = "") {
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_result, null)
        val badge = view.findViewById<TextView>(R.id.sheetStatusBadge)
        val tvTitle = view.findViewById<TextView>(R.id.sheetTitle)
        val tvMsg = view.findViewById<TextView>(R.id.sheetMessage)
        val tvTech = view.findViewById<TextView>(R.id.sheetTechnical)
        val btnClose = view.findViewById<View>(R.id.sheetBtnClose)
        val btnTech = view.findViewById<View>(R.id.sheetBtnToggleTech)

        badge.text = if (success) "نجاح العملية" else "تنبيه / خطأ"
        badge.setTextColor(ContextCompat.getColor(this, if (success) R.color.neon_emerald else R.color.neon_pink))
        tvTitle.text = title
        tvMsg.text = message

        if (technical.isBlank()) {
            btnTech.visibility = View.GONE
        } else {
            tvTech.text = technical.take(900)
            btnTech.applyTactilePress {
                tvTech.visibility = if (tvTech.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        btnClose.applyTactilePress { dialog.dismiss() }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showAccountsBottomSheet() {
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_accounts, null)
        val listWrap = view.findViewById<LinearLayout>(R.id.sheetAccountsList)
        val accounts = storage.getAccounts()
        val activePhone = storage.getActiveAccount()?.phone07

        if (accounts.isEmpty()) {
            listWrap.addView(TextView(this).apply {
                text = "لا توجد أرقام محفوظة حالياً."
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
        } else {
            for (acc in accounts) {
                val isCurrent = acc.phone07 == activePhone
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(context, if (isCurrent) R.drawable.bg_account_chip_active else R.drawable.bg_glass_card)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                }

                val infoCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                infoCol.addView(TextView(this).apply {
                    text = if (isCurrent) "${acc.phone07} (نشط)" else acc.phone07
                    textDirection = View.TEXT_DIRECTION_LTR
                    textSize = 15f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    typeface = ResourcesCompat.getFont(context, R.font.cairo_extrabold)
                })
                infoCol.addView(TextView(this).apply {
                    text = "الرصيد: ${acc.lastBalance}"
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                })
                row.addView(infoCol)

                val btnDel = TextView(this).apply {
                    text = "حذف"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.neon_pink))
                    typeface = ResourcesCompat.getFont(context, R.font.cairo_bold)
                    background = ContextCompat.getDrawable(context, R.drawable.bg_pill_3d_dark)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                }
                btnDel.applyTactilePress {
                    storage.removeAccount(acc.phone07)
                    dialog.dismiss()
                    refreshScreenState()
                }
                row.addView(btnDel)
                row.applyTactilePress {
                    storage.setActivePhone(acc.phone07)
                    Haptics.success(this)
                    dialog.dismiss()
                    refreshScreenState(false)
                }
                listWrap.addView(row)
            }
        }

        view.findViewById<View>(R.id.sheetBtnAddAccount).applyTactilePress {
            dialog.dismiss()
            switchAuthStep(false)
            etPhone.setText("")
            etOtp.setText("")
            refreshScreenState(true)
        }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showMgmBottomSheet(offer: OfferItem) {
        val acc = storage.getActiveAccount() ?: return
        val code = offer.code.ifBlank { "MGMBONUS1Go" }
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_mgm, null)
        val etTarget = view.findViewById<EditText>(R.id.etMgmTarget)
        val tvLog = view.findViewById<TextView>(R.id.tvMgmLog)
        val btnStart = view.findViewById<TextView>(R.id.btnStartMgm)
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
            island.render(IslandMode.LOADING, "محرك MGM يعمل...", "جاري فحص وتفعيل 1GB")

            mgmJob = uiScope.launch {
                appendLog("[1] محاولة تفعيل المكافأة مباشرة...")
                val direct = withContext(Dispatchers.IO) { djezzyApi.activateMgmReward(acc.msisdn, acc.accessToken, code) }
                var won = direct.success
                if (won) {
                    appendLog("OK -> تم تفعيل 1GB مباشرة!")
                } else {
                    val custom = djezzyApi.formatLocal07(etTarget.text.toString())
                    val targets = if (custom.startsWith("07") && custom.length == 10) {
                        listOf(custom)
                    } else {
                        List(6) { "07" + String.format(Locale.US, "%08d", Random.nextInt(10000000, 99999999)) }
                    }
                    for ((idx, targetPhone) in targets.withIndex()) {
                        if (!isActive) break
                        appendLog("[${idx + 1}/${targets.size}] دعوة $targetPhone ...")
                        val invited = withContext(Dispatchers.IO) { djezzyApi.sendMgmInvite(acc.msisdn, acc.accessToken, targetPhone) }
                        if (invited) {
                            appendLog("تم إرسال الدعوة -> تفعيل 1GB...")
                            delay(1100L)
                            val act = withContext(Dispatchers.IO) { djezzyApi.activateMgmReward(acc.msisdn, acc.accessToken, code) }
                            if (act.success) {
                                won = true
                                appendLog("SUCCESS -> تمت إضافة 1GB بنجاح!")
                                break
                            }
                        } else {
                            appendLog("تخطي $targetPhone...")
                        }
                        delay(700L)
                    }
                }

                btnStart.isEnabled = true
                btnStop.visibility = View.GONE
                recordAndSyncLog(acc.msisdn, offer.name, if (won) "ناجح" else "فاشل")
                if (won) {
                    Haptics.success(this@MainActivity)
                    island.render(IslandMode.SUCCESS, "تم تفعيل 1GB (MGM)", acc.phone07)
                } else {
                    Haptics.error(this@MainActivity)
                    appendLog("انتهت المحاولات — ربما استُنفد حد اليوم.")
                    island.render(IslandMode.ERROR, "لم تُفعّل مكافأة MGM", "استُنفد حد اليوم أو حاول لاحقاً")
                }
            }
        }

        btnStop.applyTactilePress {
            mgmJob?.cancel()
            btnStart.isEnabled = true
            btnStop.visibility = View.GONE
            appendLog("تم إيقاف المحرك يدوياً.")
            island.render(IslandMode.IDLE, currentConfig.appName, "تم إيقاف MGM")
        }

        dialog.setOnDismissListener { mgmJob?.cancel() }
        dialog.setContentView(view)
        dialog.show()
    }

    private fun showUpdateBottomSheet() {
        val dialog = BottomSheetDialog(this, R.style.Theme_AsomiBottomSheet)
        dialog.setCancelable(!currentConfig.forceUpdate)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_update, null)
        view.findViewById<TextView>(R.id.tvUpdateVersionBadge).text =
            String.format(Locale.US, "v%s -> v%s", BuildConfig.VERSION_NAME, currentConfig.latestVersion)
        view.findViewById<TextView>(R.id.tvUpdateNotes).text =
            currentConfig.updateNotes.ifBlank { "إصدار جديد متوفر بتحسينات مهمة. ثبّته مباشرة فوق النسخة الحالية." }

        val btnLater = view.findViewById<View>(R.id.btnLaterUpdate)
        if (currentConfig.forceUpdate) btnLater.visibility = View.GONE
        else btnLater.applyTactilePress { dialog.dismiss() }

        view.findViewById<View>(R.id.btnDownloadApk).applyTactilePress {
            val url = currentConfig.apkUrl
            if (url.isBlank()) {
                Toast.makeText(this, "رابط التحديث غير مضبوط في لوحة التحكم", Toast.LENGTH_SHORT).show()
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
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ASOMI-Djezzy-v${currentConfig.latestVersion}.apk")
            dm.enqueue(req)
            Haptics.success(this)
            Toast.makeText(this, "بدأ تحميل التحديث في شريط الإشعارات", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
        }
    }

    private fun setLoading(loading: Boolean, statusText: String = "") {
        isBusy = loading
        shimmerContainer.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading) island.render(IslandMode.LOADING, statusText.ifBlank { "جاري الاتصال بسيرفر جيزي..." })
    }

    private fun isInternetAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
