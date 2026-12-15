package com.liskovsoft.youtubeapi.lounge.models.bind;

import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPath;

public class ScreenId {
    @JsonPath("$.screenId")
    private String mScreenId;

    @JsonPath("$.screenIdSecret")
    private String mSecret;

    public String getSecret() {
        return mSecret;
    }

    public boolean isComplete() {
        return mScreenId != null && !mScreenId.isEmpty() && mSecret != null && !mSecret.isEmpty();
    }

    public String getScreenId() {
        return mScreenId;
    }
}
