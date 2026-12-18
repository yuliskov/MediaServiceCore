package com.liskovsoft.youtubeapi.common.helpers

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.helpers.Helpers
import com.liskovsoft.youtubeapi.innertube.utils.CLIENT
import com.liskovsoft.youtubeapi.innertube.utils.CLIENTS
import com.liskovsoft.youtubeapi.innertube.utils.CLIENT_NAME_IDS

private const val JSON_POST_DATA_BASE = "{\"context\":{\"client\":{\"clientName\":\"%s\",\"clientVersion\":\"%s\"," +
        "\"clientScreen\":\"%s\",\"userAgent\":\"%s\",%s\"acceptLanguage\":\"%%s\",\"acceptRegion\":\"%%s\"," +
        "\"utcOffsetMinutes\":\"%%s\",\"visitorData\":\"%%s\"},%%s\"user\":{\"enableSafetyMode\":false,\"lockedSafetyMode\":false}}," +
        "\"racyCheckOk\":true,\"contentCheckOk\":true,%%s}"
// Merge Shorts with Subscriptions: TV_APP_QUALITY_LIMITED_ANIMATION
// Separate Shorts from Subscriptions: TV_APP_QUALITY_FULL_ANIMATION
private const val POST_DATA_BROWSE_TV =
    "\"tvAppInfo\":{\"appQuality\":\"TV_APP_QUALITY_FULL_ANIMATION\",\"zylonLeftNav\":true},\"webpSupport\":false,\"animatedWebpSupport\":true,"
private const val POST_DATA_BROWSE_TV_LEGACY =
    "\"tvAppInfo\":{\"appQuality\":\"TV_APP_QUALITY_LIMITED_ANIMATION\",\"zylonLeftNav\":true},\"webpSupport\":false,\"animatedWebpSupport\":true,"
private const val POST_DATA_IOS_MODEL = "\"deviceModel\":\"%s\",\"osVersion\":\"%s\","
private const val POST_DATA_ANDROID_OS = "\"osName\":\"Android\",\"osVersion\":\"%s\","
private const val POST_DATA_ANDROID_SDK = "\"androidSdkVersion\":\"%s\","
private const val POST_DATA_ANDROID_MODEL = "\"deviceModel\":\"%s\",\"deviceMake\":\"%s\","
private const val POST_DATA_BROWSER = "\"browserName\":\"%s\",\"browserVersion\":\"%s\","
private const val CLIENT_SCREEN_WATCH = "WATCH" // won't play 18+ restricted videos
private const val CLIENT_SCREEN_EMBED = "EMBED" // no 18+ restriction but not all video embeddable, and no descriptions

/**
 * https://github.com/gamer191/yt-dlp/blob/3ad3676e585d144c16a2c5945eb6e422fb918d44/yt_dlp/extractor/youtube/_base.py#L41
 */
