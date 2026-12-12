package com.liskovsoft.youtubeapi.app.potokennp2

import com.liskovsoft.youtubeapi.app.potokennp2.core.PoTokenResult
import com.liskovsoft.sharedutils.helpers.DeviceHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.youtubeapi.app.AppService
import com.liskovsoft.youtubeapi.app.potokennp2.generators.PoTokenWebView
import com.liskovsoft.youtubeapi.app.potokennp2.core.BadWebViewException
import com.liskovsoft.youtubeapi.app.potokennp2.core.PoTokenException
import com.liskovsoft.youtubeapi.app.potokennp2.core.PoTokenGenerator
import com.liskovsoft.youtubeapi.app.potokennp2.misc.runOnMainThreadSync
import com.liskovsoft.youtubeapi.app.potokennp2.visitor.VisitorService

internal object WebPoTokenProvider {
    val TAG = WebPoTokenProvider::class.simpleName
    private val webViewSupported by lazy { DeviceHelpers.isWebViewSupported() }
    @Volatile
    private var webViewBadImpl = false // whether the system has a bad WebView implementation

    private object WebPoTokenGenLock
    private var webPoTokenVisitorData: String? = null
    private var webPoTokenStreamingPot: String? = null
    @Volatile
    private var webPoTokenGenerator: PoTokenGenerator? = null
    @Volatile
    private var expirationMs: Long = -1
    
    var poTokenFactory: PoTokenGenerator.Factory? = null
    
    fun getPoToken(videoId: String): PoTokenResult? {
        if (!isPotSupported()) {
            return null
        }

        try {
            return getPoToken(videoId = videoId, forceRecreate = false)
        } catch (e: RuntimeException) {
            // RxJava's Single wraps exceptions into RuntimeErrors, so we need to unwrap them here
            when (val cause = e.cause) {
                is BadWebViewException -> {
                    Log.e(TAG, "Could not obtain poToken because WebView is broken", e)
                    webViewBadImpl = true
                    return null
                }
                null -> throw e
                is RuntimeException -> throw cause // includes PoTokenException
                // A checked one (e.g. the IOException of a request that couldn't connect, see PoTokenWebView#keepInitError) isn't
                // thrown on its own: callers catch RuntimeException. It stays the cause of this one.
                else -> throw e
            }
        } catch (e: LinkageError) {
            // NoClassDefFoundError and friends: the poToken code touched a platform API that
            // this (older) device does not provide. An Error is not an Exception, so without
            // this branch it escapes every caller and kills the whole video info lookup.
            // Treat it like a broken WebView so we stop retrying and fall back gracefully.
            Log.e(TAG, "Could not obtain poToken because of a missing platform API", e)
            webViewBadImpl = true
            return null
        }
    }

