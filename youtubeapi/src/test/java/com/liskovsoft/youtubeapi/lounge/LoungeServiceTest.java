package com.liskovsoft.youtubeapi.lounge;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLog;

import java.util.Map;

@RunWith(RobolectricTestRunner.class)
public class LoungeServiceTest {
    @Before
    public void setUp() {
        // fix issue: No password supplied for PKCS#12 KeyStore
        // https://github.com/robolectric/robolectric/issues/5115
        System.setProperty("javax.net.ssl.trustStoreType", "JKS");

        ShadowLog.stream = System.out; // catch Log class output
    }

    @Test
    public void currentIndexFollowsAutoplayAndReorderedQueues() {
        String[] ids = {"a", "b", "c"};
        Assert.assertEquals("1", LoungeService.currentIndex("b", ids, "0"));
        Assert.assertEquals("0", LoungeService.currentIndex("b", new String[]{"b", "a"}, "1"));
        Assert.assertNull(LoungeService.currentIndex("missing", ids, "2"));
        Assert.assertEquals("2", LoungeService.currentIndex("c", null, "2"));
    }

    @Test
    public void duplicateVideoNeedsAnUnambiguousIndex() {
        String[] ids = {"a", "b", "a"};
        Assert.assertEquals("2", LoungeService.currentIndex("a", ids, "2"));
        Assert.assertNull(LoungeService.currentIndex("a", ids, "1"));
        Assert.assertNull(LoungeService.currentIndex("a", ids, null));
    }

    @Test
    public void testCommandPackaging() {
        Map<String, String> onVolumeChanged = CommandParams.getOnVolumeChanged(50);
        Map<String, String> nowPlaying =
                CommandParams.getNowPlaying("videoId", 0, 90_000, 1, "ctt", "playlistId", "playlistIndex");

        Map<String, String> packagedCommands = CommandParams.packageCommands(onVolumeChanged, nowPlaying, null, null);

        Assert.assertEquals("Has proper command length", packagedCommands.get("count"), String.valueOf(2));
        String ofs = packagedCommands.get("ofs");
        Assert.assertTrue("Has proper command offset", ofs != null && Integer.parseInt(ofs) >= 0);

        Map<String, String> packagedCommands2 = CommandParams.packageCommands(null, null);
        Assert.assertNull("Packed result is null", packagedCommands2);
    }
}