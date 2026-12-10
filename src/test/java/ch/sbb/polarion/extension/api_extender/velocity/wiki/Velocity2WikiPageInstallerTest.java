package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.XWikiException;
import com.xpn.xwiki.api.spi.provider.XWikiFacadeProvider;
import com.xpn.xwiki.render.DefaultXWikiRenderingEngine;
import com.xpn.xwiki.render.XWikiRenderer;
import com.xpn.xwiki.web.XWikiEngineContext;
import com.xpn.xwiki.web.XWikiServletContext;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class Velocity2WikiPageInstallerTest {

    @BeforeAll
    static void installXWikiFacades() {
        XWikiTestSupport.installLoggerFacade();
    }

    private final XWikiRenderer velocity = mock(XWikiRenderer.class);
    private final XWikiRenderer wiki = mock(XWikiRenderer.class);
    private DefaultXWikiRenderingEngine engine;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        engine = mock(DefaultXWikiRenderingEngine.class);
        Map<String, XWikiRenderer> map = new LinkedHashMap<>();
        map.put("velocity", velocity);
        map.put("wiki", wiki);
        setField("renderers", new ArrayList<>(List.of(velocity, wiki)));
        setField("renderermap", map);
    }

    @Test
    void installAddsExtractFirstAndRestoreAfterVelocity() throws ReflectiveOperationException {
        assertTrue(Velocity2WikiPageInstaller.install(engine));

        List<?> renderers = (List<?>) getField("renderers");
        assertEquals(4, renderers.size());
        assertInstanceOf(Velocity2WikiPageExtractRenderer.class, renderers.get(0));
        assertSame(velocity, renderers.get(1));
        assertInstanceOf(Velocity2WikiPageRestoreRenderer.class, renderers.get(2));
        assertSame(wiki, renderers.get(3));
        assertEquals(List.of("velocity2", "velocity", "velocity2restore", "wiki"), new ArrayList<>(((Map<?, ?>) getField("renderermap")).keySet()));
    }

    @Test
    void withoutVelocityRendererRestoreFollowsExtract() throws ReflectiveOperationException {
        setField("renderers", new ArrayList<>(List.of(wiki)));
        setField("renderermap", new LinkedHashMap<>(Map.of("wiki", wiki)));
        assertTrue(Velocity2WikiPageInstaller.install(engine));

        List<?> renderers = (List<?>) getField("renderers");
        assertInstanceOf(Velocity2WikiPageExtractRenderer.class, renderers.get(0));
        assertInstanceOf(Velocity2WikiPageRestoreRenderer.class, renderers.get(1));
        assertSame(wiki, renderers.get(2));
        assertFalse(Velocity2WikiPageInstaller.install(engine));
    }

    @Test
    void installMovesRestoreOfOlderVersionAfterVelocity() throws ReflectiveOperationException {
        // An older version put the restore renderer at the end of the chain.
        XWikiRenderer extract = new Velocity2WikiPageExtractRenderer();
        XWikiRenderer restore = new Velocity2WikiPageRestoreRenderer();
        setField("renderers", new ArrayList<>(List.of(extract, velocity, wiki, restore)));
        Map<String, XWikiRenderer> map = new LinkedHashMap<>();
        map.put("velocity2", extract);
        map.put("velocity", velocity);
        map.put("wiki", wiki);
        map.put("velocity2restore", restore);
        setField("renderermap", map);
        assertTrue(Velocity2WikiPageInstaller.install(engine));

        List<?> renderers = (List<?>) getField("renderers");
        assertEquals(4, renderers.size());
        assertInstanceOf(Velocity2WikiPageRestoreRenderer.class, renderers.get(2));
        assertSame(wiki, renderers.get(3));
    }

    @Test
    void installReplacesListInsteadOfChangingIt() throws ReflectiveOperationException {
        Object before = getField("renderers");
        Velocity2WikiPageInstaller.install(engine);
        assertNotSame(before, getField("renderers"));
        assertEquals(2, ((List<?>) before).size());
    }

    @Test
    void secondInstallDoesNothing() throws ReflectiveOperationException {
        Velocity2WikiPageInstaller.install(engine);
        assertFalse(Velocity2WikiPageInstaller.install(engine));
        assertEquals(4, ((List<?>) getField("renderers")).size());
    }

    @Test
    void uninstallRestoresOriginalChain() throws ReflectiveOperationException {
        Velocity2WikiPageInstaller.install(engine);
        Velocity2WikiPageInstaller.uninstall(engine);

        assertEquals(List.of(velocity, wiki), getField("renderers"));
        assertEquals(List.of("velocity", "wiki"), new ArrayList<>(((Map<?, ?>) getField("renderermap")).keySet()));
    }

    @Test
    void startChecksWikiContextAndStopEndsChecks() {
        ServletContext context = mock(ServletContext.class);
        Velocity2WikiPageInstaller.start(context);
        Velocity2WikiPageInstaller.start(context);
        verify(context, timeout(5000).atLeastOnce()).getContext(Velocity2WikiPageInstaller.WIKI_CONTEXT_PATH);
        Velocity2WikiPageInstaller.stop();
        Velocity2WikiPageInstaller.stop();
    }

    @Test
    void contextWithoutXWikiIsSkipped() {
        ServletContext wikiContext = mock(ServletContext.class);
        when(wikiContext.getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE)).thenReturn("not an XWiki");
        ServletContext context = mock(ServletContext.class);
        when(context.getContext(Velocity2WikiPageInstaller.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);

        Velocity2WikiPageInstaller.start(context);
        verify(wikiContext, timeout(5000).atLeastOnce()).getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE);
        assertDoesNotThrow(Velocity2WikiPageInstaller::stop);
    }

    @Test
    void failingCheckIsLogged() {
        ServletContext wikiContext = mock(ServletContext.class);
        when(wikiContext.getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE)).thenThrow(new IllegalStateException("not ready")).thenReturn("not an XWiki");
        ServletContext context = mock(ServletContext.class);
        when(context.getContext(Velocity2WikiPageInstaller.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);

        Velocity2WikiPageInstaller.start(context);
        verify(wikiContext, timeout(5000).atLeastOnce()).getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE);
        assertDoesNotThrow(Velocity2WikiPageInstaller::stop);
    }

    @Test
    void newMainContextUsesWikiServletContext() {
        ServletContext wikiContext = mock(ServletContext.class);
        XWikiEngineContext secureContext = mock(XWikiEngineContext.class);
        List<XWikiEngineContext> wrapped = new ArrayList<>();

        XWikiContext context = Velocity2WikiPageInstaller.newMainContext(wikiContext, engineContext -> {
            wrapped.add(engineContext);
            return secureContext;
        }, "http://localhost/polarion/wiki");

        assertSame(secureContext, context.getEngineContext());
        assertSame(wikiContext, assertInstanceOf(XWikiServletContext.class, wrapped.get(0)).getServletContext());
        assertEquals(XWikiContext.MODE_SERVLET, context.getMode());
        assertEquals("/polarion/wiki", context.getURL().getPath());
    }

    @Test
    void createMainXWikiCreatesItWithWrappedWikiContext() throws ReflectiveOperationException {
        ServletContext wikiContext = withWikiContext();
        XWikiEngineContext secureContext = mock(XWikiEngineContext.class);
        List<XWikiContext> created = new ArrayList<>();
        try {
            assertTrue(Velocity2WikiPageInstaller.createMainXWiki(engineContext -> secureContext, created::add));

            assertEquals(1, created.size());
            assertSame(secureContext, created.get(0).getEngineContext());
            verify(wikiContext).getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE);
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void createMainXWikiWrapsXWikiException() throws ReflectiveOperationException {
        withWikiContext();
        XWikiException failure = new XWikiException();
        UnaryOperator<XWikiEngineContext> identity = UnaryOperator.identity();
        Velocity2WikiPageInstaller.MainXWikiFactory failingFactory = context -> {
            throw failure;
        };
        try {
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> Velocity2WikiPageInstaller.createMainXWiki(identity, failingFactory));
            assertSame(failure, e.getCause());
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void newMainContextRejectsUnknownUrlProtocol() {
        ServletContext wikiContext = mock(ServletContext.class);
        UnaryOperator<XWikiEngineContext> identity = UnaryOperator.identity();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> Velocity2WikiPageInstaller.newMainContext(wikiContext, identity, "unknown://localhost"));
        assertInstanceOf(MalformedURLException.class, e.getCause());
    }

    @Test
    void createMainXWikiDoesNothingWhenWikiContextHasXWiki() throws ReflectiveOperationException {
        ServletContext wikiContext = withWikiContext();
        when(wikiContext.getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE)).thenReturn("an XWiki");
        try {
            assertFalse(Velocity2WikiPageInstaller.createMainXWiki(UnaryOperator.identity(), context -> fail("must not create")));
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void createMainXWikiWaitsForUtilityFacade() throws ReflectiveOperationException {
        ServletContext wikiContext = withWikiContext();
        try {
            assertNull(XWikiFacadeProvider.utilityFacade);
            assertFalse(Velocity2WikiPageInstaller.createMainXWiki());
            verifyNoInteractions(wikiContext);
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void createMainXWikiDoesNothingWithoutWikiContext() throws ReflectiveOperationException {
        try {
            setServletContext(null);
            assertFalse(Velocity2WikiPageInstaller.createMainXWiki(UnaryOperator.identity(), context -> fail("must not create")));
            setServletContext(mock(ServletContext.class));
            assertFalse(Velocity2WikiPageInstaller.createMainXWiki(UnaryOperator.identity(), context -> fail("must not create")));
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void checkLooksForEngineAgainAfterCreation() throws ReflectiveOperationException {
        ServletContext wikiContext = withWikiContext();
        try {
            Velocity2WikiPageInstaller.check(() -> true);
            verify(wikiContext, times(2)).getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE);
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void checkDoesNotLookAgainWithoutCreation() throws ReflectiveOperationException {
        ServletContext wikiContext = withWikiContext();
        try {
            Velocity2WikiPageInstaller.check(() -> false);
            verify(wikiContext, times(1)).getAttribute(Velocity2WikiPageInstaller.XWIKI_ATTRIBUTE);
        } finally {
            setServletContext(null);
        }
    }

    @Test
    void checkLogsFailedCreation() throws ReflectiveOperationException {
        withWikiContext();
        try {
            assertDoesNotThrow(() -> Velocity2WikiPageInstaller.check(() -> {
                throw new IllegalStateException("cannot create");
            }));
        } finally {
            setServletContext(null);
        }
    }

    private static ServletContext withWikiContext() throws ReflectiveOperationException {
        ServletContext wikiContext = mock(ServletContext.class);
        ServletContext context = mock(ServletContext.class);
        when(context.getContext(Velocity2WikiPageInstaller.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);
        setServletContext(context);
        return wikiContext;
    }

    private static void setServletContext(ServletContext context) throws ReflectiveOperationException {
        Field field = Velocity2WikiPageInstaller.class.getDeclaredField("servletContext");
        field.setAccessible(true);
        field.set(null, context);
    }

    private void setField(String name, Object value) throws ReflectiveOperationException {
        Field field = DefaultXWikiRenderingEngine.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(engine, value);
    }

    private Object getField(String name) throws ReflectiveOperationException {
        Field field = DefaultXWikiRenderingEngine.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(engine);
    }
}
