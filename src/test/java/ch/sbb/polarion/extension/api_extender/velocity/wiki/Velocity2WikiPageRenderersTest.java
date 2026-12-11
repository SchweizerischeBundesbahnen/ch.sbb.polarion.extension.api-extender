package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import ch.sbb.polarion.extension.generic.test_extensions.BundleJarsPrioritizingRunnableMockExtension;
import com.polarion.alm.server.ServerUiContext;
import com.polarion.alm.server.api.transaction.TransactionalExecutorImpl;
import com.polarion.alm.shared.UiContext;
import com.polarion.alm.shared.api.model.internal.RendererBase;
import com.polarion.alm.shared.api.transaction.ReadOnlyTransaction;
import com.polarion.alm.shared.api.utils.html.HtmlBuilderTarget;
import com.polarion.alm.shared.api.utils.html.HtmlBuilderTargetSelector;
import com.polarion.alm.shared.api.utils.html.HtmlFragmentBuilder;
import com.polarion.alm.ui.server.wiki.PageParameters;
import com.polarion.alm.wiki.IWikiService;
import com.polarion.platform.core.IPlatform;
import com.polarion.platform.core.PlatformContext;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.web.XWikiEngineContext;
import org.apache.velocity.VelocityContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(BundleJarsPrioritizingRunnableMockExtension.class)
class Velocity2WikiPageRenderersTest {

    @BeforeAll
    static void installXWikiFacades() {
        XWikiTestSupport.installLoggerFacade();
    }

    private final Velocity2WikiPageExtractRenderer extract = new Velocity2WikiPageExtractRenderer();
    private final Velocity2WikiPageRestoreRenderer restore = new Velocity2WikiPageRestoreRenderer();
    private final XWikiContext context = new XWikiContext();
    private final IWikiService wikiService = mock(IWikiService.class);
    private MockedStatic<PlatformContext> platformContext;

    @BeforeEach
    void setUp() {
        when(wikiService.getWikiRenderingContextMap()).thenReturn(Map.of("greeting", "Hello"));
        IPlatform platform = mock(IPlatform.class);
        when(platform.lookupService(IWikiService.class)).thenReturn(wikiService);
        platformContext = mockStatic(PlatformContext.class);
        platformContext.when(PlatformContext::getPlatform).thenReturn(platform);
    }

    @AfterEach
    void tearDown() {
        platformContext.close();
        Velocity2WikiOutputs.setOutputs(null);
    }

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{velocityV2Output\\.get\\('([a-z0-9]+)'\\)}");

    /**
     * Stands in for Velocity v1.4, which runs between the two renderers and resolves the $velocityV2Output references.
     */
    private static String velocity14(String source) {
        Velocity2WikiOutputs outputs = new Velocity2WikiOutputs();
        return REFERENCE.matcher(source).replaceAll(match -> Matcher.quoteReplacement(String.valueOf(outputs.get(match.group(1)))));
    }

    @Test
    void nullContentAndRestoreWithoutExtractAreHarmless() {
        assertEquals("text", restore.render("text", null, null, context));
        assertNull(extract.render(null, null, null, context));
        assertEquals(1, Velocity2WikiPageExtractRenderer.depth(context));
    }

    @Test
    void contentWithoutMarkerIsUnchanged() {
        assertEquals("#set($x = 1)$x", extract.render("#set($x = 1)$x", null, null, context));
        assertEquals("text", restore.render("text", null, null, context));
    }

    @Test
    void regionBecomesVelocityReference() {
        String extracted = extract.render("a {velocityV2}x{velocityV2}.txt", null, null, context);
        assertTrue(extracted.matches("a \\$\\{velocityV2Output\\.get\\('velocitytwo[a-z0-9]+'\\)}\\.txt"), extracted);
    }

