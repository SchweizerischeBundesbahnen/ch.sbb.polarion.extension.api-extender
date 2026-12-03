package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.TimeZone;

/**
 * Replaces the Velocity Tools objects of Polarion with instances of the embedded Velocity Tools.
 * <p>
 * Since Polarion 2612 the built-in tools ({@code $math}, {@code $esc} and others) are Velocity Tools 3.1 classes
 * of the bundle {@code com.polarion.alm.ui}. That bundle does not import SLF4J. Velocity 2 introspects the declared methods
 * of a context object, so it fails on these classes with {@code NoClassDefFoundError: org/slf4j/Logger}.
 * The embedded classes of the same name see SLF4J, and Velocity 2 can introspect them.
 * <p>
 * The embedded tool gets the configuration of the Polarion tool, so that both render the same output:
 * locale, time zone, formats and the other settings that the tools keep in their fields.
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
     * @return a new embedded tool with the configuration of the given one, or the value itself if it is not a foreign tool
     * or has no embedded counterpart
     */
    static @Nullable Object embeddedTool(@Nullable Object value, @NotNull ClassLoader loader) {
        if (value == null || !value.getClass().getName().startsWith(TOOLS_PACKAGE)) {
            return value;
        }
        try {
            Class<?> embeddedClass = Class.forName(value.getClass().getName(), true, loader);
            if (embeddedClass == value.getClass()) {
                return value;
            }
            Object embedded = embeddedClass.getConstructor().newInstance();
            copyConfiguration(value, embedded);
            return embedded;
        } catch (ReflectiveOperationException | LinkageError e) {
            return value;
        }
    }

    /**
     * Copies the configuration fields of a foreign tool into an embedded tool of the same class name.
     * <p>
     * Both classes have the same hierarchy, so the copy walks it level by level and copies each instance field
     * that holds a configuration value. The foreign class loader cannot resolve every field: {@code SafeConfig}
     * declares an SLF4J logger. The fields of such a level are read through their public getters instead.
     */
    static void copyConfiguration(@NotNull Object source, @NotNull Object target) {
        Class<?> sourceLevel = source.getClass();
        Class<?> targetLevel = target.getClass();
        while (sourceLevel != null && targetLevel != null && sourceLevel != Object.class
                && sourceLevel.getName().equals(targetLevel.getName())) {
            for (Field targetField : targetLevel.getDeclaredFields()) {
                if (isConfigurationField(targetField)) {
                    copyField(source, sourceLevel, target, targetField);
                }
            }
            sourceLevel = sourceLevel.getSuperclass();
            targetLevel = targetLevel.getSuperclass();
        }
    }

    private static boolean isConfigurationField(@NotNull Field field) {
        int modifiers = field.getModifiers();
        return !Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers) && !field.isSynthetic() && isConfigurationType(field.getType());
    }

    /**
     * @return whether a field of this type holds a configuration value: a value that the copy can share or clone,
     * not runtime state such as an engine, a context, a logger or an iterator stack
     */
    static boolean isConfigurationType(@NotNull Class<?> type) {
        return type.isPrimitive() || type.isEnum() || type == String.class || type == String[].class
                || Number.class.isAssignableFrom(type) || type == Boolean.class || type == Character.class
                || type == Locale.class || type == TimeZone.class || type == ResourceBundle.class || type == Map.class;
    }

    private static void copyField(@NotNull Object source, @NotNull Class<?> sourceLevel, @NotNull Object target, @NotNull Field targetField) {
        try {
            Object value = readField(source, sourceLevel, targetField.getName());
            if (value == NOT_READABLE || (value != null && !wrap(targetField.getType()).isInstance(value))) {
                return;
            }
            targetField.setAccessible(true);
            targetField.set(target, copyOf(value));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // The field keeps the default of the embedded tool.
        }
    }

    private static final Object NOT_READABLE = new Object();

    /**
     * @return the value of the field, read directly or through its public getter, or {@link #NOT_READABLE}
     */
    static @Nullable Object readField(@NotNull Object source, @NotNull Class<?> sourceLevel, @NotNull String name) throws ReflectiveOperationException {
        try {
            Field field = sourceLevel.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(source);
        } catch (LinkageError e) {
            return readThroughGetter(source, name);
        }
    }

    /**
     * Reads a field through a public getter: {@code isName()} or {@code getName()}.
     * Public methods resolve without the types of the other members, which a foreign class loader may lack.
     *
     * @return the value, or {@link #NOT_READABLE} if there is no such getter
     */
    static @Nullable Object readThroughGetter(@NotNull Object source, @NotNull String name) throws ReflectiveOperationException {
        String suffix = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String getter : new String[]{"is" + suffix, "get" + suffix}) {
            try {
                Method method = source.getClass().getMethod(getter);
                return method.invoke(source);
            } catch (NoSuchMethodException e) {
                // Try the next getter name.
            }
        }
        return NOT_READABLE;
    }

    private static @Nullable Object copyOf(@Nullable Object value) {
        if (value instanceof String[] array) {
            return array.clone();
        }
        if (value instanceof Map<?, ?> map) {
            return new LinkedHashMap<>(map);
        }
        return value;
    }

    private static @NotNull Class<?> wrap(@NotNull Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        return switch (type.getName()) {
            case "boolean" -> Boolean.class;
            case "char" -> Character.class;
            case "byte" -> Byte.class;
            case "short" -> Short.class;
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "float" -> Float.class;
            case "double" -> Double.class;
            default -> Void.class;
        };
    }
}
