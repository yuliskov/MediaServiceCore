package com.liskovsoft.youtubeapi.innertube.impl

import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.innertube.models.CaptionTrack
import com.liskovsoft.youtubeapi.innertube.utils.getBaseUrl
import com.liskovsoft.youtubeapi.innertube.utils.getCodecs
import com.liskovsoft.youtubeapi.innertube.utils.getMimeType
import com.liskovsoft.youtubeapi.innertube.utils.getName

/**
 * @param original in the language the video was made in (see getOriginalCaptionTracks)
 * @param originalAuto in the language the video was made in, for the auto-generated subtitles (see getOriginalCaptionTracks)
 * @param autoDub the transcript of an auto-dubbed audio track (see getDubTranscripts)
 */
internal data class MediaSubtitleImpl(private val captionTrack: CaptionTrack, private val poToken: String?, private val client: AppClient,
                                      private val original: Boolean = false, private val originalAuto: Boolean = false,
                                      private val autoDub: Boolean = false): MediaSubtitle {
    private val _baseUrl by lazy { captionTrack.getBaseUrl()?.let { if (poToken != null) "$it&pot=$poToken&c=${client.name}" else it } }
    private val _isTranslatable by lazy { captionTrack.isTranslatable ?: false }
    private val _languageCode by lazy { captionTrack.languageCode }
    private val _vssId by lazy { captionTrack.vssId }
    private val _name by lazy { captionTrack.getName() }
    private val _mimeType by lazy { captionTrack.getMimeType() }
    private val _codecs by lazy { captionTrack.getCodecs() }
    private val _type by lazy { captionTrack.kind }

    override fun getBaseUrl() = _baseUrl

    override fun isTranslatable() = _isTranslatable

    override fun getLanguageCode() = _languageCode

    override fun getVssId() = _vssId

    override fun getName() = _name

    override fun getMimeType(): String = _mimeType

    override fun getCodecs(): String = _codecs

    override fun getType() = _type

    override fun isOriginal() = original

    override fun isOriginalAuto() = originalAuto

    override fun isAutoDub() = autoDub
}