    @Test
    void regionParsesWebappFile() {
        XWikiEngineContext engineContext = mock(XWikiEngineContext.class);
        when(engineContext.getResourceAsStream("/templates/lib.vm"))
                .thenReturn(new ByteArrayInputStream("#macro(badge $v)[$v]#end".getBytes(StandardCharsets.UTF_8)));
        context.setEngineContext(engineContext);

        String extracted = extract.render("{velocityV2}#parse('/templates/lib.vm')#badge('x'){velocityV2}", null, null, context);
        assertEquals("[x]", velocity14(extracted));
    }

    @Test
    void velocity14GetsRegionOutputs() {
        String extracted = extract.render("1.4: $x {velocityV2}#set($d = 1.5)$greeting $d{velocityV2}", null, null, context);
        assertFalse(extracted.contains("$greeting"), extracted);
        assertEquals("1.4: $x Hello 1.5", velocity14(extracted));
        assertEquals("1.4: $x Hello 1.5", restore.render("1.4: $x Hello 1.5", null, null, context));
    }

    @Test
    void restoreRemovesOutputsFromThread() {
        String extracted = extract.render("{velocityV2}x{velocityV2}", null, null, context);
        restore.render(velocity14(extracted), null, null, context);
        assertEquals("null", velocity14(extracted));
    }

    @Test
    void outputsStayWhileOuterPageRenders() {
        String outer = extract.render("{velocityV2}outer{velocityV2}", null, null, context);
        // A page which Velocity v1.4 of the outer page includes, with and without regions.
        String inner = extract.render("{velocityV2}inner{velocityV2}", null, null, context);
        restore.render(velocity14(inner), null, null, context);
        extract.render("plain", null, null, context);
        restore.render("plain", null, null, context);

        assertEquals("outer|inner", velocity14(outer + "|" + inner));
        restore.render("outer|inner", null, null, context);
        assertEquals("null", velocity14(outer));
    }

    @Test
    void regionsGetXWikiVariablesOfVelocity14() {
        // XWikiVelocityRenderer.prepareContext does not load here without jsoup, so the Velocity v1.4 context exists before.
        VelocityContext velocity14Context = new VelocityContext();
        velocity14Context.put("request", "the request");
        velocity14Context.put("xwiki", "the xwiki");
        velocity14Context.put("v14only", "hidden");
        context.put("vcontext", velocity14Context);
        String extracted = extract.render("{velocityV2}$request|$xwiki|$!v14only{velocityV2}", null, null, context);
        assertEquals("the request|the xwiki|", velocity14(extracted));
    }

    @Test
    void scriptErrorRendersMessage() {
        String extracted = extract.render("{velocityV2}#if({velocityV2}", null, null, context);
        assertTrue(velocity14(extracted).startsWith("<div class=\"polarion-errormessage\">"));
    }

    @Test
    void convertMethodsKeepContent() {
        assertEquals("all", extract.convertSingleLine("m", "p", "all", null, context));
        assertEquals("all", extract.convertMultiLine("m", "p", "d", "all", null, context));
        assertEquals("all", restore.convertSingleLine("m", "p", "all", null, context));
        assertEquals("all", restore.convertMultiLine("m", "p", "d", "all", null, context));
        assertDoesNotThrow(() -> {
            extract.flushCache();
            restore.flushCache();
        });
    }

    @Test
    void regionsGetCurrentTransaction() {
        ReadOnlyTransaction transaction = mock(ReadOnlyTransaction.class);
        when(transaction.toString()).thenReturn("the transaction");
        try (MockedStatic<TransactionalExecutorImpl> executor = mockStatic(TransactionalExecutorImpl.class)) {
            executor.when(TransactionalExecutorImpl::currentTransaction).thenReturn(transaction);
            String extracted = extract.render("{velocityV2}$transaction{velocityV2}", null, null, context);
            assertEquals("the transaction", velocity14(extracted));
        }
    }

    @Test
    void unreadableVelocity14ContextGivesNoXWikiObjects() {
        context.put("vcontext", new Object());
        String extracted = extract.render("{velocityV2}[$!request]{velocityV2}", null, null, context);
        assertEquals("[]", velocity14(extracted));
    }

