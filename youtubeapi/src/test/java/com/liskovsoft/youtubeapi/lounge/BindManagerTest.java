package com.liskovsoft.youtubeapi.lounge;

import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.youtubeapi.lounge.models.bind.PairingCode;
import com.liskovsoft.youtubeapi.lounge.models.bind.ScreenId;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandItem;
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandList;
import com.liskovsoft.youtubeapi.lounge.models.info.PairingCodeV2;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfo;
import com.liskovsoft.youtubeapi.lounge.models.info.TokenInfoList;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Request.Builder;
import okhttp3.Response;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import retrofit2.Call;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertNotNull;

@RunWith(RobolectricTestRunner.class)
public class BindManagerTest {
    private static final String SCREEN_NAME = "TubeNext";
    private static final String DEVICE_ID = java.util.UUID.randomUUID().toString();
    private String mScreenSecret;
    private BindManager mBindManager;
    private InfoManager mInfoManager;
    private CommandManager mCommandManager;
    private JsonPathTypeAdapter<CommandList> mAdapter;

    @Before
    public void setUp() {
        // fix issue: No password supplied for PKCS#12 KeyStore
        // https://github.com/robolectric/robolectric/issues/5115
        System.setProperty("javax.net.ssl.trustStoreType", "JKS");

        mBindManager = RetrofitHelper.create(BindManager.class);
        mInfoManager = RetrofitHelper.create(InfoManager.class);
        mCommandManager = RetrofitHelper.create(CommandManager.class);
        mAdapter = RetrofitHelper.adaptJsonPathSkip(CommandList.class);
    }

    @Test
    public void testThatPairingCodeGeneratedSuccessfully() {
        TokenInfo screen = getScreen();
        Call<PairingCode> pairingCodeWrapper = mBindManager.getPairingCode(screen.getLoungeToken(),
                screen.getScreenId(), SCREEN_NAME, BindParams.ACCESS_TYPE, BindParams.APP,
                BindParams.pairingIdentity(screen.getScreenId(), mScreenSecret));
        PairingCode pairingCode = RetrofitHelper.get(pairingCodeWrapper);

        // Pairing code XXX-XXX-XXX-XXX
        assertNotNull("Pairing code not empty", pairingCode.getPairingCode());
    }

    /**
     * Regression test: get_pairing_code returns text/plain ("836172621048"), not JSON.<br/>
     * Parsing it with the JsonPath converter produced null ("fromNullable result is null" on the Add device screen).
     */
    @Test
    public void testThatPairingCodeV2GeneratedSuccessfully() {
        TokenInfo screen = getScreen();
        Call<PairingCodeV2> pairingCodeWrapper = mBindManager.getPairingCodeV2(screen.getLoungeToken(),
                screen.getScreenId(), SCREEN_NAME, BindParams.ACCESS_TYPE, BindParams.APP, DEVICE_ID, BindParams.QR,
                BindParams.pairingIdentity(screen.getScreenId(), mScreenSecret));
        PairingCodeV2 pairingCode = RetrofitHelper.get(pairingCodeWrapper);

        assertNotNull("Pairing code parsed", pairingCode);
        String code = pairingCode.getPairingCode();
        // Pairing code XXX XXX XXX XXX
        org.junit.Assert.assertTrue("Pairing code format", code.matches("\\d{3}( \\d{3}){3}"));
    }

    @Test
    public void testBindAndCommandUrlsEncodeIdentity() {
        String secret = "test+/&=";
        okhttp3.HttpUrl rpc = okhttp3.HttpUrl.get(BindParams.createBindRpcUrl(
                "test & screen", DEVICE_ID, "token", secret, "sid", "gsid"));
        okhttp3.HttpUrl command = mCommandManager.postCommand("test & screen", DEVICE_ID,
                "token", secret, "sid", "gsid", java.util.Collections.singletonMap("count", "0")).request().url();
        for (okhttp3.HttpUrl url : new okhttp3.HttpUrl[]{rpc, command}) {
            org.junit.Assert.assertEquals(secret, url.queryParameter("screenIdSecret"));
            org.junit.Assert.assertEquals("test & screen", url.queryParameter("name"));
            org.junit.Assert.assertEquals("true", url.queryParameter("enforce_screen_id_secret_validation"));
        }
    }

    @Test
    public void testThatFirstBindDataIsNotEmpty() {
        TokenInfo screen = getScreen();

        CommandList bindData = getFirstBind(screen.getLoungeToken());

        assertNotNull("Contains bind data", bindData);
        assertNotNull(bindData.getParam(CommandItem.TYPE_SESSION_ID));
        assertNotNull(bindData.getParam(CommandItem.TYPE_G_SESSION_ID));
    }

