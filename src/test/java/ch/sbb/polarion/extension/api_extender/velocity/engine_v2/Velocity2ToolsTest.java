package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import org.apache.velocity.tools.generic.DateTool;
import org.apache.velocity.tools.generic.DisplayTool;
import org.apache.velocity.tools.generic.MathTool;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Stack;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class Velocity2ToolsTest {

    private static final ClassLoader EMBEDDED = Velocity2ToolsTest.class.getClassLoader();
    private static URLClassLoader foreignLoader;

    /**
     * Loads the Velocity Tools classes from the same jar again, the way the Polarion bundle has its own copy of them.
     */
    @BeforeAll
    static void createForeignLoader() {
        URL toolsJar = MathTool.class.getProtectionDomain().getCodeSource().getLocation();
        foreignLoader = new URLClassLoader(new URL[]{toolsJar}, EMBEDDED) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.startsWith(Velocity2Tools.TOOLS_PACKAGE)) {
                    return super.loadClass(name, resolve);
                }
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    return loaded != null ? loaded : findClass(name);
                }
            }
        };
    }

    @AfterAll
    static void closeForeignLoader() throws IOException {
        foreignLoader.close();
    }

    /**
     * A loader like {@link #foreignLoader} which also lacks SLF4J, the way the Polarion bundle does.
     */
    private static URLClassLoader loaderWithoutSlf4j() {
        URL toolsJar = MathTool.class.getProtectionDomain().getCodeSource().getLocation();
        return new URLClassLoader(new URL[]{toolsJar}, EMBEDDED) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.slf4j.")) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.startsWith(Velocity2Tools.TOOLS_PACKAGE)) {
                    return super.loadClass(name, resolve);
                }
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    return loaded != null ? loaded : findClass(name);
                }
            }
        };
    }

    private static Object foreignTool(Class<?> toolClass, Map<String, Object> configuration) throws ReflectiveOperationException {
        Object tool = foreignLoader.loadClass(toolClass.getName()).getConstructor().newInstance();
        tool.getClass().getMethod("configure", Map.class).invoke(tool, configuration);
        return tool;
    }

    private static Object foreignMathTool() throws ReflectiveOperationException {
        Object tool = foreignLoader.loadClass(MathTool.class.getName()).getConstructor().newInstance();
        assertNotSame(MathTool.class, tool.getClass());
        return tool;
    }

    @Test
    void replacesForeignTool() throws ReflectiveOperationException {
        assertInstanceOf(MathTool.class, Velocity2Tools.embeddedTool(foreignMathTool(), EMBEDDED));
    }

    @Test
    void keepsEmbeddedTool() {
        MathTool tool = new MathTool();
        assertSame(tool, Velocity2Tools.embeddedTool(tool, EMBEDDED));
    }

    @Test
    void keepsOtherValues() {
        assertSame("text", Velocity2Tools.embeddedTool("text", EMBEDDED));
        assertNull(Velocity2Tools.embeddedTool(null, EMBEDDED));
    }

    @Test
    void keepsForeignToolWithoutEmbeddedClass() throws ReflectiveOperationException, IOException {
        Object tool = foreignMathTool();
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            assertSame(tool, Velocity2Tools.embeddedTool(tool, empty));
        }
    }

    @Test
    void copiesVariables() throws ReflectiveOperationException {
        Map<String, Object> variables = new HashMap<>();
        variables.put("math", foreignMathTool());
        variables.put("name", "World");
        variables.put("empty", null);

        Map<String, Object> result = Velocity2Tools.withEmbeddedTools(variables, EMBEDDED);

        assertInstanceOf(MathTool.class, result.get("math"));
        assertEquals("World", result.get("name"));
        assertTrue(result.containsKey("empty"));
        assertNotSame(MathTool.class, variables.get("math").getClass());
    }

    @Test
    void rendererUsesEmbeddedTool() {
        Supplier<Map<String, Object>> variables = () -> Map.of("math", assertDoesNotThrow(Velocity2ToolsTest::foreignMathTool));
        Map<String, Object> result = new Velocity2ScriptRenderer().run(Map.of(
                Velocity2ScriptRenderer.PARAM_SCRIPT, "$math.add(1, 2)",
                Velocity2ScriptRenderer.PARAM_LOG_TAG, "test",
                Velocity2ScriptRenderer.PARAM_VARIABLES, variables));
        assertNull(result.get(Velocity2ScriptRenderer.RESULT_ERROR), String.valueOf(result));
        assertEquals("3", result.get(Velocity2ScriptRenderer.RESULT_HTML));
    }

    @Test
    void copiesConfigurationOfForeignTool() throws ReflectiveOperationException {
        Object foreign = foreignTool(DateTool.class, Map.of(
                "locale", "de_CH", "timezone", "Asia/Tokyo", "format", "yyyy", "safeMode", "true", "lockConfig", "true"));

        DateTool embedded = assertInstanceOf(DateTool.class, Velocity2Tools.embeddedTool(foreign, EMBEDDED));

        assertEquals(new Locale("de", "CH"), embedded.getLocale());
        assertEquals(TimeZone.getTimeZone("Asia/Tokyo"), embedded.getTimeZone());
        assertEquals("yyyy", embedded.getFormat());
        assertTrue(embedded.isSafeMode());
        assertTrue(embedded.isConfigLocked());
    }

    @Test
    void copiesClonesOfArrays() throws ReflectiveOperationException {
        Object foreign = foreignTool(DisplayTool.class, Map.of("truncateLength", "7", "allowedTags", "b,i"));

        DisplayTool embedded = assertInstanceOf(DisplayTool.class, Velocity2Tools.embeddedTool(foreign, EMBEDDED));

        assertEquals(7, embedded.getTruncateLength());
        assertArrayEquals(new String[]{"b", "i"}, embedded.getAllowedTags());
        assertNotSame(foreign.getClass().getMethod("getAllowedTags").invoke(foreign), embedded.getAllowedTags());
    }

    @Test
    void copiesConfigurationWhenTheForeignLoaderLacksSlf4j() throws ReflectiveOperationException, IOException {
        try (URLClassLoader loader = loaderWithoutSlf4j()) {
            Class<?> foreignClass = loader.loadClass(DateTool.class.getName());
            Object foreign = foreignClass.getConstructor().newInstance();
            Class<?> safeConfig = foreignClass.getSuperclass().getSuperclass().getSuperclass();
            assertThrows(NoClassDefFoundError.class, safeConfig::getDeclaredFields);
            setField(foreignClass, foreign, "timezone", TimeZone.getTimeZone("Asia/Tokyo"));
            setField(foreignClass.getSuperclass().getSuperclass(), foreign, "locale", Locale.FRANCE);

            DateTool embedded = assertInstanceOf(DateTool.class, Velocity2Tools.embeddedTool(foreign, EMBEDDED));

            assertEquals(TimeZone.getTimeZone("Asia/Tokyo"), embedded.getTimeZone());
            assertEquals(Locale.FRANCE, embedded.getLocale());
            assertFalse(embedded.isSafeMode());
        }
    }

    private static void setField(Class<?> level, Object target, String name, Object value) throws ReflectiveOperationException {
        Field field = level.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    void readsThroughPublicGetters() throws ReflectiveOperationException {
        Bean bean = new Bean();
        assertEquals(true, Velocity2Tools.readThroughGetter(bean, "safeMode"));
        assertEquals("x", Velocity2Tools.readThroughGetter(bean, "name"));
        assertNotEquals("x", Velocity2Tools.readThroughGetter(bean, "missing"));
        assertNotNull(Velocity2Tools.readThroughGetter(bean, "missing"));
    }

    @Test
    void copiesOnlyConfigurationTypes() {
        assertTrue(Velocity2Tools.isConfigurationType(int.class));
        assertTrue(Velocity2Tools.isConfigurationType(Locale.class));
        assertTrue(Velocity2Tools.isConfigurationType(Map.class));
        assertFalse(Velocity2Tools.isConfigurationType(Object.class));
        assertFalse(Velocity2Tools.isConfigurationType(Stack.class));
    }

    @Test
    void copiesPrimitivesAndMaps() {
        Settings source = new Settings();
        source.flag = true;
        source.letter = 'q';
        source.small = 1;
        source.shortValue = 2;
        source.number = 3;
        source.big = 4L;
        source.ratio = 5.5f;
        source.precise = 6.5d;
        source.boxed = 'w';
        source.options = new HashMap<>(Map.of("key", "value"));
        source.unit = TimeUnit.HOURS;
        source.state = new Object();
        Settings target = new Settings();

        Velocity2Tools.copyConfiguration(source, target);

        assertTrue(target.flag);
        assertEquals('q', target.letter);
        assertEquals(1, target.small);
        assertEquals(2, target.shortValue);
        assertEquals(3, target.number);
        assertEquals(4L, target.big);
        assertEquals(5.5f, target.ratio);
        assertEquals(6.5d, target.precise);
        assertEquals('w', target.boxed);
        assertEquals(Map.of("key", "value"), target.options);
        assertNotSame(source.options, target.options);
        assertEquals(TimeUnit.HOURS, target.unit);
        assertNull(target.state);
        assertEquals("fixed", target.constant);
    }

    @Test
    void copiesNothingBetweenDifferentClasses() {
        Settings target = new Settings();
        Velocity2Tools.copyConfiguration(new Bean(), target);
        assertEquals(0, target.number);
    }

    @Test
    void keepsDefaultsOfFieldsWithoutUsableGetter() throws ReflectiveOperationException, IOException {
        URL testClasses = Velocity2ToolsTest.class.getProtectionDomain().getCodeSource().getLocation();
        String probeName = Probe.class.getName();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{testClasses}, EMBEDDED) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.slf4j.")) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.equals(probeName)) {
                    return super.loadClass(name, resolve);
                }
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    return loaded != null ? loaded : findClass(name);
                }
            }
        }) {
            Class<?> foreignClass = loader.loadClass(probeName);
            assertNotSame(Probe.class, foreignClass);
            Object foreign = foreignClass.getConstructor().newInstance();
            foreignClass.getMethod("setFormat", String.class).invoke(foreign, "yyyy");
            assertThrows(NoClassDefFoundError.class, foreignClass::getDeclaredFields);
            Probe target = new Probe();

            Velocity2Tools.copyConfiguration(foreign, target);

            assertEquals("yyyy", target.getFormat());
            assertEquals(Locale.ROOT, target.locale);
            assertEquals("default", target.broken);
            assertEquals("default", target.hidden);
        }
    }

    /**
     * Declares an SLF4J logger, so a class loader without SLF4J cannot read its fields directly.
     */
    @SuppressWarnings("unused")
    public static class Probe {
        private Logger log;
        private String format = "default";
        private Locale locale = Locale.ROOT;
        private String broken = "default";
        private String hidden = "default";

        public String getFormat() {
            return format;
        }

        public void setFormat(String format) {
            this.format = format;
        }

        public String getLocale() {
            return "de";
        }

        public String getBroken() {
            throw new IllegalStateException("broken");
        }
    }

    @SuppressWarnings("unused")
    public static class Settings {
        private static String shared = "shared";
        private final String constant = "fixed";
        private boolean flag;
        private char letter;
        private byte small;
        private short shortValue;
        private int number;
        private long big;
        private float ratio;
        private double precise;
        private Character boxed;
        private Map<String, Object> options;
        private TimeUnit unit;
        private Object state;
    }

    public static class Bean {
        public boolean isSafeMode() {
            return true;
        }

        public String getName() {
            return "x";
        }
    }
}
