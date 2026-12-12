package com.example.checker

import com.example.model.AccountStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fast, concurrent-safe HTTP verifier for X (Twitter) usernames.
 * Queries syndication, username_available, and oEmbed in parallel so each check
 * resolves in ~150-400ms without hitting WebView guest-session limits.
 */
class XAccountHttpChecker {

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 4_500
        private const val READ_TIMEOUT_MS = 5_000
    }

    sealed interface HttpCheckOutcome {
        data class Definitive(val result: CheckProbeResult) : HttpCheckOutcome
        data class NeedsWebViewFallback(val takenConfirmed: Boolean, val reason: String) : HttpCheckOutcome
    }

    suspend fun checkAccount(username: String): HttpCheckOutcome = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(username, "UTF-8")

        coroutineScope {
            // Query syndication, availability, and oEmbed concurrently for maximum speed
            val syndicationDeferred = async { querySyndication(username, encoded) }
            val availabilityDeferred = async { queryUsernameAvailability(encoded) }
            val oembedDeferred = async { queryOEmbed(encoded) }

            val syndication = syndicationDeferred.await()
            if (syndication != null && syndication.status == AccountStatus.EXISTS) {
                availabilityDeferred.cancel()
                oembedDeferred.cancel()
                return@coroutineScope HttpCheckOutcome.Definitive(syndication)
            }

            val availability = availabilityDeferred.await()
            if (availability != null && availability.status == AccountStatus.NOT_FOUND) {
                oembedDeferred.cancel()
                return@coroutineScope HttpCheckOutcome.Definitive(availability)
            }

            val oembed = oembedDeferred.await()
            if (oembed != null && oembed.status == AccountStatus.EXISTS) {
                return@coroutineScope HttpCheckOutcome.Definitive(oembed)
            }

            val takenConfirmed = availability?.status == AccountStatus.EXISTS
            HttpCheckOutcome.NeedsWebViewFallback(
                takenConfirmed = takenConfirmed,
                reason = if (takenConfirmed) "Verify private/suspended state" else "Inconclusive HTTP response"
            )
        }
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
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryUsernameAvailability(encodedUsername: String): CheckProbeResult? {
        val endpoints = listOf(
            "https://api.x.com/i/users/username_available.json?username=$encodedUsername",
            "https://x.com/i/api/1.1/users/username_available.json?username=$encodedUsername",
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
