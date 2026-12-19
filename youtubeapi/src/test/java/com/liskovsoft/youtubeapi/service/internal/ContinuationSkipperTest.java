package com.liskovsoft.youtubeapi.service.internal;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.BaseMediaGroup;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.EmptyMediaGroup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ContinuationSkipperTest {
    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
    }

    @Test
    public void reachesContentBeyondTheFormerRequestLimit() {
        BaseMediaGroup content = page("after", false);
        AtomicInteger requests = new AtomicInteger();

        BaseMediaGroup result = ContinuationSkipper.load(page("0", false), previous -> {
            int request = requests.incrementAndGet();
            assertEquals(String.valueOf(request - 1), previous.getNextPageKey());
            return request <= 35 ? page(String.valueOf(request), true) : content;
        }, () -> false);

        assertSame(content, result);
        assertEquals(36, requests.get());
    }

    @Test
    public void stopsAfterThePageLimitWhenEveryPageIsFiltered() {
        AtomicInteger requests = new AtomicInteger();

        BaseMediaGroup result = ContinuationSkipper.load(page("start", false), previous -> {
            int request = requests.incrementAndGet();
            return page("key" + request, true);
        }, () -> false);

        assertEquals(50, requests.get());
        assertTrue(result.isEmpty());
        assertNull(result.getNextPageKey());
    }

    @Test
    public void returnsTheFinalPageWithItems() {
        BaseMediaGroup terminal = page(null, false);

        BaseMediaGroup result = ContinuationSkipper.load(page("start", false), previous -> {
            assertEquals("start", previous.getNextPageKey());
            return terminal;
        }, () -> false);

        assertSame(terminal, result);
        assertFalse(result.isEmpty());
        assertNull(result.getNextPageKey());
    }

    @Test
    public void returnsAnEmptyTerminalPageAsSuccess() {
        BaseMediaGroup terminal = page(null, true);

        assertSame(terminal, ContinuationSkipper.load(page("start", false), previous -> terminal, () -> false));
    }

    @Test
    public void clearsTheKeyWhenAFilteredPageRevisitsAnEarlierKey() {
        BaseMediaGroup first = page("first", false);
        BaseMediaGroup filtered = page("second", true);
        BaseMediaGroup terminal = page("first", true);
        AtomicInteger requests = new AtomicInteger();

        BaseMediaGroup result = ContinuationSkipper.load(first,
                previous -> requests.incrementAndGet() == 1 ? filtered : terminal, () -> false);

        assertEquals(2, requests.get());
        assertSame(terminal, result);
        assertNull(result.getNextPageKey());
        assertEquals("first", first.getNextPageKey());
    }

    @Test
    public void stopsWhenTheServerRepeatsTheStartingPage() {
        BaseMediaGroup start = page("start", false);
        BaseMediaGroup duplicate = page("start", false);

        BaseMediaGroup result = ContinuationSkipper.load(start, previous -> duplicate, () -> false);

        assertTrue(result.isEmpty());
        assertNull(result.getNextPageKey());
        assertFalse(start.isEmpty());
    }

    @Test
    public void leavesTheStartingPageIntactWhenTheRequestFails() {
        BaseMediaGroup start = page("start", false);

        assertNull(ContinuationSkipper.load(start, previous -> null, () -> false));
        assertEquals("start", start.getNextPageKey());
    }

    @Test
    public void cancellationStopsBeforeTheNextRequest() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger requests = new AtomicInteger();

        BaseMediaGroup result = ContinuationSkipper.load(page("start", false), previous -> {
            requests.incrementAndGet();
            cancelled.set(true);
            return page("next", true);
        }, cancelled::get);

        assertNull(result);
        assertEquals(1, requests.get());
    }

    private static BaseMediaGroup page(String key, boolean empty) {
        BaseMediaGroup group = new EmptyMediaGroup("unused", MediaGroup.TYPE_CHANNEL_UPLOADS, "Uploads");
        group.setNextPageKey(key);
        group.setMediaItems(empty ? Collections.emptyList() : Collections.singletonList(null));
        return group;
    }
}
