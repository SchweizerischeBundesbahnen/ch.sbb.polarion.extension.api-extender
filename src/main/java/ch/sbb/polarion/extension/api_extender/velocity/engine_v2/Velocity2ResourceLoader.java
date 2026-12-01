package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import org.apache.velocity.exception.ResourceNotFoundException;
import org.apache.velocity.runtime.resource.Resource;
import org.apache.velocity.runtime.resource.loader.ResourceLoader;
import org.apache.velocity.util.ExtProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Gives {@code #parse} and {@code #include} the files of the current rendering.
 * <p>
 * All users share one engine, so each rendering sets its own file source with {@link #withResources(Function, Supplier)}.
 * Resource caching must stay off: Velocity caches by file name only, and the same name means another file in another project.
 */
public final class Velocity2ResourceLoader extends ResourceLoader {

    private final ThreadLocal<Function<String, String>> resources = new ThreadLocal<>();

    @Override
    public void init(ExtProperties configuration) {
        // The source comes with each rendering, not from the configuration.
    }

    /**
     * Runs the action with the file source. Each file is read once during the action.
     *
     * @param source the content of a file by its name, or {@code null} if the file does not exist
     */
    public <T> T withResources(@Nullable Function<String, String> source, @NotNull Supplier<T> action) {
        Function<String, String> previous = resources.get();
        resources.set(source != null ? cached(source) : null);
        try {
            return action.get();
        } finally {
            if (previous != null) {
                resources.set(previous);
            } else {
                resources.remove();
            }
        }
    }

    private static @NotNull Function<String, String> cached(@NotNull Function<String, String> source) {
        Map<String, String> cache = new HashMap<>();
        return name -> {
            if (!cache.containsKey(name)) {
                cache.put(name, source.apply(name));
            }
            return cache.get(name);
        };
    }

    @Override
    public Reader getResourceReader(String name, String encoding) {
        Function<String, String> source = resources.get();
        String content = source != null && name != null ? source.apply(name) : null;
        if (content == null) {
            throw new ResourceNotFoundException("Unable to find resource '" + name + "'");
        }
        return new StringReader(content);
    }

    @Override
    public boolean isSourceModified(Resource resource) {
        return false;
    }

    @Override
    public long getLastModified(Resource resource) {
        return 0;
    }
}
