package com.liskovsoft.youtubeapi.service;

import com.liskovsoft.mediaserviceinterfaces.data.Command;
import com.liskovsoft.youtubeapi.lounge.LoungeService;
import com.liskovsoft.youtubeapi.service.data.YouTubeCommand;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class YouTubeRemoteControlServiceTest {
    @Before
    public void setUp() {
        // fix issue: No password supplied for PKCS#12 KeyStore
        // https://github.com/robolectric/robolectric/issues/5115
        System.setProperty("javax.net.ssl.trustStoreType", "JKS");
    }

    @Test
    public void lateDisconnectOfPreviousSenderIsIgnored() {
        YouTubeRemoteControlService service = YouTubeRemoteControlService.instance();
        LoungeService youTube = LoungeService.instance();
        LoungeService music = LoungeService.musicInstance();
        assertNotSame(youTube, music);

        assertTrue(service.acceptCommand(youTube, command(Command.TYPE_CONNECTED)));
        assertFalse(service.isMusicSender());
        assertTrue(service.acceptCommand(music, command(Command.TYPE_CONNECTED)));
        // Keep-alive of the other session doesn't make it active
        assertTrue(service.acceptCommand(youTube, command(Command.TYPE_IDLE)));
        assertTrue(service.isMusicSender());

        assertFalse(service.acceptCommand(youTube, command(Command.TYPE_DISCONNECTED)));
        assertTrue(service.acceptCommand(music, command(Command.TYPE_DISCONNECTED)));
    }

    private static Command command(int type) {
        YouTubeCommand command = new YouTubeCommand();
        ReflectionHelpers.setField(command, "mType", type);
        return command;
    }
}
