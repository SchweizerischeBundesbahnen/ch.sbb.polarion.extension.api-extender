package ch.sbb.polarion.extension.api_extender.pagebreak;

import com.polarion.core.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.weaving.WeavingHook;
import org.osgi.framework.hooks.weaving.WovenClass;

/**
 * Weaves Polarion's {@code PageBreakPart} when Equinox loads it, see {@link PageBreakPartWeaver}.
 * <p>
 * Equinox calls a weaving hook only for a class it has not loaded yet. After a hot redeploy onto a Polarion which already loaded the class
 * without the hook, the weave applies after a restart.
 */
public final class PageBreakWeavingHook implements WeavingHook {

    private static final Logger logger = Logger.getLogger(PageBreakWeavingHook.class);

    public static @NotNull ServiceRegistration<WeavingHook> register(@NotNull BundleContext context) {
        return context.registerService(WeavingHook.class, new PageBreakWeavingHook(), null);
    }

    @Override
    public void weave(WovenClass wovenClass) {
        if (PageBreakPartWeaver.TARGET_CLASS.equals(wovenClass.getClassName())) {
            byte[] woven = weave(wovenClass.getBytes());
            if (woven != null) {
                wovenClass.setBytes(woven);
            }
        }
    }

    /**
     * @return the woven class, or {@code null} if the class stays unchanged
     */
    @VisibleForTesting
    byte @Nullable [] weave(byte @NotNull [] classBytes) {
        try {
            byte[] woven = new PageBreakPartWeaver().weave(classBytes);
            if (woven == null) {
                logger.error(PageBreakPartWeaver.TARGET_CLASS + " does not have the expected code, so Polarion drops the paper size of page breaks when it saves a LiveDoc");
            } else {
                logger.info("Polarion keeps the paper size of page breaks: " + PageBreakPartWeaver.TARGET_CLASS + " is woven");
            }
            return woven;
        } catch (RuntimeException e) { // Equinox drops a hook which throws, and fails to load the class
            logger.error("Cannot weave " + PageBreakPartWeaver.TARGET_CLASS + ", so Polarion drops the paper size of page breaks when it saves a LiveDoc", e);
            return null;
        }
    }
}
