package ch.sbb.polarion.extension.api_extender.velocity.livereport;

import com.polarion.alm.projects.IProjectService;
import com.polarion.alm.projects.model.IProject;
import com.polarion.alm.shared.api.Scope;
import com.polarion.alm.shared.api.SharedContext;
import com.polarion.alm.shared.api.model.ModelObject;
import com.polarion.alm.shared.api.model.ModelObjectReference;
import com.polarion.alm.shared.api.model.tr.TestRun;
import com.polarion.alm.shared.api.model.tr.TestRunReference;
import com.polarion.alm.shared.api.model.tr.record.TestRecord;
import com.polarion.platform.core.IPlatform;
import com.polarion.platform.security.ISecurityService;
import com.polarion.platform.service.repository.IRepositoryReadOnlyConnection;
import com.polarion.platform.service.repository.IRepositoryService;
import com.polarion.subterra.base.location.ILocation;
import com.polarion.subterra.base.location.Location;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.PrivilegedActionException;
import java.security.PrivilegedExceptionAction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class Velocity2SvnScriptsTest {

    private static final String FAILING_CONTENT = "<fails>";
    private static final String GLOBAL_LIB = "/.polarion/pages/scripts/velocity/lib.vm";

    private final Map<String, String> files = new HashMap<>();
    private final List<String> readLocations = new ArrayList<>();
    private IPlatform platform;
    private ISecurityService securityService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        IRepositoryReadOnlyConnection connection = mock(IRepositoryReadOnlyConnection.class);
        when(connection.isFile(any())).thenAnswer(invocation -> {
            ILocation location = invocation.getArgument(0);
            readLocations.add(location.getLocationPath() + "@" + location.getRevision());
            return files.containsKey(location.getLocationPath());
        });
        when(connection.getContent(any())).thenAnswer(invocation -> {
            ILocation location = invocation.getArgument(0);
            String content = files.get(location.getLocationPath());
            if (FAILING_CONTENT.equals(content)) {
                throw new IOException("broken file");
            }
            return content != null ? new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)) : null;
        });
        IRepositoryService repositoryService = mock(IRepositoryService.class);
        when(repositoryService.getReadOnlyConnection(anyString())).thenReturn(connection);

        IProject project = mock(IProject.class);
        when(project.getLocation()).thenReturn(Location.getLocation("/elibrary/"));
        IProjectService projectService = mock(IProjectService.class);
        when(projectService.getProject("elibrary")).thenReturn(project);

        securityService = mock(ISecurityService.class);
        when(securityService.doAsSystemUser(any(PrivilegedExceptionAction.class)))
                .thenAnswer(invocation -> ((PrivilegedExceptionAction<Object>) invocation.getArgument(0)).run());

        platform = mock(IPlatform.class);
        when(platform.lookupService(IRepositoryService.class)).thenReturn(repositoryService);
        when(platform.lookupService(IProjectService.class)).thenReturn(projectService);
        when(platform.lookupService(ISecurityService.class)).thenReturn(securityService);
    }

    private Velocity2SvnScripts scripts(String projectId, String revision) {
        return new Velocity2SvnScripts(projectId, revision, () -> platform);
    }

    @Test
    void projectFileComesBeforeGlobalFile() {
        files.put("/elibrary/.polarion/pages/scripts/velocity/lib.vm", "project");
        files.put("/.polarion/pages/scripts/velocity/lib.vm", "global");
        files.put("/.polarion/pages/scripts/velocity/other.vm", "global other");

        Velocity2SvnScripts scripts = scripts("elibrary", null);
        assertEquals("project", scripts.apply("lib.vm"));
        assertEquals("global other", scripts.apply("other.vm"));
        assertNull(scripts.apply("missing.vm"));
    }

    @Test
    void withoutProjectReadsOnlyGlobalFiles() {
        files.put("/elibrary/.polarion/pages/scripts/velocity/lib.vm", "project");
        assertNull(scripts(null, null).apply("lib.vm"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void readsAtRevisionAsSystemUser() throws Exception {
        files.put("/.polarion/pages/scripts/velocity/lib.vm", "global");
        assertEquals("global", scripts("elibrary", "123").apply("lib.vm"));
        assertTrue(readLocations.stream().allMatch(location -> location.endsWith("@123")), String.valueOf(readLocations));
        verify(securityService).doAsSystemUser(any(PrivilegedExceptionAction.class));
    }

    @Test
    void rejectsSubFoldersAndEmptyNames() {
        files.put("/.polarion/pages/scripts/velocity/sub/lib.vm", "x");
        Velocity2SvnScripts scripts = scripts("elibrary", null);
        assertNull(scripts.apply("sub/lib.vm"));
        assertNull(scripts.apply("..\\lib.vm"));
        assertNull(scripts.apply(" "));
        assertNull(scripts.apply(null));
        verifyNoInteractions(securityService);
    }

    @Test
    void repositoryErrorFails() {
        when(platform.lookupService(IRepositoryService.class)).thenThrow(new IllegalStateException("no repository"));
        Velocity2SvnScripts scripts = scripts(null, null);
        assertThrows(IllegalStateException.class, () -> scripts.apply("lib.vm"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void readErrorFailsWithItsCause() throws Exception {
        files.put(GLOBAL_LIB, FAILING_CONTENT);
        Velocity2SvnScripts scripts = scripts(null, null);
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> scripts.apply("lib.vm"));
        assertInstanceOf(IOException.class, error.getCause());

        when(securityService.doAsSystemUser(any(PrivilegedExceptionAction.class))).thenThrow(new PrivilegedActionException(new IOException("denied")));
        error = assertThrows(IllegalStateException.class, () -> scripts.apply("lib.vm"));
        assertEquals("denied", error.getCause().getMessage());
    }

    @Test
    void unknownProjectReadsGlobalFiles() {
        files.put(GLOBAL_LIB, "global");
        assertEquals("global", scripts("unknown", null).apply("lib.vm"));
    }

    @Test
    void fileWithoutContentIsNotFound() {
        files.put(GLOBAL_LIB, null);
        assertNull(scripts(null, null).apply("lib.vm"));
    }

    @Test
    void takesProjectAndRevisionOfPage() {
        SharedContext context = mock(SharedContext.class);
        when(context.baselineRevision()).thenReturn("50");

        Velocity2SvnScripts ofPage = Velocity2SvnScripts.of(page("elibrary", null), context);
        assertEquals("elibrary", ofPage.getProjectId());
        assertEquals("50", ofPage.getRevision());

        Velocity2SvnScripts ofRevision = Velocity2SvnScripts.of(page("elibrary", "7"), context);
        assertEquals("7", ofRevision.getRevision());

        Velocity2SvnScripts global = Velocity2SvnScripts.of(null, null);
        assertNull(global.getProjectId());
        assertNull(global.getRevision());
    }

    @Test
    void takesPageOfRenderingContext() {
        Velocity2SvnScripts scripts = Velocity2SvnScripts.ofRenderingContext(new FakeRenderingContext(page("elibrary", null), mock(SharedContext.class)));
        assertEquals("elibrary", scripts.getProjectId());

        assertNull(Velocity2SvnScripts.ofRenderingContext(new FakeRenderingContext(null, mock(SharedContext.class))).getProjectId());
        assertNull(Velocity2SvnScripts.ofRenderingContext(new FakeRenderingContext(page("elibrary", null), null)).getProjectId());
        assertNull(Velocity2SvnScripts.ofRenderingContext(new Object()).getProjectId());
        assertNull(Velocity2SvnScripts.ofRenderingContext(null).getProjectId());
    }

    @Test
    void scriptHookTakesPageOfRichPageRenderer() {
        FakeRenderingContext renderingContext = new FakeRenderingContext(page("elibrary", "9"), mock(SharedContext.class));
        UnaryOperator<String> resources = Velocity2ScriptHook.resourcesOf(new FakeRichPageScriptRenderer(renderingContext), new FakeVelocityContext());
        Velocity2SvnScripts scripts = assertInstanceOf(Velocity2SvnScripts.class, resources);
        assertEquals("elibrary", scripts.getProjectId());
        assertEquals("9", scripts.getRevision());
    }

    @Test
    void scriptHookTakesProjectOfTestRecord() {
        Scope scope = mock(Scope.class);
        when(scope.projectId()).thenReturn("elibrary");
        TestRunReference reference = mock(TestRunReference.class);
        when(reference.scope()).thenReturn(scope);
        TestRun testRun = mock(TestRun.class);
        when(testRun.getReference()).thenReturn(reference);
        TestRecord testRecord = mock(TestRecord.class);
        when(testRecord.testRun()).thenReturn(testRun);
        FakeVelocityContext velocityContext = new FakeVelocityContext();
        velocityContext.put(Velocity2ScriptHook.TEST_RECORD_VARIABLE, testRecord);

        Velocity2SvnScripts scripts = (Velocity2SvnScripts) Velocity2ScriptHook.resourcesOf(new Object(), velocityContext);
        assertEquals("elibrary", scripts.getProjectId());

        assertNull(((Velocity2SvnScripts) Velocity2ScriptHook.resourcesOf(new Object(), new FakeVelocityContext())).getProjectId());
    }

    private static ModelObject page(String projectId, String revision) {
        ModelObject object = mock(ModelObject.class);
        ModelObjectReference reference = reference(projectId, revision);
        when(object.getReference()).thenReturn(reference);
        return object;
    }

    private static ModelObjectReference reference(String projectId, String revision) {
        Scope scope = mock(Scope.class);
        when(scope.projectId()).thenReturn(projectId);
        ModelObjectReference reference = mock(ModelObjectReference.class);
        when(reference.scope()).thenReturn(scope);
        when(reference.requestedRevision()).thenReturn(revision);
        return reference;
    }

    public static class FakeRenderingContext {
        private final ModelObject object;
        private final SharedContext sharedContext;

        FakeRenderingContext(ModelObject object, SharedContext sharedContext) {
            this.object = object;
            this.sharedContext = sharedContext;
        }

        public ModelObject object() {
            return object;
        }

        public SharedContext sharedContext() {
            return sharedContext;
        }
    }

    static class FakeRichPageScriptRenderer {
        @SuppressWarnings({"unused", "FieldCanBeLocal"})
        private final Object richPageContext;

        FakeRichPageScriptRenderer(Object richPageContext) {
            this.richPageContext = richPageContext;
        }
    }
}
