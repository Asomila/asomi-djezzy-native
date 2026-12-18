package com.asomi.djezzy

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class DjezzyApiClient {

    companion object {
        private const val CONSENT_JSON = "{\"consent-agreement\":[{\"marketing-notifications\":false}],\"is-consent\":true}"
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient = buildHttpClient()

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
            .retryOnConnectionFailure(true)
            .build()
    }

    fun normalizeMsisdn(phone07: String): String {
        val d = phone07.filter { it.isDigit() }
        return when {
            d.startsWith("213") -> d
            d.startsWith("0") -> "213" + d.substring(1)
            else -> "213$d"
        }
    }

    fun formatLocal07(input: String): String {
        val d = input.filter { it.isDigit() }
        return when {
            d.startsWith("2137") && d.length == 12 -> "0" + d.substring(3)
            d.startsWith("07") && d.length == 10 -> d
            d.startsWith("7") && d.length == 9 -> "0$d"
            else -> d
        }
    }

    private fun djRequest(url: String, bearer: String? = null): Request.Builder {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", BuildConfig.DJEZZY_USER_AGENT)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("accept-language", "fr")
        if (!bearer.isNullOrBlank()) b.header("Authorization", "Bearer $bearer")
        return b
    }

    fun sendOtp(phone07: String): ApiResult {
        val num = normalizeMsisdn(phone07)
        val url = "${BuildConfig.DJEZZY_BASE_URL}/oauth2/registration?msisdn=$num&client_id=${BuildConfig.DJEZZY_CLIENT_ID}&scope=smsotp"
        return try {
            val req = djRequest(url).post(CONSENT_JSON.toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                when (res.code) {
                    200, 201, 202 -> ApiResult(true, "تم إرسال رمز التحقق", "تم إرسال SMS إلى ${formatLocal07(num)} بنجاح.", res.code, body)
                    400 -> ApiResult(false, "رقم غير صالح", "تأكد أن الرقم تابع لشبكة جيزي (07).", res.code, body)
                    429 -> ApiResult(false, "حظر مؤقت", "تم إرسال عدة طلبات متتالية، جرّب بعد قليل.", res.code, body)
                    else -> ApiResult(false, "فشل إرسال OTP", "فشل الإرسال (HTTP ${res.code}).", res.code, body)
                }
            }
        } catch (e: Exception) {
            ApiResult(false, "تعذّر الاتصال بجيزي", "تأكد من تفعيل بيانات شريحة جيزي بدون VPN.", rawBody = e.message ?: e.toString())
        }
    }

    fun verifyOtp(phone07: String, otp: String): ApiResult {
        val num = normalizeMsisdn(phone07)
        val form = FormBody.Builder()
            .add("otp", otp.trim())
            .add("mobileNumber", num)
            .add("scope", "djezzyAppV2")
            .add("client_id", BuildConfig.DJEZZY_CLIENT_ID)
            .add("client_secret", BuildConfig.DJEZZY_CLIENT_SECRET)
            .add("grant_type", "mobile")
            .build()
        val req = Request.Builder()
            .url("${BuildConfig.DJEZZY_BASE_URL}/oauth2/token")
            .header("User-Agent", BuildConfig.DJEZZY_USER_AGENT)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(form)
            .build()

        return try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (res.code == 200) {
                    val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                    val tok = json.optString("access_token", "")
                    val ref = json.optString("refresh_token", "")
                    if (tok.isNotEmpty()) {
                        return ApiResult(true, "تم تسجيل الدخول بنجاح", "تم حفظ جلسة ${formatLocal07(num)} بأمان.", res.code, body, tok, ref)
                    }
                }
                ApiResult(false, "الرمز غير صحيح أو منتهي", "تحقق من رمز SMS المكوّن من 6 أرقام (HTTP ${res.code}).", res.code, body)
            }
        } catch (e: Exception) {
            ApiResult(false, "خطأ في الاتصال", "تعذّر الوصول لسيرفر جيزي.", rawBody = e.message ?: e.toString())
        }
    }

    fun fetchBalance(msisdn: String, token: String): BalanceInfo {
        val url = "${BuildConfig.DJEZZY_BASE_URL}/api/v1/subscribers/main-balance/$msisdn"
        return try {
            val req = djRequest(url, token).get().build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (res.code == 200) {
                    val root = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                    val data = root.optJSONObject("data")
                    val balRaw = data?.optString("mainBalance", "0") ?: "0"
                    val bal = balRaw.toDoubleOrNull() ?: (data?.optDouble("mainBalance", 0.0) ?: 0.0)
                    val due = data?.optInt("due", 0) ?: 0
                    BalanceInfo(true, String.format(Locale.US, "%.2f DA", bal), "الصلاحية المتبقية: $due يوم", body)
                } else {
                    BalanceInfo(false, "-- DA", "انتهت الجلسة أو تعذّر الجلب (HTTP ${res.code})", body)
                }
            }
        } catch (e: Exception) {
            BalanceInfo(false, "-- DA", "فشل الاتصال بسيرفر جيزي", e.message ?: e.toString())
        }
    }

    fun activateMainOffer(msisdn: String, token: String, code: String, label: String): ApiResult {
        val payload = JSONObject().put("packageCode", code).toString()
        var walkLog = ""
        try {
            val req1 = djRequest("${BuildConfig.DJEZZY_BASE_URL}/api/v1/services/walk/activate-reward/$msisdn", token)
                .post(payload.toRequestBody(jsonMedia)).build()
            client.newCall(req1).execute().use { r1 ->
                val b1 = r1.body?.string().orEmpty()
                if (r1.code in listOf(200, 201, 202)) {
                    return ApiResult(true, "تم تفعيل العرض بنجاح", "تم تفعيل $label على رقمك ${formatLocal07(msisdn)}.", r1.code, b1)
                }
                if (r1.code == 409) {
                    return ApiResult(false, "العرض مفعّل حالياً", "هذا العرض مفعّل مسبقاً أو لم تنته مهلته بعد.", r1.code, b1)
                }
                walkLog = "Walk HTTP ${r1.code}: $b1"
            }
        } catch (e: Exception) {
            walkLog = "Walk Error: ${e.message}"
        }

        val fb = activateProductOffer(msisdn, token, code, label)
        return fb.copy(rawBody = "$walkLog\n\nFallback (HTTP ${fb.httpCode}):\n${fb.rawBody}")
    }

    fun activateProductOffer(msisdn: String, token: String, code: String, label: String): ApiResult {
        val payload = JSONObject().put("packageCode", code).toString()
        val url = "${BuildConfig.DJEZZY_BASE_URL}/api/v1/subscribers/activate-product/$msisdn"
        return try {
            val req = djRequest(url, token).post(payload.toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                when (res.code) {
                    200, 201, 202 -> ApiResult(true, "تم التفعيل بنجاح", "تم تفعيل $label على رقمك ${formatLocal07(msisdn)}.", res.code, body)
                    409 -> ApiResult(false, "العرض مفعّل حالياً", "هذا العرض نشط بالفعل على شريحتك.", res.code, body)
                    else -> ApiResult(false, "فشل التفعيل", "تأكد من الرصيد أو أهلية الشريحة (HTTP ${res.code}).", res.code, body)
                }
            }
        } catch (e: Exception) {
            ApiResult(false, "تعذّر الاتصال بجيزي", "تأكد من تشغيل بيانات شريحة جيزي.", rawBody = e.message ?: e.toString())
        }
    }

    fun activateMgmReward(msisdn: String, token: String, code: String = "MGMBONUS1Go"): ApiResult {
        val payload = JSONObject().put("packageCode", code).toString()
        val url = "${BuildConfig.DJEZZY_BASE_URL}/api/v1/services/mgm/activate-reward/$msisdn"
        return try {
            val req = djRequest(url, token).post(payload.toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                val ok = res.code == 200 || body.lowercase(Locale.US).contains("successfully")
                if (ok) {
                    ApiResult(true, "تم تفعيل مكافأة 1GB", "تمت إضافة مكافأة MGM (1GB) لرقمك بنجاح!", res.code, body)
                } else {
                    ApiResult(false, "المكافأة غير جاهزة بعد", "HTTP ${res.code}", res.code, body)
                }
            }
        } catch (e: Exception) {
            ApiResult(false, "خطأ اتصال MGM", e.message ?: "تعذّر الاتصال", rawBody = e.toString())
        }
    }

    fun sendMgmInvite(msisdn: String, token: String, targetPhone07: String): Boolean {
        val target = normalizeMsisdn(targetPhone07)
        val invBody = JSONObject().put("msisdnReciever", target).toString()
        return try {
            val invReq = djRequest("${BuildConfig.DJEZZY_BASE_URL}/api/v1/services/mgm/send-invitation/$msisdn", token)
                .post(invBody.toRequestBody(jsonMedia)).build()
            val invCode = client.newCall(invReq).execute().use { it.code }
            if (invCode == 201) {
                try {
                    val regUrl = "${BuildConfig.DJEZZY_BASE_URL}/oauth2/registration?msisdn=$target&client_id=${BuildConfig.DJEZZY_CLIENT_ID}&scope=smsotp"
                    client.newCall(djRequest(regUrl).post(CONSENT_JSON.toRequestBody(jsonMedia)).build()).execute().close()
                } catch (_: Exception) {}
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
