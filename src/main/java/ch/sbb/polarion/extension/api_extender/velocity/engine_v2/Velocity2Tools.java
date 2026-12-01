package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Replaces the Velocity Tools objects of Polarion with instances of the embedded Velocity Tools.
 * <p>
 * Since Polarion 2612 the built-in tools ({@code $math}, {@code $esc} and others) are Velocity Tools 3.1 classes
 * of the bundle {@code com.polarion.alm.ui}. That bundle does not import SLF4J. Velocity 2 introspects the declared methods
 * of a context object, so it fails on these classes with {@code NoClassDefFoundError: org/slf4j/Logger}.
 * The embedded classes of the same name see SLF4J, and Velocity 2 can introspect them.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Velocity2Tools {

    static final String TOOLS_PACKAGE = "org.apache.velocity.tools.";

    /**
     * @param variables the variables of a Velocity 2 context
     * @param loader    the class loader of the embedded Velocity Tools
     * @return a copy of the variables, with each foreign tool replaced by a new embedded tool of the same class name
     */
    static @NotNull Map<String, Object> withEmbeddedTools(@NotNull Map<String, Object> variables, @NotNull ClassLoader loader) {
        Map<String, Object> result = new HashMap<>(variables);
        result.replaceAll((name, value) -> embeddedTool(value, loader));
        return result;
    }

    /**
     * @return a new embedded tool, or the value itself if it is not a foreign tool or has no embedded counterpart
     */
    static @Nullable Object embeddedTool(@Nullable Object value, @NotNull ClassLoader loader) {
        if (value == null || !value.getClass().getName().startsWith(TOOLS_PACKAGE)) {
            return value;
        }
        try {
            Class<?> embeddedClass = Class.forName(value.getClass().getName(), true, loader);
            return embeddedClass == value.getClass() ? value : embeddedClass.getConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            return value;
        }
    }
}
