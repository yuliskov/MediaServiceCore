package com.liskovsoft.youtubeapi.innertube.ytcfg

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.innertube.utils.traverseObj

internal object YtCfgService {
    private val api = RetrofitHelper.create(YtCfgApi::class.java)
    private var cachedEncryptedHostFlags: String? = null
    /**
     * The visitor of the embed page the cached encryptedHostFlags are from: they're valid only with it, a /player request whose
     * X-Goog-Visitor-Id is another one gets "This video is unavailable"
     */
    private var cachedEmbedVisitorData: String? = null

    fun getCachedEncryptedHostFlags(videoId: String?): String? {
        return cachedEncryptedHostFlags ?: getEncryptedHostFlags(videoId)
    }

    /**
     * For the request's X-Goog-Visitor-Id
     */
    @JvmStatic
    fun getCachedEmbedVisitorData(): String? {
        return cachedEmbedVisitorData
    }

    /**
     * Kept with the visitor of their page (cachedEmbedVisitorData)
     */
    fun getEncryptedHostFlags(videoId: String?): String? {
        if (videoId == null)
            return null

        val ytCfg = downloadYtCfg(AppClient.WEB_EMBED, videoId)

        return traverseObj(
            ytCfg,
            "WEB_PLAYER_CONTEXT_CONFIGS",
            "WEB_PLAYER_CONTEXT_CONFIG_ID_EMBEDDED_PLAYER",
            "encryptedHostFlags"
        )?.asString?.also {
            cachedEmbedVisitorData = traverseObj(ytCfg, "INNERTUBE_CONTEXT", "client", "visitorData")?.asString
            cachedEncryptedHostFlags = it
        }
    }

    /**
     * https://github.com/yt-dlp/yt-dlp/blob/48a61d0f38b156785d24df628d42892441e008c4/yt_dlp/extractor/youtube/_base.py#L956
     *
     * https://github.com/yt-dlp/yt-dlp/blob/48a61d0f38b156785d24df628d42892441e008c4/yt_dlp/extractor/youtube/_video.py#L3876
     */
    private fun downloadYtCfg(client: AppClient, videoId: String?): JsonObject? {
        val configUrl = client.getRefererUrl(videoId) ?: return null
        val wrapper = api.getYtCfg(configUrl, client.userAgent)
        val ytCfgStr = RetrofitHelper.get(wrapper)

        val parser = JsonParser()
        return parser.parse(ytCfgStr?.ytCfg).asJsonObject
    }
}