    @Ignore("Expired token")
    @Test
    public void testThatRequestInSuccessfulRaw() throws IOException {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", DefaultHeaders.APP_USER_AGENT);

        Response response = OkHttpManager.instance().doPostRequest("https://www.youtube.com/api/lounge/bc/bind?device=LOUNGE_SCREEN&theme=cl" +
                        "&capabilities=dsp%2Cmic%2Cdpa" + "&mdxVersion=2&VER=8&v=2&t=1&app=lb-v4&id=2a026ce9-4429-4c5e-8ef5-0101eddf5671&AID=42&zx" +
                        "=xxxxxxxxxxxx&RID=1337&name=SmartTubeNext" + "%20on%20Yuriy%27s%20Fire%20TV&loungeIdToken=AGdO5p" +
                        "-IRMDTZHHW3EtJN26YLqcM_a1UqaC8WwXGENvetjadXhf0a3tiTZqSUEO5SzNbft" + "-ASL5gG9oW7jKspjLpMD5nFTcKXIWtTyHU4HtLioA9COHHVwE", headers,
                "count=0", "application/x-www-form-urlencoded");

        String content = response.body().string();
        assertNotNull("Contains bind data", content);
    }

    @Test
    public void testLiveReadAndStateUpdate() throws IOException {
        TokenInfo screen = getScreen();
        String token = screen.getLoungeToken();
        CommandList bind = getFirstBind(token);
        assertNotNull(bind);
        String sid = bind.getParam(CommandItem.TYPE_SESSION_ID);
        String gsid = bind.getParam(CommandItem.TYPE_G_SESSION_ID);
        Map<String, String> state = CommandParams.packageCommands(
                CommandParams.getOnStateChange(0, 0, CommandParams.STATE_IDLE));
        retrofit2.Response<Void> sent = mCommandManager.postCommand(
                SCREEN_NAME, DEVICE_ID, token, mScreenSecret, sid, gsid, state).execute();
        org.junit.Assert.assertTrue("State response " + sent.code(), sent.isSuccessful());
        String url = BindParams.createBindRpcUrl(SCREEN_NAME, DEVICE_ID, token, mScreenSecret, sid, gsid);
        OkHttpClient client = new OkHttpClient.Builder().readTimeout(45, TimeUnit.SECONDS).build();
        try (Response response = client.newCall(new Builder().url(url).build()).execute()) {
            org.junit.Assert.assertTrue("Read response " + response.code(), response.isSuccessful());
            org.junit.Assert.assertTrue("Expected channel data", response.body().byteStream().read() >= 0);
        }
    }

    @Ignore("Long running test")
    @Test
    public void testBindStream() throws IOException {
        TokenInfo screen = getScreen();

        CommandList firstBind = getFirstBind(screen.getLoungeToken());

        String sessionId = firstBind.getParam(CommandItem.TYPE_SESSION_ID);
        String gSessionId = firstBind.getParam(CommandItem.TYPE_G_SESSION_ID);

        String url = BindParams.createBindRpcUrl(
                SCREEN_NAME,
                DEVICE_ID,
                screen.getLoungeToken(),
                mScreenSecret,
                sessionId,
                gSessionId);
        Request request = new Builder().url(url).build();
        OkHttpClient.Builder builder = new OkHttpClient.Builder();

        // Read infinitely
        builder.readTimeout(0, TimeUnit.MILLISECONDS);

        OkHttpClient client = builder.build();

        Response response = client.newCall(request).execute();

        InputStream in = response.body().byteStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in));
        String result = "";
        String line = "";

        while((line = reader.readLine()) != null) {
            result += line + "\n";

            if (line.equals("]") && !result.endsWith("\"noop\"]\n]\n")) {
                System.out.println("New chunk: \n" + result);
                CommandList commandInfos = toObject(result);
                result = "";
            }
        }

        response.body().close();
    }

    private CommandList getFirstBind(String loungeToken) {
        Call<CommandList> bindDataWrapper = mCommandManager.getSessionData(SCREEN_NAME, DEVICE_ID, loungeToken, mScreenSecret, 0);

        return RetrofitHelper.get(bindDataWrapper);
    }

    private TokenInfo getScreen() {
        Call<ScreenId> screenIdWrapper = mInfoManager.createScreenId();
        ScreenId screenId = RetrofitHelper.get(screenIdWrapper);
        assertNotNull(screenId);
        org.junit.Assert.assertTrue(screenId.isComplete());
        mScreenSecret = screenId.getSecret();

        Call<TokenInfoList> tokenInfoListWrapper = mInfoManager.getTokenInfo(screenId.getScreenId());
        TokenInfoList tokenInfoList = RetrofitHelper.get(tokenInfoListWrapper);

        return tokenInfoList.getTokenInfos().get(0);
    }

    private CommandList toObject(String result) {
        return mAdapter.read(new ByteArrayInputStream(result.getBytes(Charset.forName("UTF-8"))));
    }
}