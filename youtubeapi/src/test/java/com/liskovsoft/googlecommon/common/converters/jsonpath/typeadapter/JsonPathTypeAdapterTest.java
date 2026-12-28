package com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter;

import static org.junit.Assert.assertEquals;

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
    public static class Result {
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
