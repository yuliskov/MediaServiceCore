package com.liskovsoft.youtubeapi.browse.v2

import com.google.gson.Gson
import com.liskovsoft.youtubeapi.browse.v2.gen.ReelContinuationResult
import com.liskovsoft.youtubeapi.browse.v2.gen.getContinuationToken
import com.liskovsoft.youtubeapi.browse.v2.gen.getItems
import com.liskovsoft.youtubeapi.browse.v2.gen.getVideoId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Ads mixed into the Shorts feed are left out; the page keeps its order and its next page. */
class ReelAdsTest {
    private fun parse(vararg endpoints: String): ReelContinuationResult {
        val entries = endpoints.joinToString(",") { """{"command":{"reelWatchEndpoint":$it}}""" }
        return Gson().fromJson("""{"entries":[$entries],"continuation":"next"}""", ReelContinuationResult::class.java)
    }

    private fun ids(result: ReelContinuationResult) = result.getItems()?.map { it?.getVideoId() }

    @Test
    fun adsAreLeftOut() {
        val page = parse(
            """{"videoId":"a","params":"p"}""",
            """{"videoId":"ad","params":"p","adClientParams":{"isAd":true}}""",
            """{"videoId":"b","params":"p","adClientParams":{"isAd":false}}""",
            """{"videoId":"c","params":"p","adClientParams":{}}"""
        )
        assertEquals(listOf("a", "b", "c"), ids(page))
    }

    @Test
    fun pageOfAdsKeepsNextPage() {
        val page = parse("""{"videoId":"ad","params":"p","adClientParams":{"isAd":true}}""")
        assertEquals(emptyList<String>(), ids(page))
        assertEquals("next", page.getContinuationToken())
    }
}
