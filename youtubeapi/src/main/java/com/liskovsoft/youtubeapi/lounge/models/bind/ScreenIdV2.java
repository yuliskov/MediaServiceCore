package com.liskovsoft.youtubeapi.lounge.models.bind;

import androidx.annotation.NonNull;

import com.liskovsoft.googlecommon.common.converters.regexp.RegExp;
import com.liskovsoft.sharedutils.helpers.Helpers;

public class ScreenIdV2 {
    @RegExp({"\"screenId\"\\s*:\\s*\"([^\"]+)\"", ".*"})
    private String mScreenId;

    @RegExp("\"screenIdSecret\"\\s*:\\s*\"([^\"]+)\"")
    private String mScreenIdSecret;

    public String getScreenId() {
        return mScreenId;
    }

    public String getScreenIdSecret() {
        return mScreenIdSecret;
    }

    public static ScreenIdV2 fromString(String data) {
        if (data == null) {
            return null;
        }

        String[] split = data.split(",");

        if (split.length != 2) {
            return null;
        }

        ScreenIdV2 result = new ScreenIdV2();
        result.mScreenId = Helpers.parseStr(split, 0);
        result.mScreenIdSecret = Helpers.parseStr(split, 1);

        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return String.format("%s,%s", mScreenId, mScreenIdSecret);
    }
}
