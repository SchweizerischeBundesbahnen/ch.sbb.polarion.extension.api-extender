package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import org.apache.velocity.tools.generic.MathTool;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;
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
}
