package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.polarion.alm.server.ServerUiContext;
import com.polarion.alm.shared.api.model.internal.RendererBase;
import com.polarion.alm.shared.api.utils.html.HtmlBuilderTarget;
import com.polarion.alm.ui.server.wiki.PageParameters;
import com.polarion.alm.wiki.IWikiService;
import com.polarion.core.util.logging.Logger;
import com.polarion.platform.core.PlatformContext;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.doc.XWikiDocument;
import com.xpn.xwiki.render.XWikiRenderer;
import com.xpn.xwiki.render.XWikiVirtualMacro;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The first renderer of Classic Wiki Pages. It renders the {@code {velocityV2}} regions with Velocity 2
 * and replaces each region with a {@link Velocity2WikiOutputs} reference, so Velocity v1.4 gets the output as a value.
 * {@link Velocity2WikiPageRestoreRenderer} removes the outputs from the thread right after Velocity v1.4.
 */
public class Velocity2WikiPageExtractRenderer implements XWikiRenderer {

    /**
     * The key of the token-to-HTML map in the {@link XWikiContext} of the request.
     * Included pages render with the same context, so the map collects the outputs of all of them.
     */
    static final String OUTPUTS_KEY = "ch.sbb.polarion.extension.api_extender.velocity2.outputs";
    /**
     * The key of the number of renderings in the {@link XWikiContext} which wait for their restore rendering.
     * A page which Velocity v1.4 includes renders inside the Velocity v1.4 rendering of the outer page,
     * so the restore rendering of the inner page must leave the outputs for the outer page.
     */
    static final String DEPTH_KEY = "ch.sbb.polarion.extension.api_extender.velocity2.depth";
    static final String VARIABLE_PAGE = "page";
    static final String VARIABLE_DOC = "doc";
    static final String VARIABLE_PAGE_PARAMETERS = "pageParameters";
    // The pattern of XWikiVelocityRenderer.render.
    static final Pattern PARAMETER_MACRO = Pattern.compile("\\{parameter\\}|\\{parameter:[^\\}]*\\}", Pattern.DOTALL);

    @Override
    public String render(String content, XWikiDocument contentdoc, XWikiDocument contextdoc, XWikiContext context) {
        // Every rendering counts, also one without regions, so each restore rendering matches its own extract rendering.
        context.put(DEPTH_KEY, depth(context) + 1);
        if (content == null || !Velocity2WikiBlocks.containsMarker(content)) {
            return content;
        }
        Velocity2WikiBlocks blocks = Velocity2WikiBlocks.extract(content);
        Map<String, Object> variables = createVariables(contextdoc, context);
        processPageParameters(blocks.getSource(), contextdoc != null ? contextdoc.getProject() : null, variables);
        List<String> htmls = withOldWikiTarget(() -> Velocity2WikiScripts.render(blocks.getScripts(), variables, createLogTag(contentdoc),
                Velocity2WikiPageScripts.of(context)));

        Map<String, String> outputs = outputs(context);
        String source = blocks.getSource();
        for (int i = 0; i < htmls.size(); i++) {
            String token = blocks.getTokens().get(i);
            outputs.put(token, htmls.get(i));
            source = source.replace(token, Velocity2WikiOutputs.reference(token));
        }
        Velocity2WikiOutputs.setOutputs(outputs);
        return source;
    }

    static int depth(@NotNull XWikiContext context) {
        return context.get(DEPTH_KEY) instanceof Integer depth ? depth : 0;
    }

    @SuppressWarnings("unchecked")
    static @NotNull Map<String, String> outputs(@NotNull XWikiContext context) {
        Object outputs = context.get(OUTPUTS_KEY);
        if (outputs instanceof Map<?, ?> map) {
            return (Map<String, String>) map;
        }
        Map<String, String> created = new HashMap<>();
        context.put(OUTPUTS_KEY, created);
        return created;
    }

    // The same page objects as Velocity v1.4 gets in XWikiVelocityRenderer.
    private static @NotNull Map<String, Object> createVariables(@Nullable XWikiDocument contextdoc, @NotNull XWikiContext context) {
        Map<String, Object> variables = Velocity2WikiScripts.createVariables();
        Velocity2WikiScripts.putXWikiVariables(variables, context);
        if (contextdoc != null) {
            try {
                IWikiService wikiService = PlatformContext.getPlatform().lookupService(IWikiService.class);
                variables.put(VARIABLE_PAGE, wikiService.getPage(contextdoc.getName(), contextdoc.getSpace(), contextdoc.getProject(), contextdoc.getRevision()));
                variables.put(VARIABLE_DOC, contextdoc.newDocument(context));
            } catch (RuntimeException e) {
                Logger.getLogger(Velocity2WikiPageExtractRenderer.class).warn("Cannot give $page and $doc to Velocity 2 regions of " + contextdoc.getFullName(), e);
            }
        }
        return variables;
    }

    /**
     * Velocity v1.4 fills {@code $pageParameters} only while it runs: XWikiVelocityRenderer replaces each parameter macro
     * with a call of {@link PageParameters#processParameter(String, String)}. The regions render before Velocity v1.4,
     * so the macros which Velocity v1.4 will get are processed here first. Velocity v1.4 processes them again with the same values.
     */
    static void processPageParameters(@NotNull String source, @Nullable String projectId, @NotNull Map<String, Object> variables) {
        if (!(variables.get(VARIABLE_PAGE_PARAMETERS) instanceof PageParameters pageParameters)) {
            return;
        }
        Matcher matcher = PARAMETER_MACRO.matcher(source);
        while (matcher.find()) {
            try {
                pageParameters.processParameter(matcher.group(), projectId);
            } catch (RuntimeException e) {
                Logger.getLogger(Velocity2WikiPageExtractRenderer.class).warn("Cannot give the page parameter " + matcher.group() + " to Velocity 2 regions", e);
            }
        }
    }

    /**
     * Velocity v1.4 runs with the implicit builder target of the old wiki, so a Polarion renderer, for example {@code $workItem.render()}, prints its HTML.
     */
    static <T> T withOldWikiTarget(@NotNull Supplier<T> rendering) {
        HtmlBuilderTarget target;
        try {
            target = ServerUiContext.getInstance().createHtmlFragmentBuilderFor().oldWiki().target();
        } catch (RuntimeException | LinkageError e) {
            Logger.getLogger(Velocity2WikiPageExtractRenderer.class).warn("Cannot give the old wiki builder target to Velocity 2 regions", e);
            return rendering.get();
        }
        return RendererBase.executeWithImplicitBuilderTarget(target, rendering::get);
    }

    private static @NotNull String createLogTag(@Nullable XWikiDocument contentdoc) {
        return contentdoc != null ? "Velocity 2 wiki page: " + contentdoc.getFullName() : "Velocity 2 wiki page";
    }

    @Override
    public void flushCache() {
        // Nothing is cached.
    }

    @Override
    public String convertMultiLine(String macroname, String params, String data, String allcontent, XWikiVirtualMacro macro, XWikiContext context) {
        return allcontent;
    }

    @Override
    public String convertSingleLine(String macroname, String params, String allcontent, XWikiVirtualMacro macro, XWikiContext context) {
        return allcontent;
    }
}
