package com.example.checker

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.model.AccountStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

data class CheckProbeResult(
    val status: AccountStatus,
    val detail: String,
)

class XAccountWebViewEngine(context: Context) {

    private val _pageProgress = MutableStateFlow(0)
    val pageProgress: StateFlow<Int> = _pageProgress.asStateFlow()

    private val _currentUrl = MutableStateFlow("https://x.com")
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    @Volatile
    private var pageStarted = false

    @Volatile
    private var pageFinished = false

    @Volatile
    private var mainFrameError: String? = null

    @Volatile
    private var activeLoadToken: Long = 0L

    val webView: WebView = createConfiguredWebView(context.applicationContext)

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(appContext: Context): WebView {
        return WebView(appContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                loadsImagesAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                // Use standard Mobile Chrome UA so x.com renders the normal mobile profile view
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }

            val webViewInstance = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webViewInstance, true)
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    _pageProgress.value = newProgress
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    pageStarted = true
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        _currentUrl.value = url
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        pageFinished = true
                        _currentUrl.value = url
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Network error"
                        mainFrameError = desc
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?,
                ) {
                    handler?.cancel()
                    mainFrameError = "SSL verification failed"
                }
            }
        }
    }

    suspend fun checkAccount(username: String, timeoutMs: Long = 15_000L): CheckProbeResult {
        val targetUrl = "https://x.com/$username"
        val loadToken = System.nanoTime()

        withContext(Dispatchers.Main) {
            activeLoadToken = loadToken
            pageStarted = false
            pageFinished = false
            mainFrameError = null
            _pageProgress.value = 0
            _currentUrl.value = targetUrl
            webView.stopLoading()
            // Clear previous DOM text before starting the next navigation
            webView.evaluateJavascript(
                "if(document && document.body){document.body.innerHTML='';}",
                null
            )
            webView.loadUrl(targetUrl)
        }

        val startTime = System.currentTimeMillis()
        // Allow initial navigation & old-page teardown before inspecting DOM
        delay(800L)

        var loginWallSeenCount = 0

        while (System.currentTimeMillis() - startTime < timeoutMs) {
            val frameError = mainFrameError
            if (frameError != null) {
                return CheckProbeResult(AccountStatus.ERROR, frameError)
            }

            if (pageStarted || pageFinished) {
                val probe = evaluateDom(username)
                when (probe.status) {
                    AccountStatus.EXISTS,
                    AccountStatus.NOT_FOUND,
                    AccountStatus.SUSPENDED,
                    AccountStatus.ERROR -> return probe

                    AccountStatus.CHECKING -> {
                        if (probe.detail == "__LOGIN_WALL__") {
                            loginWallSeenCount++
                            if (loginWallSeenCount >= 4) {
                                return CheckProbeResult(
                                    AccountStatus.ERROR,
                                    "Login prompt shown by X"
                                )
                            }
                        }
                    }

                    AccountStatus.QUEUED -> Unit
                }
            }

            delay(350L)
        }

        return CheckProbeResult(
            status = AccountStatus.ERROR,
            detail = "Timed out loading x.com/$username"
        )
    }

    suspend fun stopCurrentLoad() {
        withContext(Dispatchers.Main) {
            webView.stopLoading()
        }
    }

    fun destroy() {
        webView.stopLoading()
        webView.destroy()
    }

    private suspend fun evaluateDom(targetUsername: String): CheckProbeResult =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val escapedUser = JSONObject.quote("@${targetUsername.lowercase()}")
                val escapedHandleOnly = JSONObject.quote(targetUsername.lowercase())
                val script = """
                    (function() {
                      try {
                        var href = (window.location.href || "").toLowerCase();
                        if (!href || href === "about:blank") {
                          return JSON.stringify({ status: "LOADING", detail: "Navigating" });
                        }
                        var path = (window.location.pathname || "").toLowerCase();
                        var title = document.title || "";
                        var bodyText = document.body ? (document.body.innerText || "") : "";
                        var lowerText = bodyText.toLowerCase();

                        if (!bodyText || bodyText.trim().length < 5) {
                          return JSON.stringify({ status: "LOADING", detail: "Rendering" });
                        }

                        if (lowerText.indexOf("this account doesn\u2019t exist") !== -1 ||
                            lowerText.indexOf("this account doesn't exist") !== -1 ||
                            lowerText.indexOf("account doesn\u2019t exist") !== -1 ||
                            lowerText.indexOf("account doesn't exist") !== -1) {
                          return JSON.stringify({ status: "NOT_FOUND", detail: "This account doesn't exist" });
                        }

                        if (lowerText.indexOf("account suspended") !== -1) {
                          return JSON.stringify({ status: "SUSPENDED", detail: "Account suspended" });
                        }

                        if (lowerText.indexOf("rate limit exceeded") !== -1) {
                          return JSON.stringify({ status: "ERROR", detail: "Rate limit exceeded" });
                        }

                        if (lowerText.indexOf("something went wrong") !== -1 &&
                            lowerText.indexOf("try reloading") !== -1) {
                          return JSON.stringify({ status: "ERROR", detail: "X failed to load profile" });
                        }

                        var targetAt = $escapedUser;
                        var targetHandle = $escapedHandleOnly;
                        var onTargetPath = path.indexOf("/" + targetHandle) === 0;
                        var userNameEl = document.querySelector('[data-testid="UserName"]');
                        var primaryCol = document.querySelector('[data-testid="primaryColumn"]');
                        var followBtn = document.querySelector('[data-testid$="-follow"], [data-testid="userActions"]');
                        var titleLower = title.toLowerCase();
                        var hasHandleInTitle = titleLower.indexOf(targetAt) !== -1;
                        var hasFollowStats = lowerText.indexOf("followers") !== -1 && lowerText.indexOf("following") !== -1;
                        var hasProtected = lowerText.indexOf("these posts are protected") !== -1;

                        if (onTargetPath && (userNameEl || followBtn || hasProtected || (primaryCol && (hasHandleInTitle || hasFollowStats)))) {
                          var displayName = "";
                          if (userNameEl) {
                            var lines = (userNameEl.innerText || "").split("\n");
                            if (lines.length > 0) {
                              displayName = lines[0].trim();
                            }
                          }
                          var info = displayName ? (displayName + " • Account exists") : "Account exists";
                          return JSON.stringify({ status: "EXISTS", detail: info });
                        }

                        if (path.indexOf("/i/flow/login") !== -1 || path.indexOf("/login") !== -1) {
                          return JSON.stringify({ status: "LOGIN_WALL", detail: "__LOGIN_WALL__" });
                        }

                        return JSON.stringify({ status: "LOADING", detail: "Waiting for X" });
                      } catch (e) {
                        return JSON.stringify({ status: "LOADING", detail: "" });
                      }
                    })();
                """.trimIndent()

                webView.evaluateJavascript(script) { raw ->
                    if (!cont.isActive) return@evaluateJavascript
                    val parsed = parseProbeResponse(raw)
                    cont.resume(parsed)
                }
            }
        }

    private fun parseProbeResponse(raw: String?): CheckProbeResult {
        if (raw.isNullOrBlank() || raw == "null") {
            return CheckProbeResult(AccountStatus.CHECKING, "")
        }
        return try {
            val unwrapped = JSONTokener(raw).nextValue()
            val json = when (unwrapped) {
                is String -> JSONObject(unwrapped)
                is JSONObject -> unwrapped
                else -> return CheckProbeResult(AccountStatus.CHECKING, "")
            }
            val statusStr = json.optString("status", "LOADING")
            val detail = json.optString("detail", "")
            when (statusStr) {
                "EXISTS" -> CheckProbeResult(AccountStatus.EXISTS, detail)
                "NOT_FOUND" -> CheckProbeResult(AccountStatus.NOT_FOUND, detail)
                "SUSPENDED" -> CheckProbeResult(AccountStatus.SUSPENDED, detail)
                "ERROR" -> CheckProbeResult(AccountStatus.ERROR, detail)
                "LOGIN_WALL" -> CheckProbeResult(AccountStatus.CHECKING, "__LOGIN_WALL__")
                else -> CheckProbeResult(AccountStatus.CHECKING, detail)
            }
        } catch (_: Exception) {
            CheckProbeResult(AccountStatus.CHECKING, "")
        }
    }
}
