package com.example.checker

import com.example.model.AccountStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fast, lightweight HTTP verifier for X (Twitter) usernames.
 * Uses official public X/Twitter syndication, username_available, and oEmbed endpoints
 * before falling back to WebView DOM inspection when needed.
 */
class XAccountHttpChecker {

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
    }

    sealed interface HttpCheckOutcome {
        data class Definitive(val result: CheckProbeResult) : HttpCheckOutcome
        data class NeedsWebViewFallback(val reason: String) : HttpCheckOutcome
    }

    suspend fun checkAccount(username: String): HttpCheckOutcome = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(username, "UTF-8")

        // 1. Check public syndication follow-button info endpoint
        val syndicationResult = querySyndication(username, encoded)
        if (syndicationResult != null) {
            return@withContext HttpCheckOutcome.Definitive(syndicationResult)
        }

        // 2. Check username availability endpoint
        val availabilityResult = queryUsernameAvailability(encoded)
        if (availabilityResult != null) {
            if (availabilityResult.status == AccountStatus.NOT_FOUND) {
                return@withContext HttpCheckOutcome.Definitive(availabilityResult)
            }
            // If taken/unavailable, confirm via oEmbed or WebView fallback
            if (availabilityResult.status == AccountStatus.EXISTS) {
                val oembedResult = queryOEmbed(encoded)
                if (oembedResult != null && oembedResult.status == AccountStatus.EXISTS) {
                    return@withContext HttpCheckOutcome.Definitive(oembedResult)
                }
                // Taken on API but not visible in public oEmbed -> could be suspended or protected;
                // let WebView inspect the actual x.com/username page.
                return@withContext HttpCheckOutcome.NeedsWebViewFallback("Verify protected/suspended state")
            }
        }

        // 3. Check oEmbed endpoint as positive confirmation for public accounts
        val oembedResult = queryOEmbed(encoded)
        if (oembedResult != null && oembedResult.status == AccountStatus.EXISTS) {
            return@withContext HttpCheckOutcome.Definitive(oembedResult)
        }

        HttpCheckOutcome.NeedsWebViewFallback("Inconclusive HTTP response")
    }

    private fun querySyndication(username: String, encodedUsername: String): CheckProbeResult? {
        val url = "https://cdn.syndication.twimg.com/widgets/followbutton/info.json?screen_names=$encodedUsername"
        val response = executeGet(url) ?: return null
        if (response.code != 200 || response.body.isBlank()) return null

        return try {
            val array = JSONArray(response.body)
            if (array.length() > 0) {
                val obj = array.optJSONObject(0) ?: return null
                val screenName = obj.optString("screen_name", "")
                val name = obj.optString("name", "").trim()
                val formattedFollowers = obj.optString("formatted_followers_count", "").trim()
                if (screenName.equals(username, ignoreCase = true) || name.isNotEmpty()) {
                    val detail = buildString {
                        if (name.isNotEmpty()) append(name) else append("@$username")
                        if (formattedFollowers.isNotEmpty()) {
                            append(" • ")
                            append(formattedFollowers)
                        } else {
                            append(" • Account exists")
                        }
                    }
                    CheckProbeResult(AccountStatus.EXISTS, detail)
                } else {
                    null
                }
            } else {
                // Empty array means not found OR suspended OR protected
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryUsernameAvailability(encodedUsername: String): CheckProbeResult? {
        val endpoints = listOf(
            "https://api.x.com/i/users/username_available.json?username=$encodedUsername",
            "https://api.twitter.com/i/users/username_available.json?username=$encodedUsername",
        )
        for (url in endpoints) {
            val response = executeGet(url) ?: continue
            if (response.code != 200 || response.body.isBlank()) continue
            try {
                val json = JSONObject(response.body)
                val valid = json.optBoolean("valid", false)
                val reason = json.optString("reason", "").lowercase()
                return when {
                    valid || reason == "available" -> {
                        CheckProbeResult(AccountStatus.NOT_FOUND, "This account doesn't exist")
                    }
                    reason == "improper_format" -> {
                        CheckProbeResult(AccountStatus.NOT_FOUND, "Invalid username format")
                    }
                    reason == "taken" -> {
                        CheckProbeResult(AccountStatus.EXISTS, "Account exists")
                    }
                    else -> null
                }
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    private fun queryOEmbed(encodedUsername: String): CheckProbeResult? {
        val url = "https://publish.twitter.com/oembed?url=https%3A%2F%2Fx.com%2F$encodedUsername"
        val response = executeGet(url) ?: return null
        if (response.code == 200 && response.body.isNotBlank()) {
            return try {
                val json = JSONObject(response.body)
                val authorName = json.optString("author_name", "").trim()
                val detail = if (authorName.isNotEmpty()) {
                    "$authorName • Account exists"
                } else {
                    "Account exists"
                }
                CheckProbeResult(AccountStatus.EXISTS, detail)
            } catch (_: Exception) {
                CheckProbeResult(AccountStatus.EXISTS, "Account exists")
            }
        }
        return null
    }

    private data class HttpResult(val code: Int, val body: String)

    private fun executeGet(urlString: String): HttpResult? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json, text/plain, */*")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input)).readText()
            }.orEmpty()
            HttpResult(code, body)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
