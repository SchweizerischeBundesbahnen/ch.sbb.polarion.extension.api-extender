package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.polarion.core.util.logging.Logger;
import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.XWikiException;
import com.xpn.xwiki.api.spi.IXWikiIntegrationUtilityFacade;
import com.xpn.xwiki.api.spi.provider.XWikiFacadeProvider;
import com.xpn.xwiki.render.DefaultXWikiRenderingEngine;
import com.xpn.xwiki.render.XWikiRenderer;
import com.xpn.xwiki.web.XWikiEngineContext;
import com.xpn.xwiki.web.XWikiServletContext;
import jakarta.servlet.ServletContext;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

/**
 * Adds {@link Velocity2WikiPageExtractRenderer} and {@link Velocity2WikiPageRestoreRenderer} to the rendering engine of Classic Wiki Pages.
 * <p>
 * The engine belongs to the XWiki instance which the {@code /polarion/wiki} web application keeps in its servlet context.
 * The web application creates its XWiki on the first wiki request and renders that request at once.
 * So the first check creates the XWiki the same way, and the first request already finds the renderers.
 * XWiki replaces the engine on a cache reset, so a background task checks it periodically.
 * The engine has no API to add a renderer at a given position of the chain, so its private fields are replaced by reflection.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Velocity2WikiPageInstaller {

    private static final Logger logger = Logger.getLogger(Velocity2WikiPageInstaller.class);

    static final String WIKI_CONTEXT_PATH = "/polarion/wiki";
    static final String XWIKI_ATTRIBUTE = "xwiki";
    // WikiPlugin of Polarion also sets a URL when it creates an XWiki without a request.
    private static final String CONTEXT_URL = "http://localhost" + WIKI_CONTEXT_PATH;
    static final String EXTRACT_RENDERER_NAME = "velocity2";
    static final String RESTORE_RENDERER_NAME = "velocity2restore";
    // The name DefaultXWikiRenderingEngine registers XWikiVelocityRenderer under.
    static final String VELOCITY_RENDERER_NAME = "velocity";
    private static final Set<String> OWN_RENDERER_CLASSES = Set.of(
            Velocity2WikiPageExtractRenderer.class.getName(), Velocity2WikiPageRestoreRenderer.class.getName());
    private static final long CHECK_INTERVAL_SECONDS = 2;

    private static ScheduledExecutorService scheduler;
    private static ServletContext servletContext;

    /**
     * @param context any servlet context of this extension; Polarion allows cross-context access, so it reaches the wiki web application
     */
    public static synchronized void start(@NotNull ServletContext context) {
        servletContext = context;
        if (scheduler == null) {
            scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "velocity2-wiki-page-installer");
                thread.setDaemon(true);
                return thread;
            });
            scheduler.scheduleWithFixedDelay(Velocity2WikiPageInstaller::check, 0, CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
        }
    }

    public static synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        DefaultXWikiRenderingEngine engine = findEngine();
        if (engine != null) {
            uninstall(engine);
        }
        servletContext = null;
    }

    private static void check() {
        check(Velocity2WikiPageInstaller::createMainXWiki);
    }

    static void check(@NotNull BooleanSupplier createMainXWiki) {
        try {
            DefaultXWikiRenderingEngine engine = findEngine();
            if (engine == null && createMainXWiki.getAsBoolean()) {
                engine = findEngine();
            }
            if (engine != null) {
                install(engine);
            }
        } catch (RuntimeException e) {
            logger.error("Cannot add Velocity 2 renderers to Classic Wiki Pages", e);
        }
    }

    /**
     * @return the servlet context of the wiki web application, or {@code null} before {@link #start(ServletContext)}
     */
    public static synchronized @Nullable ServletContext wikiServletContext() {
        return servletContext != null ? servletContext.getContext(WIKI_CONTEXT_PATH) : null;
    }

    /**
     * Creates the XWiki of the wiki web application the way its first request does: with the same engine context.
     * {@link XWiki#getMainXWiki(XWikiContext)} stores it in the servlet context and synchronizes on {@link XWiki}, so a wiki request at the same time reuses it.
     *
     * @return {@code true} if the wiki web application had no XWiki before
     */
    static boolean createMainXWiki() {
        // Polarion sets the facade while the wiki web application starts, which can be after this check.
        IXWikiIntegrationUtilityFacade utilityFacade = XWikiFacadeProvider.utilityFacade;
        if (utilityFacade == null) {
            return false;
        }
        return createMainXWiki(utilityFacade::wrapSecureEngineContext, XWiki::getMainXWiki);
    }

    /**
     * @param secureWrapper wraps the engine context the way the wiki web application does for each request
     */
    static boolean createMainXWiki(@NotNull UnaryOperator<XWikiEngineContext> secureWrapper, @NotNull MainXWikiFactory factory) {
        ServletContext wikiContext = wikiServletContext();
        if (wikiContext == null || wikiContext.getAttribute(XWIKI_ATTRIBUTE) != null) {
            return false;
        }
        try {
            factory.create(newMainContext(wikiContext, secureWrapper, CONTEXT_URL));
        } catch (XWikiException e) {
            throw new IllegalStateException("Cannot create the XWiki of Classic Wiki Pages", e);
        }
        logger.info("XWiki of Classic Wiki Pages is created");
        return true;
    }

    /**
     * @param secureWrapper wraps the engine context the way the wiki web application does for each request
     */
    static @NotNull XWikiContext newMainContext(@NotNull ServletContext wikiContext, @NotNull UnaryOperator<XWikiEngineContext> secureWrapper, @NotNull String url) {
        XWikiContext context = new XWikiContext();
        try {
            context.setURL(URI.create(url).toURL());
        } catch (MalformedURLException e) {
            throw new IllegalStateException(e);
        }
        context.setEngineContext(secureWrapper.apply(new XWikiServletContext(wikiContext)));
        context.setMode(XWikiContext.MODE_SERVLET);
        return context;
    }

    @FunctionalInterface
    interface MainXWikiFactory {
        void create(@NotNull XWikiContext context) throws XWikiException;
    }

    private static synchronized @Nullable DefaultXWikiRenderingEngine findEngine() {
        ServletContext wikiContext = wikiServletContext();
        if (wikiContext != null && wikiContext.getAttribute(XWIKI_ATTRIBUTE) instanceof XWiki xwiki
                && xwiki.getRenderingEngine() instanceof DefaultXWikiRenderingEngine engine) {
            return engine;
        }
        return null;
    }

    /**
     * @return {@code true} if the renderers were added, {@code false} if this bundle's renderers were already there
     */
    static synchronized boolean install(@NotNull DefaultXWikiRenderingEngine engine) {
        List<XWikiRenderer> renderers = getRenderers(engine);
        List<XWikiRenderer> others = renderers.stream().filter(renderer -> !isOwn(renderer)).toList();
        Map<String, XWikiRenderer> rendererMap = getRendererMap(engine);
        // The output goes back right after Velocity v1.4, so wiki markup and macros apply to it as to any Velocity output,
        // but Velocity v1.4 never evaluates it. Without a Velocity renderer, the output goes back right away.
        int restoreIndex = others.indexOf(rendererMap.get(VELOCITY_RENDERER_NAME)) + 1;

        if (renderers.size() == others.size() + 2 && renderers.get(0) instanceof Velocity2WikiPageExtractRenderer
                && renderers.get(restoreIndex + 1) instanceof Velocity2WikiPageRestoreRenderer) {
            return false;
        }
        Velocity2WikiPageExtractRenderer extract = new Velocity2WikiPageExtractRenderer();
        Velocity2WikiPageRestoreRenderer restore = new Velocity2WikiPageRestoreRenderer();
        List<XWikiRenderer> newRenderers = new ArrayList<>();
        newRenderers.add(extract);
        newRenderers.addAll(others.subList(0, restoreIndex));
        newRenderers.add(restore);
        newRenderers.addAll(others.subList(restoreIndex, others.size()));

        Map<String, XWikiRenderer> newRendererMap = new LinkedHashMap<>();
        newRendererMap.put(EXTRACT_RENDERER_NAME, extract);
        if (restoreIndex == 0) {
            newRendererMap.put(RESTORE_RENDERER_NAME, restore);
        }
        rendererMap.forEach((name, renderer) -> {
            if (!isOwn(renderer)) {
                newRendererMap.put(name, renderer);
                if (VELOCITY_RENDERER_NAME.equals(name) && restoreIndex > 0) {
                    newRendererMap.put(RESTORE_RENDERER_NAME, restore);
                }
            }
        });

        setRenderers(engine, newRenderers, newRendererMap);
        logger.info("Velocity 2 rendering of Classic Wiki Pages is installed");
        return true;
    }

    static synchronized void uninstall(@NotNull DefaultXWikiRenderingEngine engine) {
        List<XWikiRenderer> newRenderers = new ArrayList<>(getRenderers(engine).stream().filter(renderer -> !isOwn(renderer)).toList());
        Map<String, XWikiRenderer> newRendererMap = new LinkedHashMap<>();
        getRendererMap(engine).forEach((name, renderer) -> {
            if (!isOwn(renderer)) {
                newRendererMap.put(name, renderer);
            }
        });
        setRenderers(engine, newRenderers, newRendererMap);
    }

    /**
     * Renderers of a previous bundle version come from another class loader, so they are found by class name.
     */
    private static boolean isOwn(@NotNull XWikiRenderer renderer) {
        return OWN_RENDERER_CLASSES.contains(renderer.getClass().getName());
    }

    @SuppressWarnings("unchecked")
    private static @NotNull List<XWikiRenderer> getRenderers(@NotNull DefaultXWikiRenderingEngine engine) {
        return new ArrayList<>((List<XWikiRenderer>) readField(engine, "renderers"));
    }

    @SuppressWarnings("unchecked")
    private static @NotNull Map<String, XWikiRenderer> getRendererMap(@NotNull DefaultXWikiRenderingEngine engine) {
        return new LinkedHashMap<>((Map<String, XWikiRenderer>) readField(engine, "renderermap"));
    }

    /**
     * Rendering threads iterate over the renderer list without a lock.
     * New collections replace the old ones, so a running rendering keeps iterating over a list which does not change.
     */
    private static void setRenderers(@NotNull DefaultXWikiRenderingEngine engine, @NotNull List<XWikiRenderer> renderers, @NotNull Map<String, XWikiRenderer> rendererMap) {
        // getRendererList() casts the list to ArrayList, and the map field is declared as HashMap.
        writeField(engine, "renderermap", new LinkedHashMap<>(rendererMap));
        writeField(engine, "renderers", new ArrayList<>(renderers));
    }

    // DefaultXWikiRenderingEngine has no API to change its renderers, so the private fields are the only way in.
    @SuppressWarnings("java:S3011")
    private static Object readField(@NotNull Object target, @NotNull String name) {
        try {
            Field field = DefaultXWikiRenderingEngine.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot read " + name + " of the XWiki rendering engine", e);
        }
    }

    // DefaultXWikiRenderingEngine has no API to change its renderers, so the private fields are the only way in.
    @SuppressWarnings("java:S3011")
    private static void writeField(@NotNull Object target, @NotNull String name, @NotNull Object value) {
        try {
            Field field = DefaultXWikiRenderingEngine.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot write " + name + " of the XWiki rendering engine", e);
        }
    }
}
