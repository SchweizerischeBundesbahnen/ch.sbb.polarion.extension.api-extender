package ch.sbb.polarion.extension.api_extender.velocity.tools_v3;

import ch.sbb.polarion.extension.api_extender.velocity.engine_v2.Velocity2ResourceLoader;
import com.polarion.core.util.logging.Logger;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.runtime.RuntimeConstants;
import org.apache.velocity.runtime.resource.loader.StringResourceLoader;
import org.apache.velocity.tools.generic.SafeConfig;
import org.apache.velocity.util.introspection.SecureUberspector;
import org.jetbrains.annotations.Nullable;

import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Renders a template string with the embedded Velocity 2 engine.
 * <p>
 * Velocity v1.4 never gives the page context to a tool, so the template sees only the variables given in the call.
 * Velocity v1.4 has no map literals, so variables are given as up to five key-value pairs or as one {@link Map}.
 * <p>
 * The engine has no file or class path resource loader. {@code #parse} and {@code #include} read only the files of the given source.
 * {@link SecureUberspector} blocks reflection, class loaders and {@link System}.
 * Errors return {@code null}: an exception in a Wiki Content block breaks the rendering of the whole block.
 */
public class SandboxedRenderTool extends SafeConfig {

    private static final String LOG_TAG = "velocityToolsV3.render";
    private static final Velocity2ResourceLoader RESOURCE_LOADER = new Velocity2ResourceLoader();
    private static final VelocityEngine ENGINE = createEngine();

    private final @Nullable Function<String, String> resources;

    public SandboxedRenderTool() {
        this(null);
    }

    /**
     * @param resources the content of a {@code #parse} or {@code #include} file by its name, {@code null} if the file does not exist
     */
    public SandboxedRenderTool(@Nullable Function<String, String> resources) {
        this.resources = resources;
    }

    private static VelocityEngine createEngine() {
        VelocityEngine engine = new VelocityEngine();
        engine.setProperty(RuntimeConstants.RESOURCE_LOADERS, "string,polarion");
        engine.setProperty("resource.loader.string.class", StringResourceLoader.class.getName());
        engine.setProperty("resource.loader.polarion." + RuntimeConstants.RESOURCE_LOADER_INSTANCE, RESOURCE_LOADER);
        engine.setProperty(RuntimeConstants.UBERSPECT_CLASSNAME, SecureUberspector.class.getName());
        // The engine is shared by all users, and inline macros are global by default.
        engine.setProperty(RuntimeConstants.VM_PERM_INLINE_LOCAL, true);
        engine.init();
        return engine;
    }

    // Polarion's Velocity v1.4 does not call varargs methods, so the key-value pairs have fixed overloads.

    public String eval(String template) {
        return render(template, new HashMap<>());
    }

    public String eval(String template, Map<?, ?> variables) {
        Map<String, Object> values = new HashMap<>();
        if (variables != null) {
            variables.forEach((key, value) -> values.put(String.valueOf(key), value));
        }
        return render(template, values);
    }

    public String eval(String template, Object k1, Object v1) {
        return render(template, toMap(k1, v1));
    }

    public String eval(String template, Object k1, Object v1, Object k2, Object v2) {
        return render(template, toMap(k1, v1, k2, v2));
    }

    public String eval(String template, Object k1, Object v1, Object k2, Object v2, Object k3, Object v3) {
        return render(template, toMap(k1, v1, k2, v2, k3, v3));
    }

    @SuppressWarnings("java:S107")
    public String eval(String template, Object k1, Object v1, Object k2, Object v2, Object k3, Object v3, Object k4, Object v4) {
        return render(template, toMap(k1, v1, k2, v2, k3, v3, k4, v4));
    }

    @SuppressWarnings("java:S107")
    public String eval(String template, Object k1, Object v1, Object k2, Object v2, Object k3, Object v3, Object k4, Object v4, Object k5, Object v5) {
        return render(template, toMap(k1, v1, k2, v2, k3, v3, k4, v4, k5, v5));
    }

    private String render(String template, Map<String, Object> values) {
        if (template == null) {
            return null;
        }
        StringWriter writer = new StringWriter();
        try {
            RESOURCE_LOADER.withResources(resources, () -> ENGINE.evaluate(new VelocityContext(values), writer, LOG_TAG, template));
        } catch (RuntimeException e) {
            // The engine logs to the SLF4J no-operation logger, so this is the only trace of the error.
            Logger.getLogger(SandboxedRenderTool.class).warn("Cannot render template: " + template, e);
            return null;
        }
        return writer.toString();
    }

    private static Map<String, Object> toMap(Object... keysAndValues) {
        Map<String, Object> values = new HashMap<>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) {
            values.put(String.valueOf(keysAndValues[i]), keysAndValues[i + 1]);
        }
        return values;
    }
}
