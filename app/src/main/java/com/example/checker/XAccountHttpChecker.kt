package com.example.checker

import com.example.model.AccountStatus
import com.example.model.SocialPlatform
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
 * Fast, concurrent-safe HTTP verifier for both X (Twitter) and Instagram usernames.
 * Resolves accounts via public endpoints/HTML metadata before falling back to WebView DOM inspection.
 */
class XAccountHttpChecker {

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val INSTAGRAM_APP_ID = "936619743392459"
        private const val CONNECT_TIMEOUT_MS = 4_500
        private const val READ_TIMEOUT_MS = 5_000
    }

    sealed interface HttpCheckOutcome {
        data class Definitive(val result: CheckProbeResult) : HttpCheckOutcome
        data class NeedsWebViewFallback(val takenConfirmed: Boolean, val reason: String) : HttpCheckOutcome
    }

    suspend fun checkAccount(username: String, platform: SocialPlatform): HttpCheckOutcome {
        return when (platform) {
            SocialPlatform.X -> checkXAccount(username)
            SocialPlatform.INSTAGRAM -> checkInstagramAccount(username)
        }
    }

    private suspend fun checkXAccount(username: String): HttpCheckOutcome = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(username, "UTF-8")

        coroutineScope {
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

    private suspend fun checkInstagramAccount(username: String): HttpCheckOutcome = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(username, "UTF-8")

        coroutineScope {
            val apiDeferred = async { queryInstagramWebProfileApi(username, encoded) }
            val pageDeferred = async { queryInstagramProfilePage(username, encoded) }

            val apiResult = apiDeferred.await()
            if (apiResult != null) {
                pageDeferred.cancel()
                return@coroutineScope HttpCheckOutcome.Definitive(apiResult)
            }

            val pageResult = pageDeferred.await()
            if (pageResult != null) {
                return@coroutineScope HttpCheckOutcome.Definitive(pageResult)
            }

            HttpCheckOutcome.NeedsWebViewFallback(
                takenConfirmed = false,
                reason = "Verify Instagram profile in WebView"
            )
        }
    }

    private fun queryInstagramWebProfileApi(username: String, encodedUsername: String): CheckProbeResult? {
        val url = "https://www.instagram.com/api/v1/users/web_profile_info/?username=$encodedUsername"
        val response = executeGet(
            urlString = url,
            extraHeaders = mapOf(
                "X-IG-App-ID" to INSTAGRAM_APP_ID,
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to "https://www.instagram.com/$encodedUsername/",
            )
        ) ?: return null

        if (response.code == 404) {
            return CheckProbeResult(AccountStatus.NOT_FOUND, "Sorry, this page isn't available")
        }
        if (response.code != 200 || response.body.isBlank()) return null

        return try {
            val json = JSONObject(response.body)
            val userObj = json.optJSONObject("data")?.optJSONObject("user")
            if (userObj != null) {
                val fullName = userObj.optString("full_name", "").trim()
                val isPrivate = userObj.optBoolean("is_private", false)
                val followers = userObj.optJSONObject("edge_followed_by")?.optInt("count", -1) ?: -1
                val detail = buildString {
                    if (fullName.isNotEmpty()) append(fullName) else append("@$username")
                    if (followers >= 0) {
                        append(" • $followers followers")
                    } else if (isPrivate) {
                        append(" • Private account")
                    } else {
                        append(" • Account exists")
                    }
                }
                CheckProbeResult(AccountStatus.EXISTS, detail)
            } else {
                val status = json.optString("status", "")
                val message = json.optString("message", "").lowercase()
                if (status == "fail" && message.contains("not found")) {
                    CheckProbeResult(AccountStatus.NOT_FOUND, "Sorry, this page isn't available")
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryInstagramProfilePage(username: String, encodedUsername: String): CheckProbeResult? {
        val url = "https://www.instagram.com/$encodedUsername/"
        val response = executeGet(
            urlString = url,
            extraHeaders = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "en-US,en;q=0.9",
            )
        ) ?: return null

        if (response.code == 404) {
            return CheckProbeResult(AccountStatus.NOT_FOUND, "Sorry, this page isn't available")
        }
        if (response.code != 200 || response.body.isBlank()) return null

        val lowerBody = response.body.lowercase()
        val finalUrlLower = response.finalUrl.lowercase()

        if (finalUrlLower.contains("/accounts/login")) {
            return null
        }

        if (lowerBody.contains("sorry, this page isn't available") ||
            lowerBody.contains("sorry, this page isn&#39;t available") ||
            lowerBody.contains("sorry, this page isn\\u2019t available") ||
            lowerBody.contains("<title>page not found")
        ) {
            return CheckProbeResult(AccountStatus.NOT_FOUND, "Sorry, this page isn't available")
        }

        val lowerHandle = username.lowercase()
        val hasOgHandle = lowerBody.contains("(@$lowerHandle)") ||
            lowerBody.contains("\"username\":\"$lowerHandle\"") ||
            lowerBody.contains("instagram.com/$lowerHandle/")
        val hasFollowerMeta = lowerBody.contains("followers") && lowerBody.contains("following")

        if (hasOgHandle && (hasFollowerMeta || lowerBody.contains("instagram photos and videos"))) {
            return CheckProbeResult(AccountStatus.EXISTS, "Account exists")
        }

        return null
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

    private data class HttpResult(val code: Int, val body: String, val finalUrl: String)

    private fun executeGet(
        urlString: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResult? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json, text/plain, */*")
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = connection.responseCode
            val finalUrl = connection.url?.toString().orEmpty()
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input)).readText()
            }.orEmpty()
            HttpResult(code, body, finalUrl)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
