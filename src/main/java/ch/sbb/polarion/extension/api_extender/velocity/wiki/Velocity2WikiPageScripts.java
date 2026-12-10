package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.XWikiException;
import com.xpn.xwiki.doc.XWikiDocument;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The files of {@code #parse} and {@code #include} in LiveDocs and Classic Wiki Pages.
 * <p>
 * A name which starts with {@code wiki:} reads a Classic Wiki Page. Other names read the files of the wiki web application.
 * If the page has {@code {velocityV2}} regions, only their code is used, so the page gives the same Velocity 2 code as when it is opened.
 */
public final class Velocity2WikiPageScripts implements UnaryOperator<String> {

    static final String PREFIX = "wiki:";
    static final String VIEW_RIGHT = "view";
    // Regions are joined with a line break, so the end of one region cannot join the start of the next one.
    private static final String REGION_SEPARATOR = "\n";

    private final @Nullable UnaryOperator<String> files;
    private final @NotNull UnaryOperator<String> pages;

    Velocity2WikiPageScripts(@Nullable UnaryOperator<String> files, @NotNull UnaryOperator<String> pages) {
        this.files = files;
        this.pages = pages;
    }

    /**
     * @return {@code null} if there is no wiki rendering
     */
    public static @Nullable Velocity2WikiPageScripts of(@Nullable XWikiContext context) {
        if (context == null) {
            return null;
        }
        return new Velocity2WikiPageScripts(Velocity2WebappScripts.of(context), name -> readPage(context, name));
    }

    /**
     * @return the file content, or {@code null} if the file does not exist
     */
    @Override
    public @Nullable String apply(@Nullable String name) {
        if (name == null || !name.startsWith(PREFIX)) {
            return files != null ? files.apply(name) : null;
        }
        String pageName = name.substring(PREFIX.length());
        if (pageName.isBlank()) {
            return null;
        }
        String content = pages.apply(pageName);
        return content != null ? velocityCode(content) : null;
    }

    static @NotNull String velocityCode(@NotNull String content) {
        if (!Velocity2WikiBlocks.containsMarker(content)) {
            return content;
        }
        return String.join(REGION_SEPARATOR, Velocity2WikiBlocks.extract(content).getScripts());
    }

    /**
     * Finds the page the same way as {@code $xwiki.getDocument(name)}.
     *
     * @return {@code null} if the page does not exist or the current user may not view it
     */
    static @Nullable String readPage(@NotNull XWikiContext context, @NotNull String name) {
        XWiki xwiki = context.getWiki();
        if (xwiki == null) {
            return null;
        }
        XWikiDocument currentPage = context.getDoc();
        String fullName = fullName(name, currentPage != null ? currentPage.getSpace() : null);
        return readPage(new Wiki() {
            @Override
            public @Nullable Page find(@NotNull String pageName) throws XWikiException {
                XWikiDocument document = xwiki.getDocument(pageName, context);
                return document != null && !document.isNew() ? new Page(document.getFullName(), document::getContent) : null;
            }

            @Override
            public boolean mayView(@NotNull String fullName) throws XWikiException {
                return xwiki.getRightService().hasAccessLevel(VIEW_RIGHT, context.getUser(), fullName, context);
            }
        }, fullName);
    }

    /**
     * {@code $xwiki.getDocument(name)} gives the home page of the current space for a page name alone,
     * so a page name alone gets the space of the opened page, the same as in {@code #includeMacros} of Velocity v1.4.
     */
    static @NotNull String fullName(@NotNull String name, @Nullable String currentSpace) {
        if (currentSpace == null || currentSpace.isBlank() || name.contains(".") || name.contains("/")) {
            return name;
        }
        return currentSpace + "/" + name;
    }

    static @Nullable String readPage(@NotNull Wiki wiki, @NotNull String name) {
        try {
            Page page = wiki.find(name);
            if (page == null || !wiki.mayView(page.fullName())) {
                return null;
            }
            return page.content().get();
        } catch (XWikiException e) {
            throw new IllegalStateException("Cannot read the wiki page '" + name + "'", e);
        }
    }

    // XWiki itself needs classes which unit tests do not have, so the tests give this instead.
    interface Wiki {
        /**
         * @return {@code null} if the page does not exist
         */
        @Nullable Page find(@NotNull String name) throws XWikiException;

        boolean mayView(@NotNull String fullName) throws XWikiException;
    }

    record Page(@NotNull String fullName, @NotNull Supplier<String> content) {
    }
}