    /**
     * @param forceRecreate whether to force the recreation of [webPoTokenGenerator], to be used in
     * case the current [webPoTokenGenerator] threw an error last time
     * [PoTokenGenerator.generatePoToken] was called
     */
    private fun getPoToken(videoId: String, forceRecreate: Boolean): PoTokenResult {
        // just a helper class since Kotlin does not have builtin support for 4-tuples
        data class Quadruple<T1, T2, T3, T4>(val t1: T1, val t2: T2, val t3: T3, val t4: T4)

        val (poTokenGenerator, visitorData, streamingPot, hasBeenRecreated) =
            synchronized(WebPoTokenGenLock) {
                val shouldRecreate = webPoTokenGenerator == null || webPoTokenVisitorData == null || webPoTokenStreamingPot == null ||
                   forceRecreate || isPotExpired()

                if (shouldRecreate) {
                    // MOD: my visitor data
                    //webPoTokenVisitorData = AppService.instance().visitorData
                    webPoTokenVisitorData = VisitorService.getVisitorData()

                    // close the current webPoTokenGenerator on the main thread
                    // Fixes NullPointerException: android.webkit.WebViewClassic.clearHistory (WebViewClassic.java:3670)
                    release()

                    // create a new webPoTokenGenerator
                    val context = AppService.instance().context
                    webPoTokenGenerator = try {
                        (poTokenFactory ?: PoTokenWebView)
                            .newPoTokenGenerator(context)
                    } catch (e: Exception) {
                        when (e) {
                            is BadWebViewException, is PoTokenException -> {
                                // BadWebViewException: Error invoking onRunBotguardResult
                                // PoTokenException: mintCallback is not defined
                                // PoTokenWebView2/3 may fail due to too many requests. Switching to the default variant.
                                if (poTokenFactory != null && poTokenFactory != PoTokenWebView)
                                    PoTokenWebView.newPoTokenGenerator(context)
                                else
                                    throw e
                            }
                            else -> throw e
                        }
                    }

                    expirationMs = webPoTokenGenerator!!.expirationMs

                    // The streaming poToken needs to be generated exactly once before generating
                    // any other (player) tokens.
                    webPoTokenStreamingPot = webPoTokenGenerator!!
                        .generatePoToken(webPoTokenVisitorData!!)
                }

                return@synchronized Quadruple(
                    webPoTokenGenerator!!,
                    webPoTokenVisitorData!!,
                    webPoTokenStreamingPot!!,
                    shouldRecreate
                )
            }

        val playerPot = try {
            // Not using synchronized here, since poTokenGenerator would be able to generate
            // multiple poTokens in parallel if needed. The only important thing is for exactly one
            // visitorData/streaming poToken to be generated before anything else.
            if (videoId.isEmpty()) "" else poTokenGenerator.generatePoToken(videoId)
        } catch (throwable: Throwable) {
            if (hasBeenRecreated) {
                // the poTokenGenerator has just been recreated (and possibly this is already the
                // second time we try), so there is likely nothing we can do
                throw throwable
            } else {
                // retry, this time recreating the [webPoTokenGenerator] from scratch;
                // this might happen for example if NewPipe goes in the background and the WebView
                // content is lost
                Log.e(TAG, "Failed to obtain poToken, retrying", throwable)
                return getPoToken(videoId = videoId, forceRecreate = true)
            }
        }

        Log.d(
            TAG,
            "poToken for $videoId: playerPot=$playerPot, " +
                    "streamingPot=$streamingPot, visitor_data=$visitorData"
        )

        return PoTokenResult(videoId, visitorData, playerPot, streamingPot)
    }

    fun isPotExpired() = System.currentTimeMillis() > expirationMs

    fun isPotSupported() = webViewSupported && !webViewBadImpl

    /**
     * The system has a WebView. Unlike isPotSupported, not off for a web poToken that failed: the TV one has its own generator, and was
     * never made again in that run after one of those (see TvPoTokenProvider).
     */
    fun isWebViewSupported() = webViewSupported

    /**
     * Why no poToken is made on this device (see isPotSupported), null when one is
     */
    fun getUnsupportedCause(): String? = when {
        !webViewSupported -> "no WebView"
        webViewBadImpl -> "bad WebView"
        else -> null
    }

    /** Clears all state, including the generator and cached tokens. The next call regenerates everything. */
    fun reset() {
        synchronized(WebPoTokenGenLock) {
            webPoTokenVisitorData = null
            webPoTokenStreamingPot = null
            expirationMs = -1
            release()
        }
    }

    /** Frees the generator to reduce memory. Cached values are kept; the generator is recreated on demand. */
    fun release() {
        synchronized(WebPoTokenGenLock) {
            val old = webPoTokenGenerator
            webPoTokenGenerator = null
            old?.let { runOnMainThreadSync(3) { it.close() } }
        }
    }

    /**
     * The generator there now is closed on a thread of its own, the caller not held up. A TV fetch released it in each of its attempts,
     * before its request and untimed: it waited for the lock, which the making of a web token holds through its WebView (seconds), then
     * up to 3 s for the main thread to close it. Only that one is closed: one made meanwhile (e.g. by the fetch's next client, a web
     * one) is kept. None there: nothing to do.
     */
    fun releaseInBackground() {
        val generator = webPoTokenGenerator ?: return

        RxHelper.runAsync { release(generator) }
    }

    private fun release(generator: PoTokenGenerator) {
        synchronized(WebPoTokenGenLock) {
            if (webPoTokenGenerator !== generator) {
                return
            }

            webPoTokenGenerator = null
            runOnMainThreadSync(3) { generator.close() }
        }
    }
}
