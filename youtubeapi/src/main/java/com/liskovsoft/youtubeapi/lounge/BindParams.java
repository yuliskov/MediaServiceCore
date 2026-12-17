package com.liskovsoft.youtubeapi.lounge;

import okhttp3.HttpUrl;

public class BindParams {
    //public static final String DEVICE_ID = "2a026ce9-4429-4c5e-8ef5-0101eddf5671"; // Should be random UUID
    public static final String ZX = "xxxxxxxxxxxx";
    public static final String RID = "1337";
    public static final String AID = "42";
    public static final String APP = "lb-v4";
    public static final String ACCESS_TYPE = "permanent";
    public static final String QR = "1";
    private static final String BASE_BIND_URL = "https://www.youtube.com/api/lounge/bc/bind" +
            "?device=LOUNGE_SCREEN" +
            "&theme=cl" +
            "&capabilities=dsp%2Cmic%2Cdpa" +
            "&enforce_screen_id_secret_validation=true" +
            "&mdxVersion=2" +
            "&VER=8" +
            "&v=2" +
            "&t=1" +
            "&app=" + APP +
            "&AID=" + AID +
            "&zx=" + ZX;

    public static final String TEST_DATA_URL = BASE_BIND_URL + "&MODE=init";
    public static final String BIND_DATA_URL = BASE_BIND_URL + "&RID=" + BindParams.RID;
    private static final String BIND_RPC_URL = BASE_BIND_URL + "&RID=rpc&CI=0";

    public static String createBindRpcUrl(String screenName,
                                          String deviceId,
                                          String loungeToken,
                                          String screenIdSecret,
                                          String sessionId,
                                          String gSessionId) {
        HttpUrl baseUrl = HttpUrl.parse(BIND_RPC_URL);
        if (baseUrl == null) {
            return String.format("%s&name=%s&id=%s&loungeIdToken=%s&screenIdSecret=%s&SID=%s&gsessionid=%s",
                    BIND_RPC_URL,
                    screenName,
                    deviceId,
                    loungeToken,
                    screenIdSecret,
                    sessionId,
                    gSessionId);
        }

        HttpUrl.Builder builder = baseUrl.newBuilder()
                .addQueryParameter("name", screenName)
                .addQueryParameter("id", deviceId)
                .addQueryParameter("loungeIdToken", loungeToken)
                .addQueryParameter("SID", sessionId)
                .addQueryParameter("gsessionid", gSessionId);

        if (screenIdSecret != null) {
            builder.addQueryParameter("screenIdSecret", screenIdSecret);
        }

        return builder.build().toString();
    }
}
