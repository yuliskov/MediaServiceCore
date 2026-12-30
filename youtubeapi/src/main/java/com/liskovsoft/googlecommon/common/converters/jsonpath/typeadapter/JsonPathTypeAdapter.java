package com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.ParseContext;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.spi.json.GsonJsonProvider;
import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPathObj;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.googlecommon.common.converters.jsonpath.JsonPath;
import com.liskovsoft.googlecommon.common.helpers.ReflectionHelper;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class JsonPathTypeAdapter<T> {
    private static final String TAG = JsonPathTypeAdapter.class.getSimpleName();
    private final ParseContext mParser;
    private final Class<?> mType;
    private final Map<Class<?>, List<Binding>> mBindings = new ConcurrentHashMap<>();

    public JsonPathTypeAdapter(ParseContext parser, Class<?> type) {
        mParser = parser;
        mType = type;
    }

    public JsonPathTypeAdapter(ParseContext parser, Type type) {
        mParser = parser;
        mType = (Class<?>) type;
    }

    @SuppressWarnings("unchecked")
    public final T read(InputStream is) {
        is = process(is);

        String jsonContent = null;

        String[] jsonPath = getJsonPath(getGenericType());

        if (jsonPath != null) { // annotation on the same collection class
            DocumentContext parser = mParser.parse(is);
            for (String path : jsonPath) {
                try {
                    jsonContent = parser.read(path).toString();
                    break;
                } catch (PathNotFoundException e) {
                    Log.e(TAG, e.getMessage());
                }
            }
        } else { // annotation on field
            jsonContent = Helpers.toString(is);
        }

        T result = (T) readType(getGenericType(), jsonContent);

        //if (result == null) {
        //    // Dump root object
        //    ReflectionHelper.dumpDebugInfo(getGenericType(), jsonContent);
        //}

        return result;
    }

    /**
     * Enable additional processing like skipping first line etc
     */
    protected InputStream process(InputStream is) {
        return is;
    }

    private Class<?> getGenericType() {
        return mType;
    }

    private Object readType(Class<?> type, Object jsonContent) {
        if (type == null || jsonContent == null) {
            return null;
        }

        Object obj = null;
        boolean done = false;

        try {
            Constructor<?> constructor = type.getConstructor();
            obj = constructor.newInstance();

            DocumentContext parser = jsonContent instanceof String
                    ? mParser.parse((String) jsonContent) : mParser.parse(jsonContent);

            for (Binding binding : getBindings(type)) {
                boolean result = processField(binding, obj, parser);

                // At least one field is set
                if (result) {
                    done = true;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return done ? obj : null;
    }

    private List<Binding> getBindings(Class<?> type) {
        List<Binding> bindings = mBindings.get(type);
        if (bindings == null) {
            bindings = new ArrayList<>();
            for (Field field : ReflectionHelper.getAllFields(type)) {
                JsonPath annotation = field.getAnnotation(JsonPath.class);
                if (annotation != null) {
                    field.setAccessible(true);
                    bindings.add(new Binding(field, annotation.value()));
                }
            }
            mBindings.put(type, bindings);
        }
        return bindings;
    }

    private static final class Binding {
        private static final Pattern PROPERTIES = Pattern.compile("\\$(?:\\.\\w+)+");
        final Field field;
        final String[] paths;
        final String[] properties;

        Binding(Field field, String[] paths) {
            this.field = field;
            this.paths = paths;
            properties = paths.length == 1 && PROPERTIES.matcher(paths[0]).matches()
                    ? paths[0].substring(2).split("\\.") : null;
        }

        Object read(DocumentContext parser) {
            // Missing optional properties otherwise throw once per format. Let JsonPath convert all present values,
            // including numbers and objects containing explicit nulls.
            if (properties != null && parser.configuration().jsonProvider().getClass() == GsonJsonProvider.class
                    && parser.configuration().getOptions().isEmpty()
                    && parser.configuration().getEvaluationListeners().isEmpty()) {
                Object value = parser.json();
                for (String property : properties) {
                    if (!(value instanceof JsonObject)) {
                        break;
                    }
                    value = ((JsonObject) value).get(property);
                    if (value == null) {
                        return null;
                    }
                }
            }

            for (String path : paths) {
                try {
                    return parser.read(path);
                } catch (PathNotFoundException e) {
                    Log.d(TAG, field.getDeclaringClass().getSimpleName() + ": Path not found: " + path);
                }
            }
            return null;
        }
    }

    private boolean processField(Binding binding, Object obj, DocumentContext parser) {
        Field field = binding.field;
        Object jsonVal = binding.read(parser);
        boolean done = false;
        if (jsonVal == null) {
            return false;
        }

        try {
            if (JsonPathObj.class.isAssignableFrom(field.getType())) {
                Object val = readType(field.getType(), jsonVal);
                field.set(obj, val);
            } else if (jsonVal instanceof JsonArray) {
                List<Object> list = null;
                Class<?> myType = ReflectionHelper.getGenericParamType(field);

                if (myType == null) {
                    Log.e(TAG, "Please, supply generic field for the list type: " + field);
                    return false;
                }

                for (Object jsonObj : (JsonArray) jsonVal) {
                    Object item;

                    if (jsonObj instanceof JsonPrimitive) {
                        item = parsePrimitive((JsonPrimitive) jsonObj);
                    } else {
                        item = readType(myType, jsonObj);
                    }

                    if (item != null) {
                        if (list == null) {
                            list = new ArrayList<>();
                        }

                        list.add(item);
                    }
                }

                field.set(obj, list);
            } else if (jsonVal instanceof JsonPrimitive) {
                Object val = parsePrimitive((JsonPrimitive) jsonVal);

                field.set(obj, val);
            } else if (jsonVal instanceof JsonObject) {
                Object val = readType(field.getType(), jsonVal);
                field.set(obj, val);
            }

            done = field.get(obj) != null; // field is set
        } catch (IllegalArgumentException e) {
            Log.d(TAG, "%s: Incompatible json value found %s. Same path on different types?", field.getType().getSimpleName(), jsonVal);
        } catch (IllegalAccessException e) {
            Log.d(TAG, "%s: Illegal access with value %s.", field.getType().getSimpleName(), jsonVal);
        }

        return done;
    }

    private String[] getJsonPath(Class<?> type) {
        JsonPath annotation = type.getAnnotation(JsonPath.class);
        return annotation != null ? annotation.value() : null;
    }

    private Object parsePrimitive(JsonPrimitive jsonVal) {
        Object val;

        if (jsonVal.isNumber()) {
            if (jsonVal.toString().contains(".")) {
                val = jsonVal.getAsFloat(); // Float
            } else {
                val = jsonVal.getAsInt(); // Integer
            }
        } else if (jsonVal.isBoolean()) {
            val = jsonVal.getAsBoolean(); // Boolean
        } else {
            val = jsonVal.getAsString(); // String
        }

        return val;
    }
}
