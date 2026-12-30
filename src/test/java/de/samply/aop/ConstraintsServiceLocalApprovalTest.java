package de.samply.aop;

import de.samply.annotations.StateConstraints;
import de.samply.app.ProjectManagerConst;
import de.samply.app.ProjectManagerController;
import de.samply.db.model.Project;
import de.samply.db.model.ProjectBridgehead;
import de.samply.db.model.ProjectBridgeheadExecution;
import de.samply.modules.OptionalModule;
import de.samply.modules.OptionalModules;
import de.samply.project.ProjectBridgeheadUserService;
import de.samply.project.state.LocalApprovalState;
import de.samply.project.state.ProjectState;
import de.samply.query.QueryState;
import de.samply.security.SessionUser;
import de.samply.user.roles.OrganisationRoleToProjectRoleMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The query of a site that rejected in its local approval is neither offered nor accepted, if the module is enabled. */
class ConstraintsServiceLocalApprovalTest {

    private final OptionalModules optionalModules = mock(OptionalModules.class);
    private final ConstraintsService constraintsService = new ConstraintsService(mock(ProjectBridgeheadUserService.class),
            mock(OrganisationRoleToProjectRoleMapper.class), mock(SessionUser.class), optionalModules);

    @ParameterizedTest
    @CsvSource({
            "true, CREATED, true", "true, ACCEPTED, true", "true, REJECTED, false",
            "false, CREATED, true", "false, ACCEPTED, true", "false, REJECTED, true"})
    void sendsTheQueryUnlessTheSiteRejected(boolean moduleEnabled, LocalApprovalState state, boolean allowed) {
        when(optionalModules.isEnabled(OptionalModule.LOCAL_APPROVAL)).thenReturn(moduleEnabled);
        Project project = new Project();
        project.setState(ProjectState.FINAL);
        ProjectBridgeheadExecution execution = new ProjectBridgeheadExecution();
        execution.setQueryState(QueryState.CREATED);
        ProjectBridgehead site = new ProjectBridgehead();
        site.setLocalApprovalState(state);
        site.getExecutions().add(execution);

        List.of(ProjectManagerConst.SAVE_QUERY_IN_BRIDGEHEAD, ProjectManagerConst.SAVE_AND_EXECUTE_QUERY_IN_BRIDGEHEAD)
                .forEach(path -> assertThat(constraintsService.checkStateConstraints(
                        Optional.of(constraintsOf(path)), Optional.of(project), Optional.of(site)).isEmpty())
                        .as(path).isEqualTo(allowed));
    }

    private StateConstraints constraintsOf(String path) {
        return Arrays.stream(ProjectManagerController.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(PostMapping.class))
                .filter(method -> List.of(method.getAnnotation(PostMapping.class).value()).contains(path))
                .findFirst().orElseThrow().getAnnotation(StateConstraints.class);
    }

}
