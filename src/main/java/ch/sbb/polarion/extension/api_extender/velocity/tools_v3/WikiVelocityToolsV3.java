package ch.sbb.polarion.extension.api_extender.velocity.tools_v3;

import ch.sbb.polarion.extension.api_extender.velocity.wiki.Velocity2WebappScripts;
import org.jetbrains.annotations.NotNull;

import java.util.function.UnaryOperator;

/**
 * {@link VelocityToolsV3} for LiveDocs and Classic Wiki Pages.
 * Like Velocity v1.4 in the wiki, the {@code render} tool reads the files of the wiki web application.
 */
public class WikiVelocityToolsV3 extends VelocityToolsV3 {

    @Override
    protected @NotNull UnaryOperator<String> renderResources() {
        return Velocity2WebappScripts.ofWikiApplication();
    }
}