    @Test
    void regionsSeePageParametersOfVelocity14() {
        PageParameters pageParameters = spy(new PageParameters());
        doAnswer(invocation -> pageParameters.put("color", "red")).when(pageParameters).processParameter("{parameter:color|value=red}", null);
        VelocityContext velocity14Context = new VelocityContext();
        velocity14Context.put("pageParameters", pageParameters);
        context.put("vcontext", velocity14Context);

        String extracted = extract.render("{parameter:color|value=red}{velocityV2}$pageParameters.keySet()-$pageParameters.color{velocityV2}", null, null, context);
        assertEquals("{parameter:color|value=red}[color]-red", velocity14(extracted));
    }

    @Test
    void eachParameterMacroIsProcessed() {
        PageParameters pageParameters = mock(PageParameters.class);
        doThrow(new IllegalStateException("broken")).when(pageParameters).processParameter("{parameter}", "elibrary");
        Map<String, Object> variables = new HashMap<>(Map.of("pageParameters", pageParameters));

        Velocity2WikiPageExtractRenderer.processPageParameters("{parameter} {parameter:a|value=1}\n{parameter:b|type=string|value=x}", "elibrary", variables);
        verify(pageParameters).processParameter("{parameter}", "elibrary");
        verify(pageParameters).processParameter("{parameter:a|value=1}", "elibrary");
        verify(pageParameters).processParameter("{parameter:b|type=string|value=x}", "elibrary");

        verifyNoMoreInteractions(pageParameters);
        assertDoesNotThrow(() -> Velocity2WikiPageExtractRenderer.processPageParameters("{parameter:c|value=1}", "elibrary", Map.of("pageParameters", "not parameters")));
    }

    @Test
    void regionsRenderWithOldWikiBuilderTarget() {
        HtmlBuilderTarget target = mock(HtmlBuilderTarget.class);
        Object probe = new Object() {
            @Override
            public String toString() {
                return String.valueOf(RendererBase.getTarget() == target);
            }
        };
        when(wikiService.getWikiRenderingContextMap()).thenReturn(Map.of("probe", probe));
        UiContext uiContext = mock(UiContext.class);
        @SuppressWarnings("unchecked")
        HtmlBuilderTargetSelector<HtmlFragmentBuilder> selector = mock(HtmlBuilderTargetSelector.class);
        HtmlFragmentBuilder builder = mock(HtmlFragmentBuilder.class);
        when(uiContext.createHtmlFragmentBuilderFor()).thenReturn(selector);
        when(selector.oldWiki()).thenReturn(builder);
        when(builder.target()).thenReturn(target);
        try (MockedStatic<ServerUiContext> serverUiContext = mockStatic(ServerUiContext.class)) {
            serverUiContext.when(ServerUiContext::getInstance).thenReturn(uiContext);
            String extracted = extract.render("{velocityV2}$probe{velocityV2}", null, null, context);
            assertEquals("true", velocity14(extracted));
        }
        assertNull(RendererBase.getTarget());
    }

    @Test
    void regionsRenderWithoutBuilderTarget() {
        try (MockedStatic<ServerUiContext> serverUiContext = mockStatic(ServerUiContext.class)) {
            serverUiContext.when(ServerUiContext::getInstance).thenThrow(new IllegalStateException("no UI context"));
            String extracted = extract.render("{velocityV2}x{velocityV2}", null, null, context);
            assertEquals("x", velocity14(extracted));
        }
    }

    @Test
    void innerSourceGivesWayToOuterSource() {
        String result = Velocity2WikiOutputs.withSource((token, api) -> "outer", () -> {
            String inner = Velocity2WikiOutputs.withSource((token, api) -> "inner", () -> new Velocity2WikiOutputs().get("t"));
            return inner + "/" + new Velocity2WikiOutputs().get("t");
        });
        assertEquals("inner/outer", result);
    }
}
