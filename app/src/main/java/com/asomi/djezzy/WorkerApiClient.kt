package com.asomi.djezzy

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class WorkerApiClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun fetchConfigRaw(): String? {
        val req = Request.Builder()
            .url("${BuildConfig.WORKER_BASE_URL}/api/config")
            .get()
            .header("Accept", "application/json")
            .header("X-App-Version", BuildConfig.VERSION_NAME)
            .build()
        return try {
            client.newCall(req).execute().use { res ->
                if (res.isSuccessful) res.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sendLogsBatch(logs: List<PendingLog>): Set<String>? {
        if (logs.isEmpty()) return emptySet()
        val nowMs = System.currentTimeMillis()
        val arr = JSONArray()
        for (log in logs) {
            arr.put(JSONObject().apply {
                put("id", log.id)
                put("phone", log.phone)
                put("offer", log.offer)
                put("status", log.status)
                put("time", log.time)
                put("offlineSync", log.offlineSync || (nowMs - log.createdAt > 4000L))
            })
        }
        val payload = JSONObject().put("items", arr).toString()
        val req = Request.Builder()
            .url("${BuildConfig.WORKER_BASE_URL}/api/logs/batch")
            .post(payload.toRequestBody(jsonMedia))
            .header("Accept", "application/json")
            .build()

        return try {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string().orEmpty()
                val resp = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                val synced = resp.optJSONArray("syncedIds") ?: return logs.map { it.id }.toSet()
                val set = HashSet<String>()
                for (i in 0 until synced.length()) set.add(synced.optString(i))
                set
            }
        } catch (_: Exception) {
            null
        }
    }
}
