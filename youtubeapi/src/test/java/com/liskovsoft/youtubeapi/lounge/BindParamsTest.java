package com.liskovsoft.youtubeapi.lounge;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import okhttp3.HttpUrl;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BindParamsTest {
    @Test
    public void createBindRpcUrlEncodesSecretAndScreenName() {
        String secret = "Cix5aHZib0p5RDJE+86Aro5W/v9q=HPxt3lw==";
        String screenName = "Living Room & TV (SmartTube)";

        String url = BindParams.createBindRpcUrl(
                RemoteControlService.THEME_MUSIC,
                screenName,
                "device-123",
                "lounge-token-abc",
                secret,
                "sid-1",
                "gsid-2"
        );

        assertTrue(url.contains("%2B"));

        HttpUrl parsed = HttpUrl.parse(url);
        assertNotNull(parsed);
        assertEquals("one theme only", java.util.Collections.singletonList("m"), parsed.queryParameterValues("theme"));
        assertEquals(secret, parsed.queryParameter("screenIdSecret"));
        assertEquals(screenName, parsed.queryParameter("name"));
        assertEquals("device-123", parsed.queryParameter("id"));
        assertEquals("lounge-token-abc", parsed.queryParameter("loungeIdToken"));
        assertEquals("sid-1", parsed.queryParameter("SID"));
        assertEquals("gsid-2", parsed.queryParameter("gsessionid"));
    }

    @Test
    public void createBindRpcUrlOmitsNullSecret() {
        String url = BindParams.createBindRpcUrl(
                RemoteControlService.THEME_YOUTUBE,
                "AndroidTV (SmartTube)",
                "device-123",
                "lounge-token-abc",
                null,
                "sid-1",
                "gsid-2"
        );

        HttpUrl parsed = HttpUrl.parse(url);
        assertNotNull(parsed);
        assertNull(parsed.queryParameter("screenIdSecret"));
    }
}
