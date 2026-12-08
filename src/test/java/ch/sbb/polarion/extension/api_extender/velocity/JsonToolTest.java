package ch.sbb.polarion.extension.api_extender.velocity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class JsonToolTest {

    private final JsonTool jsonTool = new JsonTool();

    @Test
    void parse_readsObjectNotation() {
        Object result = jsonTool.parse("""
                {
                  // settings
                  label: 'Assignee',
                  required: true,
                  max: 5,
                  ratio: 0.5,
                  empty: null,
                  tags: ['a', "b",],
                }""");

        Map<?, ?> map = assertInstanceOf(LinkedHashMap.class, result);
        assertEquals(List.of("label", "required", "max", "ratio", "empty", "tags"), new ArrayList<>(map.keySet()));
        assertEquals("Assignee", map.get("label"));
        assertEquals(true, map.get("required"));
        assertEquals(5, map.get("max"));
        assertEquals(0.5, map.get("ratio"));
        assertNull(map.get("empty"));
        assertEquals(List.of("a", "b"), map.get("tags"));
    }

    @Test
    void parse_readsStrictJson() {
        assertEquals(Map.of("owner", "jdoe", "list", List.of(1, 2)), jsonTool.parse("{\"owner\": \"jdoe\", \"list\": [1, 2]}"));
    }

    @Test
    void parse_readsArrayAndScalars() {
        assertEquals(List.of("x", 1), jsonTool.parse("['x', 1]"));
        assertEquals("text", jsonTool.parse("'text'"));
        assertEquals(42, jsonTool.parse("42"));
        assertEquals(false, jsonTool.parse("false"));
    }

    @Test
    void parse_resultIsMutable() {
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) jsonTool.parse("{a: 1}");
        map.putAll(Map.of("b", 2));
        assertEquals(2, map.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{a: }", "{a: 1", "{a: 1} trailing", "[1, 2]]", "{'a': undefined}"})
    void parse_returnsNullForInvalidText(String text) {
        assertNull(jsonTool.parse(text));
    }

    @Test
    void parse_returnsNullForNull() {
        assertNull(jsonTool.parse(null));
        assertNull(jsonTool.parse("null"));
    }

    @Test
    void toJson_writesStrictJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("owner", "jdoe");
        map.put("list", List.of("a", "b"));
        map.put("max", 5);
        map.put("flag", true);
        map.put("none", null);
        map.put("array", new int[]{1, 2});

        assertEquals("{\"owner\":\"jdoe\",\"list\":[\"a\",\"b\"],\"max\":5,\"flag\":true,\"none\":null,\"array\":[1,2]}", jsonTool.toJson(map));
    }

    @Test
    void toJson_writesScalars() {
        assertEquals("\"it's \\\"quoted\\\"\"", jsonTool.toJson("it's \"quoted\""));
        assertEquals("1.5", jsonTool.toJson(1.5));
        assertEquals("null", jsonTool.toJson(null));
    }

    @Test
    void toJson_escapesHtmlCharacters() {
        assertEquals("\"\\u003C/script\\u003E \\u0026\"", jsonTool.toJson("</script> &"));
    }

    @Test
    void toJson_keepsNonAsciiCharacters() {
        assertEquals("\"Zürich\"", jsonTool.toJson("Zürich"));
    }

    @Test
    void toJson_returnsNullForTooDeepNesting() {
        List<Object> nested = new ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            nested = new ArrayList<>(List.of(nested));
        }
        assertNull(jsonTool.toJson(nested));
    }

    @Test
    void toJson_writesParsedValueBack() {
        assertEquals("{\"label\":\"Project\",\"required\":true}", jsonTool.toJson(jsonTool.parse("{ label: 'Project', required: true, }")));
    }

    @Test
    void toJson_returnsNullForUnsupportedTypes() {
        assertNull(jsonTool.toJson(new Date()));
        assertNull(jsonTool.toJson(List.of("a", new Object())));
        assertNull(jsonTool.toJson(Map.of("a", Map.of("b", new Object()))));
        assertNull(jsonTool.toJson(Map.of(1, "a")));
    }

    @Test
    void toJson_returnsNullForSelfReference() {
        Map<String, Object> map = new HashMap<>();
        map.put("self", map);
        assertNull(jsonTool.toJson(map));
    }

    @Test
    void toJson_acceptsSameValueTwice() {
        List<String> shared = List.of("a");
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("x", shared);
        map.put("y", shared);
        assertEquals("{\"x\":[\"a\"],\"y\":[\"a\"]}", jsonTool.toJson(map));
    }
}
