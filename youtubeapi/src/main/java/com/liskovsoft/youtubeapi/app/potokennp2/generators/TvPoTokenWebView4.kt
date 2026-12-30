package com.liskovsoft.youtubeapi.app.potokennp2.generators

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.annotation.MainThread
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.youtubeapi.app.potokennp2.core.BadWebViewException
import com.liskovsoft.youtubeapi.app.potokennp2.core.PoTokenException
import com.liskovsoft.youtubeapi.app.potokennp2.core.PoTokenGenerator
import com.liskovsoft.youtubeapi.app.potokennp2.core.RendererGoneException
import com.liskovsoft.youtubeapi.app.potokennp2.core.buildExceptionForJsError
import com.liskovsoft.youtubeapi.app.potokennp2.misc.destroyBotGuard
import com.liskovsoft.youtubeapi.app.potokennp2.misc.evaluateJavascriptLegacy
import com.liskovsoft.youtubeapi.app.potokennp2.misc.hasThermalServiceBug
import com.liskovsoft.youtubeapi.app.potokennp2.misc.hasUsbServiceBug
import com.liskovsoft.youtubeapi.app.potokennp2.misc.onRendererGone
import com.liskovsoft.youtubeapi.app.potokennp2.misc.parseDescrambledChallengeData
import com.liskovsoft.youtubeapi.app.potokennp2.misc.parseIntegrityTokenData
import com.liskovsoft.youtubeapi.app.potokennp2.misc.parseLooseJSON
import com.liskovsoft.youtubeapi.app.potokennp2.misc.potLibPrefix
import com.liskovsoft.youtubeapi.app.potokennp2.misc.runOnMainThread
import com.liskovsoft.youtubeapi.app.potokennp2.misc.stringToU8
import com.liskovsoft.youtubeapi.app.potokennp2.misc.u8ToBase64
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import io.reactivex.SingleEmitter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * V2 version of https://github.com/Brainicism/bgutil-ytdlp-pot-provider generator with my changes that fix request hanging.
 *
 * The changes compared to V1: https://github.com/Brainicism/bgutil-ytdlp-pot-provider/pull/243/changes
 */
