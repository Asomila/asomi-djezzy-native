package com.asomi.djezzy

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class MainActivity : AppCompatActivity() {

    companion object {
        private const val WORKER_BASE = "https://asomi-djezzy.saiflamine777.workers.dev"
        private const val DJ_BASE = "https://apim.djezzy.dz/mobile-api"
        private const val DJ_CLIENT_ID = "87pIExRhxBb3_wGsA5eSEfyATloa"
        private const val DJ_CLIENT_SECRET = "uf82p68Bgisp8Yg1Uz8Pf6_v1XYa"
        private const val USER_AGENT = "MobileApp/3.0.7"
        private const val CONSENT_JSON = "{\"consent-agreement\":[{\"marketing-notifications\":false}],\"is-consent\":true}"

        private const val PREFS = "asomi_djezzy_prefs"
        private const val KEY_TOKEN = "token"
        private const val KEY_PHONE = "phone"
        private const val KEY_CONFIG = "cached_config"
        private const val KEY_QUEUE = "pending_logs"
        private const val KEY_HIST = "local_history"
    }

    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private lateinit var http: OkHttpClient

    private lateinit var islandDot: View
    private lateinit var islandText: TextView
    private lateinit var syncBadge: TextView
    private lateinit var tabHome: LinearLayout
    private lateinit var tabHistory: LinearLayout
    private lateinit var navHome: TextView
    private lateinit var navHistory: TextView

    private lateinit var txtAppName: TextView
    private lateinit var txtAnnouncement: TextView
    private lateinit var txtMaintenance: TextView
    private lateinit var stepPhone: LinearLayout
    private lateinit var stepOtp: LinearLayout
    private lateinit var stepMenu: LinearLayout
    private lateinit var edtPhone: EditText
    private lateinit var edtOtp: EditText
    private lateinit var txtBalance: TextView
    private lateinit var txtDue: TextView
    private lateinit var txtMainOffer: TextView
    private lateinit var txtOffersHeader: TextView
    private lateinit var offersContainer: LinearLayout
    private lateinit var historyContainer: LinearLayout
    private lateinit var txtStatus: TextView

    private var token: String = ""
    private var phone: String = ""
    private var currentConfig: JSONObject = defaultConfig()
    @Volatile
    private var isSyncing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        http = buildHttpClient()
        bindViews()
        loadSavedState()
        setupListeners()
        renderConfig()
        updateSyncBadge()

        if (token.isNotEmpty() && phone.isNotEmpty()) {
            showMenuState()
        } else {
            showPhoneState()
        }

        refreshConfigAsync(false)
        syncPendingLogsAsync(false)
    }

    override fun onResume() {
        super.onResume()
        refreshConfigAsync(false)
        syncPendingLogsAsync(false)
    }

    private fun bindViews() {
        islandDot = findViewById(R.id.islandDot)
        islandText = findViewById(R.id.islandText)
        syncBadge = findViewById(R.id.syncBadge)
        tabHome = findViewById(R.id.tabHome)
        tabHistory = findViewById(R.id.tabHistory)
        navHome = findViewById(R.id.navHome)
        navHistory = findViewById(R.id.navHistory)

        txtAppName = findViewById(R.id.txtAppName)
        txtAnnouncement = findViewById(R.id.txtAnnouncement)
        txtMaintenance = findViewById(R.id.txtMaintenance)
        stepPhone = findViewById(R.id.stepPhone)
        stepOtp = findViewById(R.id.stepOtp)
        stepMenu = findViewById(R.id.stepMenu)
        edtPhone = findViewById(R.id.edtPhone)
        edtOtp = findViewById(R.id.edtOtp)
        txtBalance = findViewById(R.id.txtBalance)
        txtDue = findViewById(R.id.txtDue)
        txtMainOffer = findViewById(R.id.txtMainOffer)
        txtOffersHeader = findViewById(R.id.txtOffersHeader)
        offersContainer = findViewById(R.id.offersContainer)
        historyContainer = findViewById(R.id.historyContainer)
        txtStatus = findViewById(R.id.txtStatus)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnSendOtp).setOnClickListener { sendOtp() }
        findViewById<View>(R.id.btnVerifyOtp).setOnClickListener { verifyOtp() }
        findViewById<View>(R.id.btnChangePhone).setOnClickListener { showPhoneState() }
        findViewById<View>(R.id.btnCheckBalance).setOnClickListener { checkBalance() }
        findViewById<View>(R.id.btnMainOffer).setOnClickListener {
            val code = currentConfig.optString("offerCode", "GIFTWALKWIN6GDAY")
            val title = currentConfig.optString("offerTitle", "عرض اليوم")
            activateOffer("main", code, title)
        }
        findViewById<View>(R.id.btnLogout).setOnClickListener { logout() }
        findViewById<View>(R.id.btnManualSync).setOnClickListener {
            refreshConfigAsync(true)
            syncPendingLogsAsync(true)
        }
        navHome.setOnClickListener { switchTab(true) }
        navHistory.setOnClickListener { switchTab(false) }
    }

    private fun switchTab(isHome: Boolean) {
        tabHome.visibility = if (isHome) View.VISIBLE else View.GONE
        tabHistory.visibility = if (isHome) View.GONE else View.VISIBLE
        navHome.setBackgroundResource(if (isHome) R.drawable.bg_dock_active else 0)
        navHistory.setBackgroundResource(if (!isHome) R.drawable.bg_dock_active else 0)
        navHome.setTextColor(Color.parseColor(if (isHome) "#FFFFFF" else "#A1A1AA"))
        navHistory.setTextColor(Color.parseColor(if (!isHome) "#FFFFFF" else "#A1A1AA"))
        if (!isHome) renderLocalHistory()
    }

    private fun buildHttpClient(): OkHttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadSavedState() {
        val p = prefs()
        token = p.getString(KEY_TOKEN, "") ?: ""
        phone = p.getString(KEY_PHONE, "") ?: ""
        val cached = p.getString(KEY_CONFIG, null)
        if (!cached.isNullOrEmpty()) {
            try {
                currentConfig = JSONObject(cached)
            } catch (_: Exception) {
                currentConfig = defaultConfig()
            }
        }
    }

    private fun defaultConfig(): JSONObject {
        val offers = JSONArray()
        val list = listOf(
            arrayOf("mgm", "🎁 مكافأة 1GB (MGM)", "MGMBONUS1Go", "مجاني", "mgm"),
            arrayOf("o2", "⚡ 4GB (70 DA)", "BTLINTSPEEDDAY2Go", "70 DA", "prod"),
            arrayOf("o3", "🤝 5GB (90 DA)", "BTL500MBDAY", "90 DA", "prod"),
            arrayOf("o4", "🚀 10GB (300 DA)", "BTLINTSPEED300DA10GO", "300 DA", "prod"),
            arrayOf("o5", "💎 30GB (1000 DA)", "BTLINTSPEED1000DA30GO", "1000 DA", "prod"),
            arrayOf("o6", "👑 60GB (1500 DA)", "BTLINTSPEED1500DA60GO", "1500 DA", "prod"),
            arrayOf("o7", "👑 IMTIYAZ 800DA", "BTLHYBMONTHLY800DA", "800 DA", "prod"),
            arrayOf("o8", "👑 IMTIYAZ 1000DA", "BTLHYBMONTHLY1000DA", "1000 DA", "prod"),
            arrayOf("o9", "👑 IMTIYAZ 2000DA", "BTL2C2000", "2000 DA", "prod")
        )
        for (o in list) {
            offers.put(JSONObject().apply {
                put("id", o[0]); put("name", o[1]); put("code", o[2]); put("price", o[3]); put("type", o[4])
            })
        }
        return JSONObject().apply {
            put("appName", "ASOMI Djezzy")
            put("offerTitle", "🔥 عرض اليوم الخاص (60GB)")
            put("offerCode", "GIFTWALKWIN6GDAY")
            put("announcement", "اتصال مباشر بشبكة جيزي بدون بروكسي — يعمل بدون رصيد إنترنت!")
            put("maintenance", false)
            put("offers", offers)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeCircleDrawable(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(colorHex))
        }
    }

    private fun renderConfig() {
        txtAppName.text = currentConfig.optString("appName", "ASOMI Djezzy")
        val ann = currentConfig.optString("announcement", "")
        if (ann.isNotEmpty()) {
            txtAnnouncement.text = ann
            txtAnnouncement.visibility = View.VISIBLE
        } else {
            txtAnnouncement.visibility = View.GONE
        }

        val maint = currentConfig.optBoolean("maintenance", false)
        if (maint) {
            txtMaintenance.visibility = View.VISIBLE
            stepPhone.visibility = View.GONE
            stepOtp.visibility = View.GONE
            stepMenu.visibility = View.GONE
            return
        } else {
            txtMaintenance.visibility = View.GONE
        }

        txtMainOffer.text = currentConfig.optString("offerTitle", "🔥 عرض اليوم الخاص (60GB)")
        val offers = currentConfig.optJSONArray("offers") ?: JSONArray()
        txtOffersHeader.text = "باقي عروض جيزي المتوفرة (${offers.length()})"
        offersContainer.removeAllViews()

        val badgeColors = listOf("#7C3AED", "#16A34A", "#DB2777", "#0284C7")
        for (i in 0 until offers.length()) {
            val o = offers.optJSONObject(i) ?: continue
            val name = o.optString("name")
            val code = o.optString("code")
            val price = o.optString("price", "مجاني")
            val type = o.optString("type", "prod")

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_pill_btn)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(9) }
            }

            val icon = TextView(this).apply {
                text = if (type == "mgm") "🎁" else "📶"
                textSize = 15f
                gravity = Gravity.CENTER
                background = makeCircleDrawable(badgeColors[i % badgeColors.size])
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(10)
                }
            }

            val titleTv = TextView(this).apply {
                text = name
                setTextColor(Color.parseColor("#F4F4F5"))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val priceTv = TextView(this).apply {
                text = price
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 11.5f
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#18FFFFFF"))
                    cornerRadius = dp(99).toFloat()
                }
            }

            row.addView(icon)
            row.addView(titleTv)
            row.addView(priceTv)
            row.setOnClickListener { activateOffer(type, code, name) }
            offersContainer.addView(row)
        }
    }

    private fun showPhoneState() {
        if (currentConfig.optBoolean("maintenance", false)) return
        stepPhone.visibility = View.VISIBLE
        stepOtp.visibility = View.GONE
        stepMenu.visibility = View.GONE
        islandText.text = "ASOMI • اتصال مباشر DZ"
    }

    private fun showOtpState() {
        stepPhone.visibility = View.GONE
        stepOtp.visibility = View.VISIBLE
        stepMenu.visibility = View.GONE
    }

    private fun showMenuState() {
        if (currentConfig.optBoolean("maintenance", false)) return
        stepPhone.visibility = View.GONE
        stepOtp.visibility = View.GONE
        stepMenu.visibility = View.VISIBLE
        islandText.text = "نشط • $phone"
    }

    private fun showStatus(msg: String, type: String) {
        mainHandler.post {
            txtStatus.visibility = View.VISIBLE
            txtStatus.text = msg
            val bg = GradientDrawable().apply { cornerRadius = dp(14).toFloat() }
            when (type) {
                "ok" -> {
                    bg.setColor(Color.parseColor("#2A22C55E"))
                    bg.setStroke(dp(1), Color.parseColor("#7722C55E"))
                    txtStatus.setTextColor(Color.parseColor("#BBF7D0"))
                }
                "warn" -> {
                    bg.setColor(Color.parseColor("#2AF59E0B"))
                    bg.setStroke(dp(1), Color.parseColor("#77F59E0B"))
                    txtStatus.setTextColor(Color.parseColor("#FDE68A"))
                }
                else -> {
                    bg.setColor(Color.parseColor("#2AEF4444"))
                    bg.setStroke(dp(1), Color.parseColor("#77EF4444"))
                    txtStatus.setTextColor(Color.parseColor("#FECACA"))
                }
            }
            txtStatus.background = bg
        }
    }

    private fun formatMsisdn(p: String): String {
        val c = p.replace(Regex("\\D"), "")
        return when {
            c.startsWith("213") -> c
            c.startsWith("0") -> "213" + c.substring(1)
            else -> "213$c"
        }
    }

    private fun nowDZ(): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy, HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Algiers")
        return sdf.format(Date())
    }

    private fun djRequestBuilder(url: String, bearer: String? = null): Request.Builder {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("accept-language", "fr")
        if (!bearer.isNullOrEmpty()) {
            b.header("Authorization", "Bearer $bearer")
        }
        return b
    }

    private fun sendOtp() {
        val raw = edtPhone.text.toString().trim()
        if (!Regex("^07\\d{8}$").matches(raw)) {
            showStatus("أدخل رقم جيزي صحيح يبدأ بـ 07 (10 أرقام)", "err")
            return
        }
        showStatus("جاري إرسال رمز التحقق إلى $raw ...", "warn")
        executor.execute {
            try {
                val num = formatMsisdn(raw)
                val url = "$DJ_BASE/oauth2/registration?msisdn=$num&client_id=$DJ_CLIENT_ID&scope=smsotp"
                val body = CONSENT_JSON.toRequestBody(jsonMedia)
                val req = djRequestBuilder(url).post(body).build()
                http.newCall(req).execute().use { res ->
                    when (res.code) {
                        200, 201, 202 -> {
                            phone = raw
                            showStatus("تم إرسال رمز SMS بنجاح!", "ok")
                            mainHandler.post { showOtpState() }
                        }
                        400 -> showStatus("رقم غير صالح أو ليس من متعامل جيزي", "err")
                        429 -> showStatus("تم حظر إرسال الرمز مؤقتاً — جرّب بعد قليل", "err")
                        else -> showStatus("فشل إرسال الرمز (HTTP ${res.code})", "err")
                    }
                }
            } catch (e: Exception) {
                showStatus("تعذّر الاتصال بسيرفر جيزي: ${e.message?.take(60)}", "err")
            }
        }
    }

    private fun verifyOtp() {
        val otp = edtOtp.text.toString().trim()
        if (!Regex("^\\d{6}$").matches(otp)) {
            showStatus("الرمز يجب أن يتكون من 6 أرقام", "err")
            return
        }
        showStatus("جاري التحقق من الرمز...", "warn")
        executor.execute {
            try {
                val num = formatMsisdn(phone)
                val form = FormBody.Builder()
                    .add("otp", otp)
                    .add("mobileNumber", num)
                    .add("scope", "djezzyAppV2")
                    .add("client_id", DJ_CLIENT_ID)
                    .add("client_secret", DJ_CLIENT_SECRET)
                    .add("grant_type", "mobile")
                    .build()
                val req = Request.Builder()
                    .url("$DJ_BASE/oauth2/token")
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .post(form)
                    .build()
                http.newCall(req).execute().use { res ->
                    val txt = res.body?.string() ?: ""
                    if (res.code == 200) {
                        val tok = JSONObject(txt).optString("access_token", "")
                        if (tok.isNotEmpty()) {
                            token = tok
                            prefs().edit().putString(KEY_TOKEN, token).putString(KEY_PHONE, phone).apply()
                            showStatus("تم تسجيل الدخول بنجاح!", "ok")
                            mainHandler.post { showMenuState() }
                            enqueueLog(num, "تسجيل دخول", "ناجح")
                            return@execute
                        }
                    }
                    showStatus("الرمز غير صحيح أو منتهي (HTTP ${res.code})", "err")
                }
            } catch (e: Exception) {
                showStatus("خطأ في الاتصال بسيرفر جيزي: ${e.message?.take(60)}", "err")
            }
        }
    }

    private fun checkBalance() {
        showStatus("جاري فحص الرصيد...", "warn")
        executor.execute {
            try {
                val num = formatMsisdn(phone)
                val req = djRequestBuilder("$DJ_BASE/api/v1/subscribers/main-balance/$num", token).get().build()
                http.newCall(req).execute().use { res ->
                    if (res.code == 200) {
                        val data = JSONObject(res.body?.string() ?: "{}").optJSONObject("data")
                        val bal = data?.optDouble("mainBalance", 0.0) ?: 0.0
                        val due = data?.optInt("due", 0) ?: 0
                        mainHandler.post {
                            txtBalance.text = String.format(Locale.US, "%.2f DA", bal)
                            txtDue.text = "الصلاحية المتبقية: $due يوم"
                        }
                        showStatus("تم تحديث الرصيد بنجاح", "ok")
                    } else {
                        showStatus("تعذّر جلب الرصيد — ربما انتهت الجلسة (HTTP ${res.code})", "err")
                    }
                }
            } catch (e: Exception) {
                showStatus("فشل الاتصال بسيرفر جيزي", "err")
            }
        }
    }

    private fun activateOffer(type: String, code: String, label: String) {
        showStatus("جاري تفعيل $label ...", "warn")
        executor.execute {
            val num = formatMsisdn(phone)
            var ok = false
            var msg = "فشل التفعيل"
            try {
                val payload = JSONObject().put("packageCode", code).toString().toRequestBody(jsonMedia)
                when (type) {
                    "mgm" -> {
                        val r0 = http.newCall(
                            djRequestBuilder("$DJ_BASE/api/v1/services/mgm/activate-reward/$num", token).post(payload).build()
                        ).execute()
                        val t0 = r0.body?.string() ?: ""
                        val c0 = r0.code
                        r0.close()
                        if (c0 == 200 || t0.lowercase(Locale.US).contains("successfully")) {
                            ok = true
                            msg = "🎉 تم تفعيل $label بنجاح!"
                        } else {
                            showStatus("جاري تشغيل محرك الدعوات التلقائي لـ MGM...", "warn")
                            val rnd = SecureRandom()
                            for (attempt in 1..6) {
                                val sb = StringBuilder("2137")
                                repeat(8) { sb.append(rnd.nextInt(10)) }
                                val target = sb.toString()
                                val invBody = JSONObject().put("msisdnReciever", target).toString().toRequestBody(jsonMedia)
                                val invRes = http.newCall(
                                    djRequestBuilder("$DJ_BASE/api/v1/services/mgm/send-invitation/$num", token).post(invBody).build()
                                ).execute()
                                val invCode = invRes.code
                                invRes.close()
                                if (invCode == 201) {
                                    val regBody = CONSENT_JSON.toRequestBody(jsonMedia)
                                    try {
                                        http.newCall(
                                            djRequestBuilder("$DJ_BASE/oauth2/registration?msisdn=$target&client_id=$DJ_CLIENT_ID&scope=smsotp")
                                                .post(regBody).build()
                                        ).execute().close()
                                    } catch (_: Exception) {}
                                    Thread.sleep(1100)
                                    val actBody = JSONObject().put("packageCode", code).toString().toRequestBody(jsonMedia)
                                    val actRes = http.newCall(
                                        djRequestBuilder("$DJ_BASE/api/v1/services/mgm/activate-reward/$num", token).post(actBody).build()
                                    ).execute()
                                    val actTxt = actRes.body?.string() ?: ""
                                    val actCode = actRes.code
                                    actRes.close()
                                    if (actCode == 200 || actTxt.lowercase(Locale.US).contains("successfully")) {
                                        ok = true
                                        msg = "🎉 تم تفعيل $label بنجاح!"
                                        break
                                    }
                                }
                            }
                            if (!ok) msg = "فشل أو تم استنفاد حد مكافآت MGM لليوم"
                        }
                    }
                    "main" -> {
                        val r1 = http.newCall(
                            djRequestBuilder("$DJ_BASE/api/v1/services/walk/activate-reward/$num", token).post(payload).build()
                        ).execute()
                        val c1 = r1.code
                        r1.close()
                        if (c1 in listOf(200, 201, 202)) {
                            ok = true
                            msg = "🎉 تم تفعيل $label بنجاح!"
                        } else if (c1 == 409) {
                            msg = "العرض مفعّل حالياً أو لم تنته مهلته"
                        } else {
                            val p2 = JSONObject().put("packageCode", code).toString().toRequestBody(jsonMedia)
                            val r2 = http.newCall(
                                djRequestBuilder("$DJ_BASE/api/v1/subscribers/activate-product/$num", token).post(p2).build()
                            ).execute()
                            val c2 = r2.code
                            r2.close()
                            if (c2 in listOf(200, 201, 202)) {
                                ok = true
                                msg = "🎉 تم تفعيل $label بنجاح!"
                            } else {
                                msg = if (c2 == 409) "العرض مفعّل حالياً" else "فشل التفعيل (HTTP $c2)"
                            }
                        }
                    }
                    else -> {
                        val r = http.newCall(
                            djRequestBuilder("$DJ_BASE/api/v1/subscribers/activate-product/$num", token).post(payload).build()
                        ).execute()
                        val c = r.code
                        r.close()
                        ok = c in listOf(200, 201, 202)
                        msg = if (ok) "🎉 تم تفعيل $label بنجاح!" else "فشل التفعيل — تأكد من الرصيد (HTTP $c)"
                    }
                }
                showStatus(msg, if (ok) "ok" else "err")
                enqueueLog(num, label, if (ok) "ناجح" else "فاشل")
            } catch (e: Exception) {
                showStatus("تعذّر الاتصال المباشر بجيزي: ${e.message?.take(60)}", "err")
            }
        }
    }

    private fun logout() {
        token = ""
        phone = ""
        prefs().edit().remove(KEY_TOKEN).remove(KEY_PHONE).apply()
        showPhoneState()
        showStatus("تم تسجيل الخروج بنجاح", "ok")
    }

    private fun getJsonArray(key: String): JSONArray {
        val raw = prefs().getString(key, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun enqueueLog(num: String, offer: String, status: String) {
        val id = "${System.currentTimeMillis()}_${(1000..9999).random()}"
        val entry = JSONObject().apply {
            put("id", id)
            put("phone", num)
            put("offer", offer)
            put("status", status)
            put("time", nowDZ())
            put("offlineSync", false)
        }

        val hist = getJsonArray(KEY_HIST)
        val newHist = JSONArray().apply { put(entry) }
        for (i in 0 until minOf(hist.length(), 39)) newHist.put(hist.get(i))

        val queue = getJsonArray(KEY_QUEUE)
        queue.put(entry)

        prefs().edit()
            .putString(KEY_HIST, newHist.toString())
            .putString(KEY_QUEUE, queue.toString())
            .apply()

        mainHandler.post { updateSyncBadge() }

        syncPendingLogsAsync(false)
        mainHandler.postDelayed({ syncPendingLogsAsync(false) }, 6000)
        mainHandler.postDelayed({ syncPendingLogsAsync(false) }, 18000)
        mainHandler.postDelayed({ syncPendingLogsAsync(false) }, 40000)
    }

    private fun updateSyncBadge() {
        val count = getJsonArray(KEY_QUEUE).length()
        if (count > 0) {
            islandDot.background = makeCircleDrawable("#F59E0B")
            syncBadge.visibility = View.VISIBLE
            syncBadge.text = "معلّق: $count"
            syncBadge.background = GradientDrawable().apply {
                setColor(Color.parseColor("#33F59E0B"))
                setStroke(dp(1), Color.parseColor("#66F59E0B"))
                cornerRadius = dp(99).toFloat()
            }
        } else {
            islandDot.background = makeCircleDrawable("#22C55E")
            syncBadge.visibility = View.GONE
        }
    }

    private fun syncPendingLogsAsync(manual: Boolean) {
        if (isSyncing) return
        val queue = getJsonArray(KEY_QUEUE)
        if (queue.length() == 0) {
            if (manual) showStatus("كل السجلات متزامنة بالفعل!", "ok")
            return
        }
        isSyncing = true
        executor.execute {
            try {
                val nowMs = System.currentTimeMillis()
                val items = JSONArray()
                for (i in 0 until queue.length()) {
                    val obj = JSONObject(queue.getJSONObject(i).toString())
                    val ts = obj.optString("id").substringBefore("_").toLongOrNull() ?: nowMs
                    if (nowMs - ts > 4000) obj.put("offlineSync", true)
                    items.put(obj)
                }
                val body = JSONObject().put("items", items).toString().toRequestBody(jsonMedia)
                val req = Request.Builder().url("$WORKER_BASE/api/logs/batch").post(body).build()
                http.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val resp = JSONObject(res.body?.string() ?: "{}")
                        val synced = resp.optJSONArray("syncedIds") ?: JSONArray()
                        val done = HashSet<String>()
                        for (i in 0 until synced.length()) done.add(synced.optString(i))

                        val latest = getJsonArray(KEY_QUEUE)
                        val remaining = JSONArray()
                        for (i in 0 until latest.length()) {
                            val item = latest.getJSONObject(i)
                            if (!done.contains(item.optString("id"))) remaining.put(item)
                        }
                        prefs().edit().putString(KEY_QUEUE, remaining.toString()).apply()
                        mainHandler.post {
                            updateSyncBadge()
                            if (tabHistory.visibility == View.VISIBLE) renderLocalHistory()
                        }
                        if (manual) showStatus("تمت مزامنة ${done.size} سجل بنجاح!", "ok")
                    } else if (manual) {
                        showStatus("لا يوجد إنترنت حالياً — السجلات محفوظة بأمان", "warn")
                    }
                }
            } catch (_: Exception) {
                if (manual) showStatus("لا يوجد إنترنت حالياً — ستتم المزامنة تلقائياً لاحقاً", "warn")
            } finally {
                isSyncing = false
            }
        }
    }

    private fun refreshConfigAsync(manual: Boolean) {
        executor.execute {
            try {
                val req = Request.Builder().url("$WORKER_BASE/api/config").get().build()
                http.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val txt = res.body?.string() ?: return@execute
                        val fresh = JSONObject(txt)
                        if (fresh.has("appName")) {
                            currentConfig = fresh
                            prefs().edit().putString(KEY_CONFIG, fresh.toString()).apply()
                            mainHandler.post { renderConfig() }
                            if (manual) showStatus("تم تحديث قائمة العروض بنجاح", "ok")
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun renderLocalHistory() {
        historyContainer.removeAllViews()
        val hist = getJsonArray(KEY_HIST)
        val queue = getJsonArray(KEY_QUEUE)
        val pendingIds = HashSet<String>()
        for (i in 0 until queue.length()) pendingIds.add(queue.getJSONObject(i).optString("id"))

        if (hist.length() == 0) {
            val empty = TextView(this).apply {
                text = "لا توجد عمليات مسجّلة على هذا الجهاز بعد."
                setTextColor(Color.parseColor("#A1A1AA"))
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, dp(20))
            }
            historyContainer.addView(empty)
            return
        }

        for (i in 0 until hist.length()) {
            val item = hist.getJSONObject(i)
            val isPending = pendingIds.contains(item.optString("id"))
            val status = item.optString("status")

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#0DFFFFFF"))
                    setStroke(dp(1), Color.parseColor("#18FFFFFF"))
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            left.addView(TextView(this).apply {
                text = item.optString("offer")
                setTextColor(Color.WHITE)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            })
            left.addView(TextView(this).apply {
                text = "${item.optString("phone")} • ${item.optString("time")}"
                setTextColor(Color.parseColor("#A1A1AA"))
                textSize = 11f
            })

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            right.addView(TextView(this).apply {
                text = status
                setTextColor(Color.parseColor(if (status == "ناجح") "#86EFAC" else "#FCA5A5"))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
            })
            right.addView(TextView(this).apply {
                text = if (isPending) "⏳ بانتظار النت" else "☁️ تمت المزامنة"
                setTextColor(Color.parseColor(if (isPending) "#FDE68A" else "#94A3B8"))
                textSize = 10.5f
            })

            box.addView(left)
            box.addView(right)
            historyContainer.addView(box)
        }
    }
}
