package com.asomi.djezzy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class StorageManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "asomi_djezzy_pro_prefs"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_PHONE = "active_phone"
        private const val KEY_CONFIG = "cached_config_json"
        private const val KEY_PENDING_LOGS = "pending_logs"
        private const val KEY_COOLDOWNS = "cooldowns_json"
        private const val KEY_HAPTICS_ENABLED = "pref_haptics_enabled"
        private const val KEY_AUTO_BALANCE = "pref_auto_balance"
        private const val KEY_CONFIG_UPDATED_AT = "config_updated_at"
    }

    fun nowDZ(): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy, HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Algiers")
        return sdf.format(Date())
    }

    @Synchronized
    fun getAccounts(): List<AccountSession> {
        val raw = prefs.getString(KEY_ACCOUNTS, "[]") ?: "[]"
        val list = mutableListOf<AccountSession>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    AccountSession(
                        phone07 = o.optString("phone07"),
                        msisdn = o.optString("msisdn"),
                        accessToken = o.optString("accessToken"),
                        refreshToken = o.optString("refreshToken"),
                        lastBalance = o.optString("lastBalance", "-- DA"),
                        lastValidity = o.optString("lastValidity", "اضغط فحص الرصيد"),
                        savedAt = o.optLong("savedAt", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    @Synchronized
    fun saveOrUpdateAccount(account: AccountSession, setActive: Boolean = true) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.phone07 == account.phone07 }
        if (idx >= 0) current[idx] = account else current.add(0, account)
        persistAccounts(current)
        if (setActive) setActivePhone(account.phone07)
    }

    @Synchronized
    fun updateAccountBalance(phone07: String, balance: String, validity: String) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.phone07 == phone07 }
        if (idx >= 0) {
            current[idx] = current[idx].copy(lastBalance = balance, lastValidity = validity)
            persistAccounts(current)
        }
    }

    @Synchronized
    fun removeAccount(phone07: String) {
        val current = getAccounts().filterNot { it.phone07 == phone07 }
        persistAccounts(current)
        if (getActivePhone() == phone07) setActivePhone(current.firstOrNull()?.phone07 ?: "")
    }

    private fun persistAccounts(list: List<AccountSession>) {
        val arr = JSONArray()
        for (acc in list) {
            arr.put(JSONObject().apply {
                put("phone07", acc.phone07)
                put("msisdn", acc.msisdn)
                put("accessToken", acc.accessToken)
                put("refreshToken", acc.refreshToken)
                put("lastBalance", acc.lastBalance)
                put("lastValidity", acc.lastValidity)
                put("savedAt", acc.savedAt)
            })
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    fun getActivePhone(): String = prefs.getString(KEY_ACTIVE_PHONE, "") ?: ""

    fun setActivePhone(phone07: String) {
        prefs.edit().putString(KEY_ACTIVE_PHONE, phone07).apply()
    }

    fun getActiveAccount(): AccountSession? {
        val active = getActivePhone()
        val all = getAccounts()
        if (all.isEmpty()) return null
        return all.firstOrNull { it.phone07 == active } ?: all.first()
    }

    fun saveConfigJson(jsonString: String) {
        prefs.edit()
            .putString(KEY_CONFIG, jsonString)
            .putString(KEY_CONFIG_UPDATED_AT, nowDZ())
            .apply()
    }

    fun getLastConfigUpdatedLabel(): String {
        val raw = prefs.getString(KEY_CONFIG_UPDATED_AT, "") ?: ""
        return if (raw.isNotBlank()) "آخر تحديث: $raw" else "محفوظ محلياً"
    }

    fun loadConfig(): AppConfig {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return AppConfig()
        return parseConfig(raw)
    }

    fun parseConfig(raw: String): AppConfig {
        return try {
            val o = JSONObject(raw)
            val offersList = mutableListOf<OfferItem>()
            val offersArr = o.optJSONArray("offers")
            if (offersArr != null && offersArr.length() > 0) {
                for (i in 0 until offersArr.length()) {
                    val item = offersArr.getJSONObject(i)
                    offersList.add(
                        OfferItem(
                            id = item.optString("id", "o_$i"),
                            name = item.optString("name").ifBlank { item.optString("title", "عرض جيزي") },
                            code = item.optString("code", ""),
                            price = item.optString("price").ifBlank { item.optString("badge", "مجاني") },
                            type = item.optString("type", "prod")
                        )
                    )
                }
            }
            AppConfig(
                appName = o.optString("appName", "ASOMI Djezzy"),
                offerTitle = o.optString("offerTitle", "🔥 عرض اليوم الخاص (60GB)"),
                offerCode = o.optString("offerCode", "GIFTWALKWIN6GDAY"),
                announcement = o.optString("announcement", ""),
                maintenance = o.optBoolean("maintenance", false),
                latestVersion = o.optString("latestVersion", BuildConfig.VERSION_NAME),
                latestVersionCode = o.optInt("latestVersionCode", BuildConfig.VERSION_CODE),
                apkUrl = o.optString("apkUrl", ""),
                updateNotes = o.optString("updateNotes", ""),
                forceUpdate = o.optBoolean("forceUpdate", false),
                cooldownHours = o.optInt("cooldownHours", 168),
                offers = if (offersList.isNotEmpty()) offersList else AppConfig.defaultOffers()
            )
        } catch (_: Exception) {
            AppConfig()
        }
    }

    @Synchronized
    fun enqueueLog(phone: String, offer: String, status: String, offline: Boolean): PendingLog {
        val now = System.currentTimeMillis()
        val entry = PendingLog(
            id = "${now}_${(1000..9999).random()}",
            phone = phone,
            offer = offer,
            status = status,
            time = nowDZ(),
            createdAt = now,
            offlineSync = offline
        )
        val current = getPendingLogs().toMutableList()
        current.add(entry)
        val trimmed = if (current.size > 200) current.takeLast(200) else current
        persistPendingLogs(trimmed)
        return entry
    }

    @Synchronized
    fun getPendingLogs(): List<PendingLog> {
        val raw = prefs.getString(KEY_PENDING_LOGS, "[]") ?: "[]"
        val list = mutableListOf<PendingLog>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    PendingLog(
                        id = o.optString("id"),
                        phone = o.optString("phone"),
                        offer = o.optString("offer"),
                        status = o.optString("status"),
                        time = o.optString("time"),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        offlineSync = o.optBoolean("offlineSync", false)
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    @Synchronized
    fun removeSyncedLogs(ids: Set<String>) {
        val remaining = getPendingLogs().filterNot { ids.contains(it.id) }
        persistPendingLogs(remaining)
    }

    private fun persistPendingLogs(list: List<PendingLog>) {
        val arr = JSONArray()
        for (log in list) {
            arr.put(JSONObject().apply {
                put("id", log.id)
                put("phone", log.phone)
                put("offer", log.offer)
                put("status", log.status)
                put("time", log.time)
                put("createdAt", log.createdAt)
                put("offlineSync", log.offlineSync)
            })
        }
        prefs.edit().putString(KEY_PENDING_LOGS, arr.toString()).apply()
    }

    @Synchronized
    fun setMainOfferCooldown(phone07: String, targetEpochMillis: Long) {
        val obj = try { JSONObject(prefs.getString(KEY_COOLDOWNS, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        obj.put(phone07, targetEpochMillis)
        prefs.edit().putString(KEY_COOLDOWNS, obj.toString()).apply()
    }

    @Synchronized
    fun getMainOfferCooldown(phone07: String): Long {
        return try {
            JSONObject(prefs.getString(KEY_COOLDOWNS, "{}") ?: "{}").optLong(phone07, 0L)
        } catch (_: Exception) { 0L }
    }

    fun isHapticsEnabled(): Boolean = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
    }

    fun isAutoBalanceEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_BALANCE, true)

    fun setAutoBalanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BALANCE, enabled).apply()
    }
}
