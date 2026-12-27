package com.liskovsoft.youtubeapi.videoinfo.V2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.spi.json.GsonJsonProvider;
import com.jayway.jsonpath.spi.mapper.GsonMappingProvider;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import com.liskovsoft.youtubeapi.service.internal.FormatInfoWrapper;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.videoinfo.VideoInfoServiceBase;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfoHls;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

import okio.Buffer;
import retrofit2.Call;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {StoryboardFallbackTest.Player.class, StoryboardFallbackTest.Formats.class,
        StoryboardFallbackTest.Session.class, StoryboardFallbackTest.Queries.class, StoryboardFallbackTest.Endpoint.class})
public class StoryboardFallbackTest {
    private static final String SPEC = "https://example.org/sb/$N.jpg|80#45#90#10#10#2000#M$M#sig";

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, false);
        Player.calls = 0;
        Endpoint.previous = null;
        Session.current = "first";
        Player.failure = null;
        Player.response = read(VideoInfo.class, "{\"playabilityStatus\":{\"status\":\"OK\"},"
                + "\"videoDetails\":{\"videoId\":\"video\"},"
                + "\"streamingData\":{\"adaptiveFormats\":[{\"mimeType\":\"video/mp4\",\"qualityLabel\":\"1080p\","
                + "\"itag\":137,\"url\":\"https://example.org/video\"}]}}");
        Player.response.setClient(AppClient.TV_DOWNGRADED);
        Player.fallback = read(VideoInfoHls.class, "{\"streamingData\":{\"hlsManifestUrl\":\"https://example.org/hls\"},"
                + "\"storyboards\":{\"playerStoryboardSpecRenderer\":{\"spec\":\"" + SPEC + "\"}}}");
    }

    @Test
    public void onlyTheFirstStoryboardRequestNeedsTheFallback() {
        YouTubeMediaItemFormatInfo format = load();
        assertEquals(0, Player.calls);
        assertNotNull(format.createStoryboard());
        assertNotNull(format.createStoryboard());
        assertEquals(1, Player.calls);
    }

    @Test
    public void anExistingStoryboardNeedsNoFallback() {
        Player.response.setStoryboardSpec(SPEC);
        assertNotNull(load().createStoryboard());
        assertEquals(0, Player.calls);
    }

    @Test
    public void anExtendedHlsRequestStillProvidesBoth() {
        MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, true);
        YouTubeMediaItemFormatInfo format = load();
        assertEquals(1, Player.calls);
        assertEquals("https://example.org/hls", format.getHlsManifestUrl());
        assertNotNull(format.createStoryboard());
        assertEquals(1, Player.calls);
    }

    @Test
    public void aMissingFallbackIsNotRequestedOverAndOver() {
        Player.fallback = null;
        YouTubeMediaItemFormatInfo format = load();
        assertEquals(0, Player.calls);
        assertNull(format.createStoryboard());
        assertNull(format.createStoryboard());
        assertEquals(1, Player.calls);
    }

    @Test
    public void aPreviewNetworkFailureDoesNotFailPlaybackAndCanBeRetried() {
        Player.failure = new IllegalStateException("offline");
        YouTubeMediaItemFormatInfo format = load();
        try {
            format.createStoryboard();
            fail();
        } catch (IllegalStateException expected) {
            assertSame(Player.failure, expected);
        }
        Player.failure = null;
        assertNotNull(format.createStoryboard());
        assertEquals(2, Player.calls);
    }

    @Test
    public void anExtendedHlsResponseWithoutPreviewsIsNotFetchedAgain() {
        MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, true);
        Player.fallback = null;
        YouTubeMediaItemFormatInfo format = load();
        assertNull(format.createStoryboard());
        assertEquals(1, Player.calls);
    }

    @Test
    public void aCachedPreviewUsesTheOriginalSessionAfterAnotherVideoStarts() throws Exception {
        YouTubeMediaItemFormatInfo format = load();
        assertTrue(format.isCacheActual());
        assertEquals("video", format.getVideoId());
        Field cached = FormatInfoWrapper.class.getDeclaredField("mCachedFormatInfo");
        cached.setAccessible(true);
        cached.set(null, format);
        try {
            Session.current = "second";
            assertNotNull(YouTubeMediaItemService.instance().getStoryboard("video"));
            assertEquals(1, Player.calls);
        } finally {
            FormatInfoWrapper.invalidateCache();
        }
    }

    private YouTubeMediaItemFormatInfo load() {
        VideoInfo info = VideoInfoService.instance().getVideoInfo(AppClient.TV_DOWNGRADED, "video", "params");
        return YouTubeMediaItemFormatInfo.from(info);
    }

    private static <T> T read(Class<T> type, String json) {
        Configuration config = Configuration.builder().jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<T> adapter = new JsonPathTypeAdapter<>(com.jayway.jsonpath.JsonPath.using(config), type);
        return adapter.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Implements(value = VideoInfoService.class, isInAndroidSdk = false)
    public static class Player extends Formats {
        static VideoInfo response;
        static VideoInfoHls fallback;
        static int calls;
        static IllegalStateException failure;

        @Implementation
        protected VideoInfo getVideoInfoWithRentFix(AppClient client, String videoId, String params) {
            return response;
        }
    }

    @Implements(value = AppService.class, isInAndroidSdk = false)
    public static class Session {
        static String current;

        @Implementation
        public String getVisitorData() {
            return "visitor-" + current;
        }

        @Implementation
        public boolean isPlayerCacheActual() {
            return true;
        }
    }

    @Implements(value = VideoInfoApiHelper.class, isInAndroidSdk = false)
    public static class Queries {
        @Implementation
        public static String getVideoInfoQuery(AppClient client, String videoId, String params) {
            assertEquals("video", videoId);
            assertEquals("params", params);
            return "query-" + Session.current;
        }
    }

    @Implements(value = RetrofitHelper.class, isInAndroidSdk = false)
    public static class Endpoint {
        static Call<?> previous;

        @Implementation
        public static Object get(Call<?> call, boolean auth) throws IOException {
            assertFalse(auth);
            assertNotSame(previous, call);
            previous = call;
            Buffer body = new Buffer();
            call.request().body().writeTo(body);
            assertTrue(body.readUtf8().contains("query-first"));
            assertEquals("visitor-first", call.request().header("X-Goog-Visitor-Id"));
            Player.calls++;
            if (Player.failure != null) {
                throw Player.failure;
            }
            return Player.fallback;
        }
    }

    @Implements(value = VideoInfoServiceBase.class, isInAndroidSdk = false)
    public static class Formats {
        @Implementation
        protected void transformFormats(VideoInfo info) {
        }
    }
}