internal class TvPoTokenWebView4 private constructor(
    context: Context,
    /**
     * Got when it's needed, by GenerateIT: e.g. fetched meanwhile. Throws when there's none.
     */
    private val requestKey: () -> String,
    private val presetChallenge: String?,
    private val attClient: AppClient?,
    /**
     * The visitor of the player requests, got when /att/get needs it: e.g. fetched meanwhile
     */
    private val visitorData: () -> String?,
    private var onInitDone: () -> Unit
) : PoTokenGenerator {
    private val webView = WebView(context)
    private val poTokenEmitters = mutableListOf<Pair<String, (String) -> Unit>>()
    @Volatile
    var initError: Throwable? = null
    override var expirationMs: Long = -1
        private set
    /**
     * Its renderer died: the WebView can only be destroyed (see destroyBotGuard). Of the main thread, like close.
     */
    private var isRendererGone = false
    /**
     * Closed by an error, then by its owner: once
     */
    private var isClosed = false

    //region Initialization
    init {
        val webViewSettings = webView.settings
        //noinspection SetJavaScriptEnabled we want to use JavaScript!
        webViewSettings.javaScriptEnabled = true
        // MOD: fix AbstractMethodError (Android 8/9)
        setSafeBrowsingEnabled(webViewSettings, false)

        webViewSettings.userAgentString = USER_AGENT
        webViewSettings.blockNetworkLoads = true // the WebView does not need internet access
        // BotGuard sees a page that has its storage
        webViewSettings.domStorageEnabled = true

        // so that we can run async functions and get back the result
        webView.addJavascriptInterface(this, JS_INTERFACE)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.message().contains("Uncaught")) {
                    // There should not be any uncaught errors while executing the code, because
                    // everything that can fail is guarded by try-catch. Therefore, this likely
                    // indicates that there was a syntax error in the code, i.e. the WebView only
                    // supports a really old version of JS.

                    val message = m.message()
                        .removePrefix("Uncaught (in promise) ")
                    val fmt = "\"$message\", source: ${m.sourceId()} (${m.lineNumber()})"
                    Log.e(TAG, "This WebView implementation is broken: $fmt")

                    // Next line cause crashes
                    onInitializationErrorCloseAndCancel(BadWebViewException(fmt))
                }
                return super.onConsoleMessage(m)
            }
        }

        // Its renderer dying would take the app down with it (see onRendererGone)
        webView.onRendererGone { didCrash ->
            isRendererGone = true
            Log.e(TAG, "The WebView's renderer is gone, crashed: %s", didCrash)

            // What failed before stays the error: the renderer may have died of it
            if (initError == null) onInitializationErrorCloseAndCancel(RendererGoneException(didCrash)) else close()
        }

        layOutAtScreenSize(context)
    }

    /**
     * BotGuard reads the page's size: a WebView in no window, never laid out, has none (0x0). Laid out at the size of the screen, out of
     * any window, its page has it and is visible (a phone with Android 13, WebView 158: "867 390 visible").
     */
    @MainThread
    private fun layOutAtScreenSize(context: Context) {
        val metrics = DisplayMetrics()
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)

        // The whole screen, the system bars too: an application context's display metrics don't have them
        if (display != null) display.getRealMetrics(metrics) else metrics.setTo(context.resources.displayMetrics)

        webView.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY)
        )
        webView.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun setSafeBrowsingEnabled(settings: WebSettings, enabled: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            try {
                WebSettingsCompat.setSafeBrowsingEnabled(settings, enabled)
            } catch (e: AbstractMethodError) { // Sometimes happens on Android 8/9
                e.printStackTrace()
                //getAdapter(settings).setSafeBrowsingEnabled(enabled); // try alt approach from WebSettingsCompat
            }
        }
    }

    /**
     * Must be called right after instantiating [TvPoTokenWebView4] to perform the actual
     * initialization. This will asynchronously go through all the steps needed to load BotGuard,
     * run it, and obtain an `integrityToken`.
     */
    private fun loadHtmlAndObtainBotguard(context: Context) {
        Log.d(TAG, "loadHtmlAndObtainBotguard() called")

        val html = context.assets.open("${potLibPrefix}po_token2.html").bufferedReader()
            .use { it.readText() }

        webView.loadDataWithBaseURL(
            "https://www.youtube.com",
            html.replaceFirst(
                "</script>",
                // calls downloadAndRunBotguard() when the page has finished loading
                "\n$JS_INTERFACE.downloadAndRunBotguard()</script>"
            ),
            "text/html",
            "utf-8",
            null,
        )
    }

    /**
     * Called during initialization by the JavaScript snippet appended to the HTML page content in
     * [loadHtmlAndObtainBotguard] after the WebView content has been loaded.
     */
    @JavascriptInterface
    fun downloadAndRunBotguard() {
        keepInitError { downloadAndRunBotguardInt() }
    }

    private fun downloadAndRunBotguardInt() {
        Log.d(TAG, "downloadAndRunBotguard() called")

        // PATCH(unstem 2026-08): always mint from the homepage's
        // (ytcfg, ytAtN) pair — plugin-passed challenges lack their
        // page's ytcfg/EVENT_ID and /att/get tokens are rejected.
        // BotGuard reads yt.config_.EVENT_ID
        // NOTE: with ytcfg pot becomes smaller: 120 chars instead of regular 124
        // NOTE: if there is no preset challenge but the client is given, the program is taken from /att/get for that client
        val (parsedChallengeData, ytcfg) = presetChallenge?.let { Pair(parseDescrambledChallengeData(it), null) }
            ?: attClient?.let { getLegacyChallengeData(it) ?: return }
            ?: getChallengeFromHomepage() ?: getLegacyChallengeData() ?: return

        runOnMainThread {
//            // What BotGuard sees of the page
//            webView.evaluateJavascriptLegacy("[innerWidth, innerHeight, document.visibilityState].join(' ')") {
//                Log.d(TAG, "The page: %s", it)
//            }
            webView.evaluateJavascriptLegacy(
                """try {
                    if ($ytcfg)
                        yt = { config_: $ytcfg }
                    runBotGuard($parsedChallengeData).then(function (result) {
                        webPoSignalOutput = result.webPoSignalOutput
                        if (!webPoSignalOutput.length)
                            $JS_INTERFACE.onJsInitializationError("webPoSignalOutput is empty")
                        else
                            $JS_INTERFACE.onRunBotguardResult(result.botguardResponse)
                    }, function (error) {
                        $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                    })
                } catch (error) {
                    $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                }""",
                null
            )
        }
    }

    /**
     * ```text
     * PATCH(unstem 2026-08): fetch the YT homepage (through the caller's
     * proxy) and extract a self-consistent (ytcfg, ytAtN challenge) pair.
     * Injects yt.config_ into the BotGuard global object so the snapshot
     * sees EVENT_ID. Returns undefined on any failure (caller falls back).
     * ```
     */
    private fun getChallengeFromHomepage(): Pair<String, String?>? {
        val pageHtml = makeBotguardServiceRequest(
            "https://www.youtube.com",
            null,
            mapOf(
                "accept" to "*/*",
                "accept-language" to "en-US,en;q=0.7",
                "user-agent" to USER_AGENT,
            )
        ) ?: return null

        val ytcfgPattern = Pattern.compile("""ytcfg\.set\((\{.+?\})\);""", Pattern.DOTALL)
        val ytcfgMatcher = ytcfgPattern.matcher(pageHtml)
        val ytcfg: String?

        if (ytcfgMatcher.find()) {
            // NOTE: with ytcfg pot becomes smaller: 120 chars instead of regular 124
            ytcfg = ytcfgMatcher.group(1)!!

            // Usage example in node.js:
            // const ytObj = { config_: JSON.parse(ytcfgMatch[1] as string) };
            // const g: any = globalThis as any;
            // g.yt = ytObj; // BotGuard reads yt.config_.EVENT_ID
            // if (g.window) g.window.yt = ytObj;
        } else {
            ytcfg = null
            Log.w(TAG, "homepage-challenge: no ytcfg found (EVENT_ID missing)")
        }

        val attPattern = Pattern.compile("""window\.ytAtN\(\s*(\{[\s\S]*?\})\s*\)""")
        val attMatcher = attPattern.matcher(pageHtml)

        if (!attMatcher.find()) {
            Log.w(TAG, "homepage-challenge: no ytAtN challenge in page")
            return null // In Kotlin, use null instead of undefined
        }

        val attData = parseLooseJSON(attMatcher.group(1)!!)

        val rawChallengeData = attData["R"]

        if (rawChallengeData == null || !rawChallengeData.contains("bgChallenge")
            || !rawChallengeData.contains("program")
            || !rawChallengeData.contains("interpreterUrl")) {
            Log.w(TAG, "homepage-challenge: ytAtN payload missing bgChallenge")
            return null
        }

        Log.d(TAG, "Using challenge from the homepage (patched)")

        return Pair(parseDescrambledChallengeData(rawChallengeData), ytcfg)
    }

    /**
     * Using challenge from /att/get (legacy fallback)
     */
    private fun getLegacyChallengeData(client: AppClient = AppClient.WEB): Pair<String, String?>? {
        // The challenge is bound to the visitor. Without the visitor the server creates a new one,
        // and the streaming server never accepts the poToken (ATTESTATION_PENDING after the first minute).
        // So use the same visitor as the player requests.
        val visitor = visitorData()
        val visitorField = visitor?.let { "visitorData: \"$it\"," } ?: ""
        val visitorHeader = visitor?.let { mapOf("X-Goog-Visitor-Id" to it) } ?: emptyMap()

        val responseBody = makeBotguardServiceRequest(
            "https://www.youtube.com/youtubei/v1/att/get?prettyPrint=false",
            """
                {
                            context: {
                                client: {
                                    clientName: "${client.clientName}",
                                    clientVersion: "${client.clientVersion}",
                                    $visitorField
                                },
                            },
                            engagementType: "ENGAGEMENT_TYPE_UNBOUND",
                 }
            """,
            mapOf(
                "Content-Type" to "application/json"
            ) + visitorHeader
        ) ?: return null

        Log.d(TAG, "Using challenge from /att/get (legacy fallback)")

        return Pair(parseDescrambledChallengeData(responseBody), null)
    }

    /**
     * Called during initialization by the JavaScript snippets from either
     * [downloadAndRunBotguard] or [onRunBotguardResult].
     */
    @JavascriptInterface
    fun onJsInitializationError(error: String) {
        Log.e(TAG, error)
        onInitializationErrorCloseAndCancel(buildExceptionForJsError(error))
    }

    /**
     * Called during initialization by the JavaScript snippet from [downloadAndRunBotguard] after
     * obtaining the BotGuard execution output [botguardResponse].
     */
    @JavascriptInterface
    fun onRunBotguardResult(botguardResponse: String) {
        keepInitError { onRunBotguardResultInt(botguardResponse) }
    }

    private fun onRunBotguardResultInt(botguardResponse: String) {
        Log.d(TAG, "botguardResponse: $botguardResponse")

        // NOTE: both urls can be used to get botguard response.
        // The first on produces more reliable token (without 403 error) but may hang upon request.
        // "$BASE_URL/\$rpc/google.internal.waa.v1.Waa/GenerateIT"
        // "https://www.youtube.com/api/jnn/v1/GenerateIT"
        val key = try {
            requestKey()
        } catch (e: Exception) {
            onInitializationErrorCloseAndCancel(e)
            return
        }

        val responseBody = makeBotguardServiceRequest(
            "https://www.youtube.com/api/jnn/v1/GenerateIT",
            "[ \"${key}\", \"$botguardResponse\" ]",
        ) ?: return

        Log.d(TAG, "GenerateIT response: $responseBody")
        // Not one of [token, ttl, threshold]: BotGuard made the token wrong. It would be a "broken WebView" (see
        // keepInitError), and the WebView isn't
        val (integrityToken, expirationTimeInSeconds) = try {
            parseIntegrityTokenData(responseBody)
        } catch (e: PoTokenException) {
            onInitializationErrorCloseAndCancel(e)
            return
        }

        // MOD: backport Instant.now().plusSeconds
        // leave 10 minutes of margin just to be sure
        expirationMs = System.currentTimeMillis() + ((expirationTimeInSeconds - 600) * 1_000)

        runOnMainThread {
            webView.evaluateJavascriptLegacy(
                """try {
                        getMinter = webPoSignalOutput[0]
                        mintCallback = getMinter($integrityToken)
                        if (typeof mintCallback === 'undefined')
                            $JS_INTERFACE.onJsInitializationError("mintCallback is not defined")
                        ${JS_INTERFACE}.onJsInitializationDone($expirationTimeInSeconds)
                        webPoSignalOutput = null
                        getMinter = null
                    } catch (error) {
                        ${JS_INTERFACE}.onJsInitializationError(error + "\n" + error.stack)
                    }""",
                null
            )
        }
    }

    @JavascriptInterface
    fun onJsInitializationDone(expirationTimeInSeconds: Long) {
        Log.d(TAG, "initialization finished, expiration=${expirationTimeInSeconds}s")
        onInitDone()
    }
    //endregion

    //region Obtaining poTokens
    override fun generatePoToken(identifier: String): String {
        Log.d(TAG, "generatePoToken() called with identifier $identifier")

        // Closed by an error since it was made (e.g. its renderer was killed between two videos): no token would come, its owner
        // makes another generator
        initError?.let { throw it }

        val latch = CountDownLatch(1)
        lateinit var pot: String

        addPoTokenEmitter(identifier) {
            pot = it
            latch.countDown()
        }

        val u8Identifier = stringToU8(identifier)

        runOnMainThread {
            webView.evaluateJavascriptLegacy(
                """try {
                        poTokenU8 = obtainPoToken($u8Identifier)
                        poTokenU8String = ""
                        for (i = 0; i < poTokenU8.length; i++) {
                            if (i != 0) poTokenU8String += ","
                            poTokenU8String += poTokenU8[i]
                        }
                        $JS_INTERFACE.onObtainPoTokenResult("$identifier", poTokenU8String)
                        poTokenU8 = null
                        poTokenU8String = null
                    } catch (error) {
                        $JS_INTERFACE.onObtainPoTokenError("$identifier", error + "\n" + error.stack)
                    }""",
                null
            )
        }

        latch.await(10, TimeUnit.SECONDS)

        initError?.let { throw it }

        return pot
    }

    /**
     * Called by the JavaScript snippet from [generatePoToken] when an error occurs in calling the
     * JavaScript `obtainPoToken()` function.
     */
    @JavascriptInterface
    fun onObtainPoTokenError(identifier: String, error: String) {
        val msg = "onObtainPoTokenError: identifier=$identifier error=$error"
        Log.e(TAG, msg)
        onInitializationErrorCloseAndCancel(buildExceptionForJsError(msg))
    }

    /**
     * Called by the JavaScript snippet from [generatePoToken] with the original identifier and the
     * result of the JavaScript `obtainPoToken()` function.
     */
    @JavascriptInterface
    fun onObtainPoTokenResult(identifier: String, poTokenU8: String) {
        Log.d(TAG, "Generated poToken (before decoding): identifier=$identifier poTokenU8=$poTokenU8")
        val poToken = u8ToBase64(poTokenU8)

        Log.d(TAG, "Generated poToken: identifier=$identifier poToken=$poToken")
        popPoTokenEmitter(identifier)?.invoke(poToken)
    }

    //endregion

    //region Handling multiple emitters
    /**
     * Adds the ([identifier], [emitter]) pair to the [poTokenEmitters] list. This makes it so that
     * multiple poToken requests can be generated invparallel, and the results will be notified to
     * the right emitters.
     */
    private fun addPoTokenEmitter(identifier: String, emitter: (String) -> Unit) {
        synchronized(poTokenEmitters) {
            poTokenEmitters.add(Pair(identifier, emitter))
        }
    }

    /**
     * Extracts and removes from the [poTokenEmitters] list a [SingleEmitter] based on its
     * [identifier]. The emitter is supposed to be used immediately after to either signal a success
     * or an error.
     */
    private fun popPoTokenEmitter(identifier: String): ((String) -> Unit)? {
        return synchronized(poTokenEmitters) {
            poTokenEmitters.indexOfFirst { it.first == identifier }.takeIf { it >= 0 }?.let {
                poTokenEmitters.removeAt(it).second
            }
        }
    }

    /**
     * Clears [poTokenEmitters] and returns its previous contents. The emitters are supposed to be
     * used immediately after to either signal a success or an error.
     */
    private fun popAllPoTokenEmitters(): List<Pair<String, (String) -> Unit>> {
        return synchronized(poTokenEmitters) {
            val result = poTokenEmitters.toList()
            poTokenEmitters.clear()
            result
        }
    }
    //endregion

    //region Utils
    /**
     * Makes a POST request to [url] with the given [data] by setting the correct headers. Calls
     * [onInitializationErrorCloseAndCancel] in case of any network errors and also if the response
     * does not have HTTP code 200, therefore this is supposed to be used only during
     * initialization. Calls [handleResponseBody] with the response body if the response is
     * successful. The request is performed in the background and a disposable is added to
     * [disposables].
     */
    private fun makeBotguardServiceRequest(
        url: String,
        data: String?,
        headers: Map<String, String> = emptyMap()
    ): String? {
        val response = OkHttpManager.instance().doRequest(
            url,
            mapOf(
                // replace the downloader user agent
                "User-Agent" to USER_AGENT,
                "Accept" to "application/json",
                "Content-Type" to "application/json+protobuf",
                "x-goog-api-key" to GOOGLE_API_KEY,
                "x-user-agent" to "grpc-web-javascript/0.1",
            ) + headers,
            data,
            null
        )

        val httpCode = response.code()

        if (httpCode != 200) {
            onInitializationErrorCloseAndCancel(PoTokenException("Invalid response code: $httpCode"))
        }

        if (response.body() == null) {
            onInitializationErrorCloseAndCancel(PoTokenException("Response body is empty. Response code: $httpCode"))
        }

        return response.body()?.string()
    }

    /**
     * What a method the page's script calls threw is the init error. Thrown back into the WebView, it was only "Error invoking
     * downloadAndRunBotguard: Java exception was raised during method invocation" (FARAJV5R #60), whatever failed: e.g. a request
     * that couldn't connect, which OkHttpManager throws with its IOException as the cause. An error told before (e.g. a response
     * code) is kept: what failed after it followed from it.
     */
    private inline fun keepInitError(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            Log.e(TAG, "Initialization failed: $e")

            if (initError == null) {
                // A request that couldn't connect is the network's, not the WebView's: the variant isn't switched for it, and the
                // fix of the video knows it. Anything else is told as before, with what failed as its cause.
                onInitializationErrorCloseAndCancel(if (ConnectionErrors.isConnectionError(e)) e
                    else BadWebViewException("${e::class.simpleName}: ${e.message}", e))
            }
        }
    }

    /**
     * Handles any error happening during initialization, releasing resources and sending the error
     * to [generatorEmitter].
     */
    private fun onInitializationErrorCloseAndCancel(error: Throwable) {
        initError = error
        // The tokens being made wake now and throw the error (see generatePoToken), not when their wait runs out: e.g. a renderer
        // that died while one was made
        popAllPoTokenEmitters().forEach { (_, emitter) -> emitter("") }
        runOnMainThread {
            close()
            // throw error
            onInitDone()
        }
    }

    /**
     * Releases all [webView] and [disposables] resources.
     */
    @MainThread
    override fun close() {
        if (isClosed) {
            return
        }

        isClosed = true
        webView.destroyBotGuard(isRendererGone)
    }
    //endregion

    companion object : PoTokenGenerator.Factory {
        private val TAG = TvPoTokenWebView4::class.simpleName
        // Public API key used by BotGuard, which has been got by looking at BotGuard requests
        private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw" // NOSONAR
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        /**
         * BotGuard runs as, and its requests send, the TV client's own user agent: the one its player requests and its streams send.
         * Run as a Mac desktop one (Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36(KHTML, like Gecko)), BotGuard
         * made a weaker token one time in three (128 characters, not 124), which SABR's server held as pending attestation on some
         * videos: a minute of media, then none (51AQC7FS, BQ0MY38T). As the TV client, every token was 120 characters and attested
         * (the emulator, 2026-11-16, 0IJSLGVTLWs: 0 of 18 starts pending, against 6 of 19).
         */
        internal val USER_AGENT: String = DefaultHeaders.APP_USER_AGENT
        private const val JS_INTERFACE = "PoTokenWebView"
        private const val BASE_URL = "https://jnn-pa.googleapis.com"

        override fun newPoTokenGenerator(context: Context): PoTokenGenerator = newPoTokenGenerator(context, { REQUEST_KEY }, null)

        /**
         * @param requestKey BotGuard request key (web and TV clients have different ones), got when GenerateIT needs it
         * @param presetChallenge ready to use challenge JSON (with `bgChallenge`). Null - fetch the web one.
         * @param attClient used only when [presetChallenge] is null: fetch the challenge (program) from /att/get for this client
         * @param visitorData the visitor of the player requests, got when /att/get needs it. The /att/get challenge is bound to it.
         */
        fun newPoTokenGenerator(
            context: Context, requestKey: () -> String, presetChallenge: String?, attClient: AppClient? = null,
            visitorData: () -> String? = { null }
        ): PoTokenGenerator {
            if (hasThermalServiceBug(context)) {
                throw BadWebViewException("ThermalService isn't available")
            }

            if (hasUsbServiceBug(context)) {
                throw BadWebViewException("Usb service isn't available")
            }

            val latch = CountDownLatch(1)

            lateinit var potWv: TvPoTokenWebView4
            var initError: Throwable? = null

            runOnMainThread {
                potWv = try {
                    TvPoTokenWebView4(context, requestKey, presetChallenge, attClient, visitorData) { latch.countDown() }
                } catch (e: Throwable) {
                    initError = BadWebViewException("${e::class.simpleName}: ${e.message}")
                    latch.countDown()
                    return@runOnMainThread
                }
                potWv.loadHtmlAndObtainBotguard(context)
            }

            val completed = latch.await(20, TimeUnit.SECONDS)

            initError?.let { throw it }
            potWv.initError?.let { throw it }
            if (!completed) throw PoTokenException("${TAG}: failed to initialize within the specified time")

            return potWv
        }
    }
}