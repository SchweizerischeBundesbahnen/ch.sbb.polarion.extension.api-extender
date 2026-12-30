package ch.sbb.polarion.extension.api_extender;

import ch.sbb.polarion.extension.api_extender.pagebreak.PageBreakWeavingHook;
import ch.sbb.polarion.extension.api_extender.velocity.livereport.Velocity2QueryHook;
import ch.sbb.polarion.extension.api_extender.velocity.livereport.Velocity2ScriptHook;
import ch.sbb.polarion.extension.api_extender.velocity.livereport.Velocity2WeavingHook;
import ch.sbb.polarion.extension.api_extender.velocity.wiki.Velocity2WikiRenderingInstaller;
import ch.sbb.polarion.extension.generic.GenericBundleActivator;
import com.polarion.alm.ui.server.forms.extensions.IFormExtension;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.weaving.WeavingHook;

import java.util.List;
import java.util.Map;

public class ExtensionBundleActivator extends GenericBundleActivator {

    private List<ServiceRegistration<WeavingHook>> weavingHooks = List.of();

    @Override
    protected Map<String, IFormExtension> getExtensions() {
        return Map.of();
    }

    /**
     * The weaving hooks must exist before Polarion loads the LiveReport script and widget query renderers, and the page break of LiveDocs.
     * {@link #onStart(BundleContext)} runs later, after the Guice platform is ready.
     */
    @Override
    public void start(BundleContext context) {
        Velocity2ScriptHook.install();
        Velocity2QueryHook.install();
        weavingHooks = List.of(Velocity2WeavingHook.register(context), PageBreakWeavingHook.register(context));
        super.start(context);
    }

    @Override
    protected void onStart(BundleContext context) {
        Velocity2WikiRenderingInstaller.installWhenReady();
    }

    @Override
    public void stop(BundleContext context) {
        super.stop(context);
        weavingHooks.forEach(ServiceRegistration::unregister);
        weavingHooks = List.of();
        Velocity2ScriptHook.uninstall();
        Velocity2QueryHook.uninstall();
        Velocity2WikiRenderingInstaller.uninstall();
    }
}
