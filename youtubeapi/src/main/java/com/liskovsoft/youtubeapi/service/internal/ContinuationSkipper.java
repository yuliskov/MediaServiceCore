package com.liskovsoft.youtubeapi.service.internal;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.BaseMediaGroup;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class ContinuationSkipper {
    public interface PageLoader {
        BaseMediaGroup load(BaseMediaGroup group);
    }

    public interface Cancellation {
        boolean isCancelled();
    }

    /**
     * Upper bound on requests per call. A feed that keeps producing new tokens without
     * reaching content would otherwise never end.
     */
    private static final int MAX_PAGES = 50;

    private ContinuationSkipper() {
    }

    public static BaseMediaGroup load(BaseMediaGroup start, PageLoader loader, Cancellation cancellation) {
        BaseMediaGroup page = start;
        Set<String> seenKeys = new HashSet<>();
        seenKeys.add(start.getNextPageKey());
        int requests = 0;

        // A page can contain only hidden items and still have an advancing continuation key.
        while (!cancellation.isCancelled()) {
            if (requests >= MAX_PAGES) {
                page.setNextPageKey(null);
                return page;
            }

            requests++;
            page = loader.load(page);

            if (page == null || cancellation.isCancelled()) {
                return null;
            }

            String nextKey = page.getNextPageKey();
            if (nextKey == null) {
                return page;
            }
            if (!seenKeys.add(nextKey)) {
                page.setNextPageKey(null);
                if (Helpers.equals(start.getMediaItems(), page.getMediaItems())) {
                    page.setMediaItems(Collections.emptyList());
                }
                return page;
            }
            if (!page.isEmpty()) {
                return page;
            }
        }

        return null;
    }
}
