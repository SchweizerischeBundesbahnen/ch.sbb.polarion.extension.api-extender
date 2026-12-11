package ch.sbb.polarion.extension.api_extender.velocity;

import com.fasterxml.jackson.core.JsonFactoryBuilder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.SerializableString;
import com.fasterxml.jackson.core.io.CharacterEscapes;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.polarion.core.util.logging.Logger;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Reads the object notation people write by hand and writes strict JSON.
 * <p>
 * Velocity has no try/catch, and an exception stops the whole page. So both methods log the error and return {@code null}.
 */
public class JsonTool {

    private static final Logger logger = Logger.getLogger(JsonTool.class);

    private static final ObjectMapper READER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES,
                    JsonReadFeature.ALLOW_SINGLE_QUOTES,
                    JsonReadFeature.ALLOW_TRAILING_COMMA,
                    JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    // The result often goes into a <script> element, where "</script>" in a value would end the element.
    private static final ObjectMapper WRITER = JsonMapper.builder(new JsonFactoryBuilder().characterEscapes(new HtmlSafeEscapes()).build()).build();

    /**
     * Parses JSON or the looser object notation: unquoted keys, single quotes, trailing commas and Java comments.
     *
     * @param text the text to parse
     * @return a {@code LinkedHashMap}, {@code ArrayList}, {@code String}, {@code Number} or {@code Boolean};
     * {@code null} for {@code null}, for the text {@code null} and when the text cannot be parsed
     */
    @Nullable
    public Object parse(@Nullable String text) {
        if (text == null) {
            return null;
        }
        try {
            return READER.readValue(text, Object.class);
        } catch (JsonProcessingException e) {
            logger.error("Cannot parse as JSON: " + text, e);
            return null;
        }
    }

    /**
     * Writes a value as strict JSON, which JavaScript reads with {@code JSON.parse}.
     * The characters {@code <}, {@code >} and {@code &} are written as Unicode escapes, so the result is safe in a {@code <script>} element.
     *
     * @param value a {@code Map} with {@code String} keys, a {@code Collection}, an array, a {@code String}, a {@code Number},
     *              a {@code Boolean} or {@code null}, also nested
     * @return the JSON text; {@code null} when the value or one of its elements has another type
     */
    @Nullable
    public String toJson(@Nullable Object value) {
        String unsupported = findUnsupported(value, Collections.newSetFromMap(new IdentityHashMap<>()));
        if (unsupported != null) {
            logger.error("Cannot write as JSON: " + unsupported);
            return null;
        }
        try {
            return WRITER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            logger.error("Cannot write as JSON", e);
            return null;
        }
    }

    /**
     * Polarion objects would make Jackson follow their getters through the whole object graph, so only plain data is written.
     */
    @Nullable
    private static String findUnsupported(@Nullable Object value, Set<Object> containers) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return null;
        }
        boolean isContainer = value instanceof Map || value instanceof Collection || value.getClass().isArray();
        if (!isContainer) {
            return "unsupported type " + value.getClass().getName();
        }
        if (!containers.add(value)) {
            return "the value contains itself";
        }
        String result = switch (value) {
            case Map<?, ?> map -> findUnsupportedInMap(map, containers);
            case Collection<?> collection -> findFirstUnsupported(collection, containers);
            default -> findFirstUnsupported(IntStream.range(0, Array.getLength(value)).mapToObj(i -> Array.get(value, i)).toList(), containers);
        };
        containers.remove(value);
        return result;
    }

    @Nullable
    private static String findUnsupportedInMap(Map<?, ?> map, Set<Object> containers) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                return "map key is not a String: " + key;
            }
        }
        return findFirstUnsupported(map.values(), containers);
    }

    @Nullable
    private static String findFirstUnsupported(Iterable<?> elements, Set<Object> containers) {
        for (Object element : elements) {
            String result = findUnsupported(element, containers);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    private static final class HtmlSafeEscapes extends CharacterEscapes {

        private static final int[] ESCAPES = CharacterEscapes.standardAsciiEscapesForJSON();

        static {
            ESCAPES['<'] = CharacterEscapes.ESCAPE_STANDARD;
            ESCAPES['>'] = CharacterEscapes.ESCAPE_STANDARD;
            ESCAPES['&'] = CharacterEscapes.ESCAPE_STANDARD;
        }

        @Override
        public int[] getEscapeCodesForAscii() {
            return ESCAPES;
        }

        @Override
        @Nullable
        public SerializableString getEscapeSequence(int ch) {
            return null;
        }
    }
}
