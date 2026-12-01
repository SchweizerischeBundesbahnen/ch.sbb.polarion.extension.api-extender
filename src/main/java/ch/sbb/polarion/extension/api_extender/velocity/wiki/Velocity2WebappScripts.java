package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.web.XWikiEngineContext;
import jakarta.servlet.ServletContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The files of {@code #parse} and {@code #include} in LiveDocs and Classic Wiki Pages.
 * Like the {@code WebappLoader} of Velocity v1.4 in the wiki, it reads the files of the wiki web application, for example {@code /templates/macros.vm}.
 */
public final class Velocity2WebappScripts implements UnaryOperator<String> {

    // ServletContext resource paths always start with "/", on every platform.
    private static final String ROOT = "/";

    private final @NotNull Function<String, InputStream> files;

    Velocity2WebappScripts(@NotNull XWikiEngineContext engineContext) {
        this.files = engineContext::getResourceAsStream;
    }

    private Velocity2WebappScripts(@NotNull Function<String, InputStream> files) {
        this.files = files;
    }

    /**
     * For callers without a wiki rendering, for example the {@code render} tool of {@code $velocityToolsV3}.
     * Finds the wiki web application on each read, so it works also when it starts after this object is created.
     */
    public static @NotNull Velocity2WebappScripts ofWikiApplication() {
        return new Velocity2WebappScripts(path -> {
            ServletContext wikiContext = Velocity2WikiPageInstaller.wikiServletContext();
            return wikiContext != null ? wikiContext.getResourceAsStream(path) : null;
        });
    }

    /**
     * @return {@code null} if the context has no web application
     */
    public static @Nullable Velocity2WebappScripts of(@Nullable XWikiContext context) {
        XWikiEngineContext engineContext = context != null ? context.getEngineContext() : null;
        return engineContext != null ? new Velocity2WebappScripts(engineContext) : null;
    }

    /**
     * @return the file content, or {@code null} if the file does not exist
     */
    @Override
    public @Nullable String apply(@Nullable String name) {
        if (name == null || name.isBlank() || List.of(name.split("[/\\\\]")).contains("..")) {
            return null;
        }
        String path = name.startsWith(ROOT) ? name : ROOT + name;
        try (InputStream stream = files.apply(path)) {
            return stream != null ? new String(stream.readAllBytes(), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the Velocity script '" + name + "'", e);
        }
    }
}
