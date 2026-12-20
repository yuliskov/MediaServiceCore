package com.liskovsoft.youtubeapi.lounge;

import com.liskovsoft.googlecommon.common.converters.regexp.WithRegExp;
import com.liskovsoft.youtubeapi.lounge.models.bind.PairingCode;
import com.liskovsoft.youtubeapi.lounge.models.bind.ScreenId;
import com.liskovsoft.youtubeapi.lounge.models.bind.PairingCodeV2;
import com.liskovsoft.youtubeapi.lounge.models.bind.ScreenIdV2;

import retrofit2.Call;
import retrofit2.http.Field;
import retrofit2.http.FormUrlEncoded;
import retrofit2.http.GET;
import retrofit2.http.POST;

@WithRegExp
public interface BindManager {
    @GET("https://www.youtube.com/api/lounge/pairing/generate_screen_id")
    Call<ScreenId> createScreenId();

    @GET("https://www.youtube.com/api/lounge/pairing/generate_screen_id?enable_screen_id_secret_generation=true")
    Call<ScreenIdV2> createScreenIdV2();

    @FormUrlEncoded
    @POST("https://www.youtube.com/api/lounge/pairing/get_pairing_code?ctx=pair")
    Call<PairingCode> getPairingCode(@Field("lounge_token") String loungeToken,
                                     @Field("screen_id") String screenId,
                                     @Field("screen_name") String screenName,
                                     @Field("access_type") String accessType,
                                     @Field("app") String app);

    /**
     * The response is text/plain (just the code digits), so it must be parsed with the RegExp converter.
     * Previously lived in {@link InfoManager} (JsonPath converter), which returned null for the plain text body.
     */
    @FormUrlEncoded
    @POST("https://www.youtube.com/api/lounge/pairing/get_pairing_code?ctx=pair")
    Call<PairingCodeV2> getPairingCodeV2(@Field("lounge_token") String loungeToken,
                                         @Field("screen_id") String screenId,
                                         @Field("screenIdSecret") String screenIdSecret,
                                         @Field("enforce_screen_id_secret_validation") Boolean screenIdSecretValidation,
                                         @Field("screen_name") String screenName,
                                         @Field("access_type") String accessType,
                                         @Field("app") String app,
                                         @Field("device_id") String deviceId,
                                         @Field("qr") String qr);
}
