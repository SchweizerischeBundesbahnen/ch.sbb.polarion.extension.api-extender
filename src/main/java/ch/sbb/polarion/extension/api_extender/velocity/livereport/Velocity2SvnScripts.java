package ch.sbb.polarion.extension.api_extender.velocity.livereport;

import com.polarion.alm.projects.IProjectService;
import com.polarion.alm.shared.api.SharedContext;
import com.polarion.alm.shared.api.model.ModelObject;
import com.polarion.alm.shared.api.model.ModelObjectReference;
import com.polarion.core.util.logging.Logger;
import com.polarion.platform.core.IPlatform;
import com.polarion.platform.core.PlatformContext;
import com.polarion.platform.security.ISecurityService;
import com.polarion.platform.service.repository.IRepositoryReadOnlyConnection;
import com.polarion.platform.service.repository.IRepositoryService;
import com.polarion.subterra.base.location.ILocation;
import com.polarion.subterra.base.location.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.PrivilegedActionException;
import java.security.PrivilegedExceptionAction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The files of {@code #parse} and {@code #include} in LiveReport scripts, found the same way as Polarion's
 * {@code VelocitySvnResourceLoader} finds them for Velocity v1.4:
 * first in {@code .polarion/pages/scripts/velocity} of the project, then in the same folder of the repository root.
 */
public final class Velocity2SvnScripts implements Function<String, String> {

    static final String SCRIPTS_FOLDER = ".polarion/pages/scripts/velocity/";
    static final String OBJECT_METHOD = "object";
    static final String SHARED_CONTEXT_METHOD = "sharedContext";
    private static final String REPOSITORY = "default";
    private static final Logger logger = Logger.getLogger(Velocity2SvnScripts.class);

    private final @Nullable String projectId;
    private final @Nullable String revision;
    // Looked up on the first file only, most scripts have no #parse or #include.
    private final @NotNull Supplier<IPlatform> platform;

    public Velocity2SvnScripts(@Nullable String projectId, @Nullable String revision) {
        this(projectId, revision, PlatformContext::getPlatform);
    }

    /**
     * Takes the project and the revision of the page, the same as {@code RichPageRenderingContextImpl.createVelocityEngine} does for Velocity v1.4.
     *
     * @param object  the page, {@code null} gives only the files of the repository root
     * @param context gives the baseline revision, {@code null} reads the files at HEAD if the object has no revision
     */
    public static @NotNull Velocity2SvnScripts of(@Nullable ModelObject object, @Nullable SharedContext context) {
        String projectId = null;
        String revision = null;
        if (object != null) {
            ModelObjectReference reference = object.getReference();
            projectId = reference.scope().projectId();
            revision = reference.requestedRevision();
        }
        if (revision == null && context != null) {
            revision = context.baselineRevision();
        }
        return new Velocity2SvnScripts(projectId, revision);
    }

    /**
     * @param renderingContext a {@code RichPageRenderingContextImpl}. It references Velocity v1.4 types, so it is called by reflection.
     * @return the files of the page, or only the files of the repository root if the context gives no page
     */
    public static @NotNull Velocity2SvnScripts ofRenderingContext(@Nullable Object renderingContext) {
        if (renderingContext != null) {
            try {
                Object object = renderingContext.getClass().getMethod(OBJECT_METHOD).invoke(renderingContext);
                Object context = renderingContext.getClass().getMethod(SHARED_CONTEXT_METHOD).invoke(renderingContext);
                if (context instanceof SharedContext sharedContext) {
                    return of(object instanceof ModelObject modelObject ? modelObject : null, sharedContext);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                logger.warn("Cannot find the project of the page, #parse and #include read only the scripts of the repository root", e);
            }
        }
        return new Velocity2SvnScripts(null, null);
    }

    Velocity2SvnScripts(@Nullable String projectId, @Nullable String revision, @NotNull Supplier<IPlatform> platform) {
        this.projectId = projectId;
        this.revision = revision;
        this.platform = platform;
    }

    @Nullable String getProjectId() {
        return projectId;
    }

    @Nullable String getRevision() {
        return revision;
    }

    /**
     * @return the file content, or {@code null} if the file does not exist
     */
    @Override
    public @Nullable String apply(@Nullable String name) {
        // Velocity v1.4 rejects sub folders the same way, so a name cannot leave the scripts folder.
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\")) {
            return null;
        }
        try {
            // The page reader does not need read permission for the scripts folder, the same as in Velocity v1.4.
            return platform.get().lookupService(ISecurityService.class).doAsSystemUser((PrivilegedExceptionAction<String>) () -> read(name));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            Throwable cause = e instanceof PrivilegedActionException privileged ? privileged.getException() : e;
            throw new IllegalStateException("Cannot read the Velocity script '" + name + "'", cause);
        }
    }

    private @Nullable String read(@NotNull String name) throws IOException {
        IRepositoryReadOnlyConnection connection = platform.get().lookupService(IRepositoryService.class).getReadOnlyConnection(REPOSITORY);
        ILocation projectFolder = projectFolder();
        if (projectFolder != null) {
            String content = readFile(connection, withRevision(projectFolder.append(name)));
            if (content != null) {
                return content;
            }
        }
        return readFile(connection, withRevision(Location.getLocation("/" + SCRIPTS_FOLDER).append(name)));
    }

    private @Nullable ILocation projectFolder() {
        if (projectId == null) {
            return null;
        }
        try {
            ILocation location = platform.get().lookupService(IProjectService.class).getProject(projectId).getLocation();
            return location != null ? location.append(SCRIPTS_FOLDER) : null;
        } catch (RuntimeException e) {
            logger.warn("Cannot find the Velocity scripts folder of project " + projectId, e);
            return null;
        }
    }

    private @NotNull ILocation withRevision(@NotNull ILocation location) {
        return revision != null ? location.setRevision(revision) : location;
    }

    private static @Nullable String readFile(@NotNull IRepositoryReadOnlyConnection connection, @NotNull ILocation location) throws IOException {
        if (!connection.isFile(location)) {
            return null;
        }
        try (InputStream stream = connection.getContent(location)) {
            return stream != null ? new String(stream.readAllBytes(), StandardCharsets.UTF_8) : null;
        }
    }
}
