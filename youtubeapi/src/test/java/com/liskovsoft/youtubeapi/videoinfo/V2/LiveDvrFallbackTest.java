package com.liskovsoft.youtubeapi.videoinfo.V2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.spi.json.GsonJsonProvider;
import com.jayway.jsonpath.spi.mapper.GsonMappingProvider;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.videoinfo.VideoInfoServiceBase;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {LiveDvrFallbackTest.Player.class, LiveDvrFallbackTest.Formats.class})
public class LiveDvrFallbackTest {
    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        Player.calls = 0;
        Player.first = live(false);
        Player.fallback = live(true);
    }

    @Test
    public void theFallbackClientIsNotAskedTwice() {
        assertSame(Player.first, load(AppClient.TV_DOWNGRADED));
        assertEquals(1, Player.calls);
    }

    @Test
    public void aMissingFallbackKeepsTheOriginalResponse() {
        Player.fallback = null;
        assertSame(Player.first, load(AppClient.TV));
        assertEquals(2, Player.calls);
    }

    @Test
    public void anotherClientStillFallsBackForLiveSeeking() {
        assertSame(Player.fallback, load(AppClient.TV));
        assertEquals(2, Player.calls);
    }

    @Test
    public void aSeekableStreamNeedsNoFallback() {
        Player.first = live(true);
        assertSame(Player.first, load(AppClient.TV));
        assertEquals(1, Player.calls);
    }

    private VideoInfo load(AppClient client) {
        return VideoInfoService.instance().getVideoInfo(client, "video", null);
    }

    private VideoInfo live(boolean seekable) {
        Configuration config = Configuration.builder().jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<VideoInfo> adapter = new JsonPathTypeAdapter<>(
                com.jayway.jsonpath.JsonPath.using(config), VideoInfo.class);
        String json = "{\"playabilityStatus\":{\"status\":\"OK\"},"
                + "\"videoDetails\":{\"videoId\":\"video\",\"isLive\":true,\"isLiveDvrEnabled\":" + seekable + "},"
                + "\"streamingData\":{\"hlsManifestUrl\":\"https://example.org/hls\"}}";
        return adapter.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Implements(value = VideoInfoService.class, isInAndroidSdk = false)
    public static class Player extends Formats {
        static int calls;
        static VideoInfo first;
        static VideoInfo fallback;

        @Implementation
        protected VideoInfo getVideoInfoReal(AppClient client, String videoId, String params) {
            if (++calls == 1) {
                first.setClient(client);
                return first;
            }
            assertSame(AppClient.TV_DOWNGRADED, client);
            return fallback;
        }
    }

    @Implements(value = VideoInfoServiceBase.class, isInAndroidSdk = false)
    public static class Formats {
        @Implementation
        protected void transformFormats(VideoInfo info) {
        }
    }
}
