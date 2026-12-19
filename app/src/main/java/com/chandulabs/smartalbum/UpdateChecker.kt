package com.chandulabs.smartalbum

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Looks for a newer Smart Album on GitHub. The only thing sent is an ordinary web request for the public release
 * list; no photos, no identifiers. It runs at most once a day and can be switched off in the Library tab.
 */
object UpdateChecker {
    class Info(val version: String, val url: String, val notes: String)
    private const val API = "https://api.github.com/repos/chandulabstech/smart-album/releases/latest"

    fun current(ctx: Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0" } catch (_: Throwable) { "1.0" }

    suspend fun latest(): Info? = withContext(Dispatchers.IO) {
        try {
            val c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000; c.setRequestProperty("Accept", "application/vnd.github+json"); c.setRequestProperty("User-Agent", "SmartAlbum-update-check")
            if (c.responseCode != 200) return@withContext null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Info(j.getString("tag_name").trim().trimStart('v', 'V'), j.getString("html_url"), j.optString("body", ""))
        } catch (_: Throwable) { null }
    }

    /** True when [a] is a higher version than [b], comparing numbers part by part (1.10 > 1.9). */
    fun newer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }; val y = b.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }; if (p != q) return p > q }
        return false
    }
}
