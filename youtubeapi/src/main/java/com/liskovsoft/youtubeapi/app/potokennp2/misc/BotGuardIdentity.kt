package com.liskovsoft.youtubeapi.app.potokennp2.misc

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.youtubeapi.app.AppService

/**
 * Who the web poToken's BotGuard run and the WEB client say they are: the WebView as it is (its own engine, "wv", Chrome version),
 * on an NVIDIA Shield with Android 11. The same everywhere: the BotGuard WebView and its client hints, the homepage and GenerateIT
 * requests (see PoTokenWebView4), and the WEB client's requests (see AppClient).
 *
 * Disguised as a Mac, GenerateIT gave a degraded integrity token on real devices (92 or 96 chars instead of 84-88), every poToken
 * minted from it was longer (124-128 chars), and SABR's server left those ATTESTATION_PENDING: a minute of media, then none. Patching
 * the navigator, WebGL and the API surface towards a Mac or an emulator got 0-2 of 6 there, a Chromebook 0 of 6. The WebView as it is
 * got 84 and SABR's OK 6 of 6 on Shields (WebView 158) and the Fire TV Stick (Amazon WebView 152). The onn 4K Pro got 88 and
 * was mostly left pending: by its model and build, not by Android 14 or its hardware (Android 14 named as a Shield: 84, 4 of 4 OK;
 * Android 11 named as the onn: 88, pending). So the device named is a Shield's, and its Android too, the same data on every device
 * (2026-12-10).
 */
internal object BotGuardIdentity {
    private const val TAG = "BotGuardIdentity"
    const val ANDROID_VERSION = "11"
    const val PLATFORM_VERSION = "11.0.0"
    const val MODEL = "SHIELD Android TV"
    private const val DEVICE = "Android $ANDROID_VERSION; $MODEL Build/RQ1A.210105.003"
    private const val TEMPLATE =
        "Mozilla/5.0 (Linux; $DEVICE; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/%s Mobile Safari/537.36"
    /**
     * Without the WebView package's version (e.g. before Android 8)
     */
    private const val FALLBACK_CHROME_VERSION = "158.0.0.0"
    private val SYSTEM_PART = Regex("^Mozilla/5\\.0 \\([^)]*\\)")
    private val CHROME_VERSION = Regex("^[0-9]+(\\.[0-9]+){3}$")
    private val AMAZON_VERSION = Regex("^([0-9]+)\\..*\\.([0-9]+)\\.([0-9]+)\\.[0-9]+$")

    /**
     * E.g. "Mozilla/5.0 (Linux; Android 11; SHIELD Android TV Build/RQ1A.210105.003; wv) AppleWebKit/537.36 (KHTML, like Gecko)
     * Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36": the WebView's own (see userAgentOf), its Chrome version the WebView
     * package's. Not WebSettings.getDefaultUserAgent: it's read in AppClient's class init, on any thread, also with the app in the
     * background, and that one starts Chromium and waits for the main thread (a deadlock when that waits for AppClient, the hang
     * checkNotInBackground keeps WebViews from). The package is only looked up.
     */
    val userAgent: String by lazy {
        val packageVersion = WebViewCompat.getCurrentWebViewPackage(AppService.instance().context)?.versionName

        String.format(TEMPLATE, chromeVersionOf(packageVersion) ?: FALLBACK_CHROME_VERSION)
    }

    /**
     * The Chrome version in a WebView package's version name: Google's is one ("158.0.8127.92"), Amazon's holds one
     * ("152.amazon-webview-v152-7977-r33-tv.7977.120.4" is Chrome 152.0.7977.120). Null for another.
     */
    fun chromeVersionOf(versionName: String?): String? = when {
        versionName == null -> null
        CHROME_VERSION.matches(versionName) -> versionName
        else -> AMAZON_VERSION.matchEntire(versionName)?.groupValues?.let { "${it[1]}.0.${it[2]}.${it[3]}" }
    }

    /**
     * The WebView's client hints (navigator.userAgentData, Sec-CH-UA) as the user agent says: a Shield with Android 11. The rest
     * (brands, platform, mobile, architecture) stays the WebView's. A WebView without the feature keeps its own.
     */
    fun applyClientHints(settings: WebSettings) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            return
        }

        try {
            val own = WebSettingsCompat.getUserAgentMetadata(settings)
            WebSettingsCompat.setUserAgentMetadata(settings,
                UserAgentMetadata.Builder(own).setPlatformVersion(PLATFORM_VERSION).setModel(MODEL).build())
        } catch (e: RuntimeException) {
            // The user agent still names the Shield
            Log.e(TAG, "Client hints not set: %s", e.message)
        }
    }

    /**
     * The WebView's user agent, its system part (platform, model and build) a Shield's. One with no such part is kept as it is.
     */
    fun userAgentOf(webViewUserAgent: String): String =
        webViewUserAgent.replaceFirst(SYSTEM_PART, "Mozilla/5.0 (Linux; $DEVICE; wv)")
}
