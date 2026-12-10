package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.XWikiException;
import com.xpn.xwiki.web.XWikiEngineContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class Velocity2WikiPageScriptsTest {

    private final Map<String, String> files = new HashMap<>();
    private final Map<String, String> pages = new HashMap<>();
    private final Velocity2WikiPageScripts scripts = new Velocity2WikiPageScripts(files::get, pages::get);

    private final Velocity2WikiPageScripts.Wiki wiki = mock(Velocity2WikiPageScripts.Wiki.class);

    @BeforeAll
    static void setUpXWiki() {
        XWikiTestSupport.installLoggerFacade();
    }

    @Test
    void namesWithoutPrefixReadWebappFiles() {
        files.put("macros.vm", "#macro(a)#end");
        pages.put("macros.vm", "page");

        assertEquals("#macro(a)#end", scripts.apply("macros.vm"));
        assertNull(scripts.apply("missing.vm"));
    }

    @Test
    void namesWithoutPrefixFindNothingWithoutWebapp() {
        Velocity2WikiPageScripts withoutFiles = new Velocity2WikiPageScripts(null, pages::get);

        assertNull(withoutFiles.apply("macros.vm"));
        assertNull(withoutFiles.apply(null));
    }

    @Test
    void prefixReadsWikiPage() {
        pages.put("Space.Library", "#macro(a)A#end");

        assertEquals("#macro(a)A#end", scripts.apply("wiki:Space.Library"));
        assertNull(scripts.apply("wiki:Space.Missing"));
        assertNull(scripts.apply("wiki:"));
        assertNull(scripts.apply("wiki: "));
    }

    @Test
    void pageWithRegionsGivesOnlyTheirCode() {
        pages.put("Space.Library", """
                1 UI library
                {code:none}#hello("example"){code}
                {velocityV2}#macro(hello $x){pre}*$x*{/pre}#end{velocityV2}
                Some text
                {velocityV2}#set($libraryLoaded = true){velocityV2}""");

        assertEquals("#macro(hello $x){pre}*$x*{/pre}#end\n#set($libraryLoaded = true)", scripts.apply("wiki:Space.Library"));
    }

    @Test
    void pageWithoutRegionsGivesWholeContent() {
        assertEquals("{pre}#macro(a)#end{/pre}", Velocity2WikiPageScripts.velocityCode("{pre}#macro(a)#end{/pre}"));
    }

    @Test
    void readsPageWhichUserMayView() throws XWikiException {
        when(wiki.find("Testing.Library")).thenReturn(new Velocity2WikiPageScripts.Page("project/elibrary/page/Testing.Library", () -> "#macro(a)#end"));
        when(wiki.mayView("project/elibrary/page/Testing.Library")).thenReturn(true);

        assertEquals("#macro(a)#end", Velocity2WikiPageScripts.readPage(wiki, "Testing.Library"));
    }

    @Test
    void pageWhichUserMayNotViewIsNotFound() throws XWikiException {
        AtomicBoolean read = new AtomicBoolean();
        when(wiki.find("Testing.Secret")).thenReturn(new Velocity2WikiPageScripts.Page("project/elibrary/page/Testing.Secret", () -> {
            read.set(true);
            return "#set($secret = 1)";
        }));
        when(wiki.mayView(anyString())).thenReturn(false);

        assertNull(Velocity2WikiPageScripts.readPage(wiki, "Testing.Secret"));
        assertFalse(read.get());
    }

    @Test
    void missingPageIsNotFound() throws XWikiException {
        assertNull(Velocity2WikiPageScripts.readPage(wiki, "Testing.Missing"));
        verify(wiki, never()).mayView(anyString());
    }

    @Test
    void nameWithoutSpaceGetsCurrentSpace() {
        assertEquals("project/elibrary/page/Testing/Library", Velocity2WikiPageScripts.fullName("Library", "project/elibrary/page/Testing"));
        assertEquals("Testing.Library", Velocity2WikiPageScripts.fullName("Testing.Library", "project/elibrary/page/Testing"));
        assertEquals("project/lib/page/Ui/Page", Velocity2WikiPageScripts.fullName("project/lib/page/Ui/Page", "project/elibrary/page/Testing"));
        assertEquals("Library", Velocity2WikiPageScripts.fullName("Library", null));
        assertEquals("Library", Velocity2WikiPageScripts.fullName("Library", " "));
    }

    @Test
    void readErrorFailsWithItsCause() throws XWikiException {
        XWikiException cause = new XWikiException();
        when(wiki.find("Testing.Broken")).thenThrow(cause);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> Velocity2WikiPageScripts.readPage(wiki, "Testing.Broken"));
        assertSame(cause, error.getCause());
    }

    @Test
    void noPagesWithoutWiki() {
        assertNull(Velocity2WikiPageScripts.of(null));
        XWikiContext context = new XWikiContext();

        assertNull(Velocity2WikiPageScripts.readPage(context, "Testing.Library"));
        Velocity2WikiPageScripts resources = Velocity2WikiPageScripts.of(context);
        assertNotNull(resources);
        assertNull(resources.apply("wiki:Testing.Library"));
        assertNull(resources.apply("templates/macros.vm"));
    }

    @Test
    void ofContextReadsWebappFiles() {
        XWikiContext context = new XWikiContext();
        XWikiEngineContext engineContext = mock(XWikiEngineContext.class);
        when(engineContext.getResourceAsStream("/templates/macros.vm"))
                .thenReturn(new ByteArrayInputStream("macros".getBytes(StandardCharsets.UTF_8)));
        context.setEngineContext(engineContext);

        UnaryOperator<String> resources = Velocity2WikiPageScripts.of(context);

        assertNotNull(resources);
        assertEquals("macros", resources.apply("templates/macros.vm"));
    }

    @Test
    void xwikiMissingPageIsNotFound() throws XWikiException {
        XWikiContext context = new XWikiContext();
        XWiki xwiki = mock(XWiki.class);
        context.setWiki(xwiki);

        assertNull(Velocity2WikiPageScripts.readPage(context, "Testing.Library"));
        verify(xwiki).getDocument("Testing.Library", context);
        verify(xwiki, never()).getRightService();
    }

    @Test
    void xwikiNameStaysWithoutOpenedPage() throws XWikiException {
        XWikiContext context = new XWikiContext();
        XWiki xwiki = mock(XWiki.class);
        context.setWiki(xwiki);

        assertNull(Velocity2WikiPageScripts.readPage(context, "Library"));
        verify(xwiki).getDocument("Library", context);
    }
}
