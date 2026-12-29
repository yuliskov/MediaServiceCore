package com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.spi.json.GsonJsonProvider;
import com.jayway.jsonpath.spi.mapper.GsonMappingProvider;
import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPath;
import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPathObj;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class JsonPathTypeAdapterTest {
    @Test
    public void aCustomProviderCanResolveAnAbsentKey() {
        Configuration conf = Configuration.builder().jsonProvider(new GsonJsonProvider() {
            @Override
            public Object getMapValue(Object obj, String key) {
                return super.getMapValue(obj, "id".equals(key) ? "legacyId" : key);
            }
        }).mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<Base> adapter = new JsonPathTypeAdapter<>(
                com.jayway.jsonpath.JsonPath.using(conf), Base.class);
        Base result = adapter.read(new ByteArrayInputStream("{\"legacyId\":123}".getBytes(StandardCharsets.UTF_8)));

        assertEquals(123, result.id);
    }

    @Test
    public void presentPropertiesKeepJsonPathNumberAndNullHandling() {
        Configuration conf = Configuration.builder().jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<Result> adapter = new JsonPathTypeAdapter<>(
                com.jayway.jsonpath.JsonPath.using(conf), Result.class);

        String json = "{\"level\":1e-1,\"details\":{\"title\":null,\"name\":\"audio\"}}";
        Result result = adapter.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

        assertEquals(0.1f, result.level, 0.0001f);
        assertEquals("audio", result.details.title);
    }

    public static class Base {
        @JsonPath("$.id")
        private int id;
    }

    public static class Format extends Base {
        @JsonPath("$.audioTrack.id")
        private String audio;
        @JsonPath("$.tags[*]")
        private List<String> tags;
        @JsonPath({"$.title", "$.name"})
        private String title;
    }

    @Test
    public void repeatedReadsUseOnlyValuesFromTheCurrentResponse() {
        Configuration conf = Configuration.builder().jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<Format> adapter = new JsonPathTypeAdapter<>(
                com.jayway.jsonpath.JsonPath.using(conf), Format.class);
        String json = "{\"id\":1,\"audioTrack\":{\"id\":\"en\"},\"tags\":[\"a\",\"b\"],\"name\":\"audio\"}";
        Format first = adapter.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        Format second = adapter.read(new ByteArrayInputStream("{\"id\":2,\"audioTrack\":null}".getBytes(StandardCharsets.UTF_8)));

        assertEquals(1, ((Base) first).id);
        assertEquals("en", first.audio);
        assertEquals("b", first.tags.get(1));
        assertEquals("audio", first.title);
        assertEquals(2, ((Base) second).id);
        assertNull(second.audio);
        assertNull(second.tags);
        assertNull(second.title);
        assertNull(adapter.read(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8))));
    }

    public static class Result {
        @JsonPath("$.level")
        float level;
        @JsonPath("$.details")
        Item details;
        @JsonPath("$.metadata")
        Metadata metadata;
        @JsonPath("$.formats[*]")
        List<Item> formats;
    }

    public static class Metadata implements JsonPathObj {
        @JsonPath("$[1]")
        String language;
    }

    public static class Item {
        @JsonPath({"$.title", "$.name"})
        String title;
    }

    @Test
    public void nestedObjectsAndListElementsShareOneParse() {
        CountingProvider provider = new CountingProvider();
        Configuration conf = Configuration.builder().jsonProvider(provider)
                .mappingProvider(new GsonMappingProvider()).build();
        JsonPathTypeAdapter<Result> adapter = new JsonPathTypeAdapter<>(
                com.jayway.jsonpath.JsonPath.using(conf), Result.class);

        String json = "{\"metadata\":[0,\"de\"],\"details\":{\"title\":\"video\"},\"formats\":[{\"name\":\"audio\"},null,{},"
                + "{\"title\":\"video\",\"name\":\"ignored\"}]}";
        Result result = adapter.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

        assertEquals("video", result.details.title);
        assertEquals("de", result.metadata.language);
        assertEquals(2, result.formats.size());
        assertEquals("audio", result.formats.get(0).title);
        assertEquals("video", result.formats.get(1).title);
        assertEquals(1, provider.parses);
    }

    private static class CountingProvider extends GsonJsonProvider {
        int parses;

        @Override
        public Object parse(String json) {
            parses++;
            return super.parse(json);
        }
    }
}