internal enum class AppClient(
    client: CLIENT, val clientScreen: String = CLIENT_SCREEN_WATCH, val params: String? = null, val postData: String? = null, val postDataBrowse: String? = null
): MediaItemFormatInfo.ClientInfo {
    // Doesn't support 8AEB2AMB param if X-Goog-Pageid is set!
    TV(CLIENTS.TV, postDataBrowse = POST_DATA_BROWSE_TV),
    TV_LEGACY(TV, postDataBrowse = POST_DATA_BROWSE_TV_LEGACY),
    TV_EMBED(CLIENTS.TV_EMBEDDED, clientScreen = CLIENT_SCREEN_EMBED, postDataBrowse = POST_DATA_BROWSE_TV),
    // Can't use authorization
    TV_SIMPLY(CLIENTS.TV_SIMPLY, postDataBrowse = POST_DATA_BROWSE_TV),
    // NOTE: TV KIDS not exists anymore. It has been merged with TV client!
    TV_KIDS(CLIENTS.TV_KIDS, postDataBrowse = POST_DATA_BROWSE_TV),
    TV_DOWNGRADED(TV, clientVersion = CLIENTS.TV_DOWNGRADED.VERSION, userAgent = CLIENTS.TV_DOWNGRADED.USER_AGENT),
    TV_SAMSUNG(CLIENTS.TV_SAMSUNG, postDataBrowse = POST_DATA_BROWSE_TV),
    // 8AEB2AMB - web client premium formats?
    WEB(CLIENTS.WEB),
    // Use WEB_EMBEDDED_PLAYER instead of WEB. Some videos have 403 error on WEB.
    WEB_EMBED(CLIENTS.WEB_EMBEDDED),
    // Request contains an invalid argument.
    WEB_CREATOR(CLIENTS.WEB_CREATOR),
    WEB_MUSIC(CLIENTS.YTMUSIC),
    WEB_SAFARI(CLIENTS.WEB_SAFARI),
    WEB_DUMMY(WEB), // used for metadata fetching like available translation languages
    MWEB(CLIENTS.MWEB),
    ANDROID(CLIENTS.ANDROID, postData = String.format(POST_DATA_ANDROID_SDK, CLIENTS.ANDROID.SDK_VERSION) + String.format(POST_DATA_ANDROID_OS, CLIENTS.ANDROID.OS_VERSION)),
    ANDROID_SDK_LESS(baseClient = ANDROID, postData = String.format(POST_DATA_ANDROID_OS, CLIENTS.ANDROID.OS_VERSION)),
    ANDROID_REEL(ANDROID),
    ANDROID_VR(CLIENTS.ANDROID_VR, postData = String.format(POST_DATA_ANDROID_SDK, CLIENTS.ANDROID_VR.SDK_VERSION)
                + String.format(POST_DATA_ANDROID_OS, CLIENTS.ANDROID_VR.OS_VERSION)
                + String.format(POST_DATA_ANDROID_MODEL, CLIENTS.ANDROID_VR.DEVICE_MODEL, CLIENTS.ANDROID_VR.DEVICE_MAKE)),
    IOS(CLIENTS.IOS, postData = String.format(POST_DATA_IOS_MODEL, CLIENTS.IOS.DEVICE_MODEL, CLIENTS.IOS.OS_VERSION)),
    VISIONOS(CLIENTS.VISIONOS, postData = String.format(POST_DATA_IOS_MODEL, CLIENTS.VISIONOS.DEVICE_MODEL, CLIENTS.VISIONOS.OS_VERSION)),
    INITIAL(WEB),
    GEO(WEB);

    constructor(baseClient: AppClient, clientVersion: String? = null, userAgent: String? = null, postData: String? = null, postDataBrowse: String? = null):
            this(CLIENT(
                NAME = baseClient.clientName,
                VERSION = clientVersion ?: baseClient.clientVersion,
                USER_AGENT = userAgent ?: baseClient.userAgent,
                REFERER = baseClient.referer,
                OS_NAME = baseClient.osName,
                OS_VERSION = baseClient.osVersion
            ), baseClient.clientScreen, baseClient.params, postData ?: baseClient.postData, postDataBrowse ?: baseClient.postDataBrowse)

    @JvmField
    val clientName: String = client.NAME

    @JvmField
    val clientVersion: String = client.VERSION

    val innerTubeName: String? = CLIENT_NAME_IDS[client.NAME]

    @JvmField
    val userAgent: String = client.USER_AGENT

    val referer: String? = client.REFERER

    private val osName: String = client.OS_NAME
    private val osVersion: String = client.OS_VERSION
    private val deviceMake: String? = client.DEVICE_MAKE
    private val deviceModel: String? = client.DEVICE_MODEL
    private val androidSdkVersion: Int? = client.SDK_VERSION

    override fun getClientName() = clientName
    override fun getClientVersion() = clientVersion
    override fun getOsName() = osName
    override fun getOsVersion() = osVersion
    override fun getUserAgent() = userAgent
    override fun getDeviceMake() = deviceMake
    override fun getDeviceModel() = deviceModel
    override fun getAndroidSdkVersion() = androidSdkVersion ?: -1

    fun getRefererUrl(videoId: String?): String? {
        if (videoId == null || referer == null)
            return referer

        return when {
            this == WEB_EMBED -> "$referer/embed/$videoId?html5=1"
            isTVClient -> "$referer/watch#/watch?v=$videoId"
            else -> "$referer/watch?v=$videoId"
        }
    }

    private val browserInfo by lazy { extractBrowserInfo(userAgent) }
    private val postDataBrowser by lazy { if (browserName != null && browserVersion != null) String.format(POST_DATA_BROWSER, browserName, browserVersion) else null }

    val browserName by lazy { browserInfo?.first }
    val browserVersion by lazy { browserInfo?.second }
    val browseTemplate by lazy { String.format(JSON_POST_DATA_BASE, clientName, clientVersion, clientScreen, userAgent,
        (postDataBrowser ?: "") + (postData ?: "") + (postDataBrowse ?: "")) }
    val baseTemplate by lazy { String.format(JSON_POST_DATA_BASE, clientName, clientVersion, clientScreen, userAgent,
        (postDataBrowser ?: "") + (postData ?: "")) }

    val isAuthSupported by lazy { Helpers.equalsAny(this, TV, TV_LEGACY, TV_EMBED, TV_KIDS, TV_DOWNGRADED, TV_SAMSUNG) } // NOTE: TV_SIMPLY doesn't support auth
    val isWebPotRequired by lazy { Helpers.equalsAny(this, WEB, MWEB, WEB_EMBED, WEB_SAFARI, INITIAL, GEO) }
    val isTvPotRequired by lazy { Helpers.equalsAny(this, TV, TV_SAMSUNG) }
    val isReelClient by lazy { Helpers.equalsAny(this, ANDROID_REEL) }
    val isTVClient by lazy { name.startsWith("TV") }
    val isWebClient by lazy { Helpers.startsWithAny(name, "WEB", "MWEB", "INITIAL", "GEO") }
    val isEmbedded by lazy { Helpers.equalsAny(this, WEB_EMBED, TV_EMBED) }

    private fun extractBrowserInfo(userAgent: String): Pair<String, String>? {
        // Include Shorts: "browserName":"Cobalt"
        //val browserName = "Cobalt"
        //val browserVersion = "22.lts.3.306369-gold"

        for (name in listOf("SamsungBrowser", "LG Browser", "Cobalt", "Chrome", "Safari")) {
            val version = extractBrowserVersion(userAgent, name)
            if (version != null)
                return Pair(name, version)
        }

        //return Pair(browserName, browserVersion)
        return null
    }

    private fun extractBrowserVersion(userAgent: String, name: String): String? {
        if (userAgent.contains(name, ignoreCase = true)) {
            val browserVersionMatch = "$name/([a-zA-Z0-9.-]+)".toRegex().find(userAgent)
            return browserVersionMatch?.groupValues?.getOrNull(1)
        }

        return null
    }
}