package com.abdulasif.pdtstockscanner.data

import com.abdulasif.pdtstockscanner.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class FsDocSnapshot(
    val path: String,
    val data: JSONObject?,
    val rev: Long,
    val exists: Boolean,
    val unchanged: Boolean = false
)

/**
 * Native Kotlin client for the existing FHL Supabase RPC layer (public.fs_docs).
 * Uses ONLY the public publishable key from BuildConfig (never a service-role key).
 * No database schema or RLS changes are performed.
 */
class SupabaseClient(
    private val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val apiKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    val isConfigured: Boolean get() = baseUrl.startsWith("https://") && apiKey.isNotBlank()

    private suspend fun rpcRaw(name: String, args: JSONObject, timeoutSec: Long = 60): String =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IllegalStateException("Supabase client config missing")
            val reqBuilder = Request.Builder()
                .url("$baseUrl/rest/v1/rpc/$name")
                .addHeader("apikey", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(args.toString().toRequestBody(jsonMedia))
            // Mirror supabase-firestore-compat.js for public publishable/anon keys;
            // never send new sb_secret_ keys in Authorization header.
            if (!apiKey.startsWith("sb_secret_")) {
                reqBuilder.addHeader("Authorization", "Bearer $apiKey")
            }
            val client = if (timeoutSec != 60L) {
                http.newBuilder().readTimeout(timeoutSec, TimeUnit.SECONDS).build()
            } else http

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    val msg = try {
                        val obj = JSONObject(body)
                        obj.optString("message").ifBlank { obj.optString("error", "HTTP ${resp.code}") }
                    } catch (_: Exception) {
                        "HTTP ${resp.code}"
                    }
                    throw RuntimeException("$name failed: $msg")
                }
                body
            }
        }

    suspend fun getDoc(path: String, timeoutSec: Long = 30): FsDocSnapshot {
        val text = rpcRaw("fs_get", JSONObject().put("p", path), timeoutSec).trim()
        if (text.isEmpty() || text == "null") {
            return FsDocSnapshot(path, null, 0L, exists = false)
        }
        val obj = JSONObject(text)
        return FsDocSnapshot(
            path = path,
            data = obj.optJSONObject("data"),
            rev = obj.optLong("rev", 0L),
            exists = true
        )
    }

    suspend fun getIfChanged(path: String, knownRev: Long): FsDocSnapshot {
        val text = rpcRaw(
            "fs_get_if_changed",
            JSONObject().put("p", path).put("known_rev", knownRev),
            timeoutSec = 25
        ).trim()
        if (text.isEmpty() || text == "null") {
            return FsDocSnapshot(path, null, knownRev, exists = true, unchanged = true)
        }
        val obj = JSONObject(text)
        if (obj.optBoolean("missing", false)) {
            return FsDocSnapshot(path, null, 0L, exists = false)
        }
        return FsDocSnapshot(
            path = path,
            data = obj.optJSONObject("data"),
            rev = obj.optLong("rev", 0L),
            exists = true
        )
    }

    suspend fun setDoc(path: String, data: JSONObject, merge: Boolean = true) {
        rpcRaw(
            "fs_set",
            JSONObject()
                .put("p", path)
                .put("d", data)
                .put("do_merge", merge),
            timeoutSec = 90
        )
    }

    suspend fun updateDoc(path: String, dottedData: JSONObject) {
        val expanded = expandDotted(dottedData)
        rpcRaw("fs_update", JSONObject().put("p", path).put("d", expanded), timeoutSec = 90)
    }

    suspend fun deleteDoc(path: String) {
        rpcRaw("fs_delete", JSONObject().put("p", path), timeoutSec = 30)
    }

    suspend fun listCollection(prefix: String): List<FsDocSnapshot> {
        val text = rpcRaw("fs_list", JSONObject().put("p", prefix), timeoutSec = 45).trim()
        if (text.isEmpty() || text == "null") return emptyList()
        val arr = JSONArray(text)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    FsDocSnapshot(
                        path = obj.optString("path", ""),
                        data = obj.optJSONObject("data"),
                        rev = obj.optLong("rev", 0L),
                        exists = true
                    )
                )
            }
        }
    }

    companion object {
        fun deleteMark(): JSONObject = JSONObject().put("__fs_delete__", true)

        fun expandDotted(obj: JSONObject): JSONObject {
            val out = JSONObject()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.get(key)
                val parts = key.split('.')
                var cur = out
                for (i in 0 until parts.size - 1) {
                    val p = parts[i]
                    val existing = cur.optJSONObject(p)
                    if (existing == null || existing.optBoolean("__fs_delete__", false)) {
                        val next = JSONObject()
                        cur.put(p, next)
                        cur = next
                    } else {
                        cur = existing
                    }
                }
                cur.put(parts.last(), value)
            }
            return out
        }
    }
}
