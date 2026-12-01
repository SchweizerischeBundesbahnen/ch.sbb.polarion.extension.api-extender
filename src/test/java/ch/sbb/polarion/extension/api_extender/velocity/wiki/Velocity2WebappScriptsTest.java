package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.web.XWikiEngineContext;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class Velocity2WebappScriptsTest {

    private final XWikiEngineContext engineContext = mock(XWikiEngineContext.class);
    private final Velocity2WebappScripts scripts = new Velocity2WebappScripts(engineContext);

    @Test
    void readsWebappFileWithOrWithoutLeadingSlash() {
        when(engineContext.getResourceAsStream("/templates/macros.vm"))
                .thenAnswer(invocation -> new ByteArrayInputStream("macros".getBytes(StandardCharsets.UTF_8)));

        assertEquals("macros", scripts.apply("/templates/macros.vm"));
        assertEquals("macros", scripts.apply("templates/macros.vm"));
        assertNull(scripts.apply("/templates/missing.vm"));
    }

    @Test
    void readErrorFailsWithItsCause() {
        when(engineContext.getResourceAsStream("/templates/broken.vm")).thenReturn(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("broken file");
            }
        });
        UncheckedIOException error = assertThrows(UncheckedIOException.class, () -> scripts.apply("templates/broken.vm"));
        assertEquals("broken file", error.getCause().getMessage());
    }

    @Test
    void rejectsParentFoldersAndEmptyNames() {
        assertNull(scripts.apply("/templates/../../conf.vm"));
        assertNull(scripts.apply("..\\conf.vm"));
        assertNull(scripts.apply(""));
        assertNull(scripts.apply(null));
        verify(engineContext, never()).getResourceAsStream(anyString());
    }

    @Test
    void wikiApplicationFilesNeedTheWikiApplication() {
        ServletContext wikiContext = mock(ServletContext.class);
        when(wikiContext.getResourceAsStream("/templates/macros.vm"))
                .thenAnswer(invocation -> new ByteArrayInputStream("macros".getBytes(StandardCharsets.UTF_8)));
        Velocity2WebappScripts wikiScripts = Velocity2WebappScripts.ofWikiApplication();

        try (MockedStatic<Velocity2WikiPageInstaller> installer = mockStatic(Velocity2WikiPageInstaller.class)) {
            installer.when(Velocity2WikiPageInstaller::wikiServletContext).thenReturn(null);
            assertNull(wikiScripts.apply("/templates/macros.vm"));

            installer.when(Velocity2WikiPageInstaller::wikiServletContext).thenReturn(wikiContext);
            assertEquals("macros", wikiScripts.apply("templates/macros.vm"));
        }
    }

    @Test
    void noWebappWithoutContext() {
        assertNull(Velocity2WebappScripts.of(null));
        XWikiContext context = new XWikiContext();
        assertNull(Velocity2WebappScripts.of(context));

        context.setEngineContext(engineContext);
        assertNotNull(Velocity2WebappScripts.of(context));
    }
}
