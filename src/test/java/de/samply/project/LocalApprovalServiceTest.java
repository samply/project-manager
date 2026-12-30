package de.samply.project;

import de.samply.db.model.Project;
import de.samply.db.model.ProjectBridgehead;
import de.samply.document.DocumentService;
import de.samply.document.DocumentType;
import de.samply.project.state.LocalApprovalState;
import de.samply.user.roles.OrganisationRoleToProjectRoleMapper;
import de.samply.user.roles.ProjectRole;
import de.samply.user.roles.UserProjectRoles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LocalApprovalServiceTest {

    private static final MockMultipartFile LETTER = new MockMultipartFile("document", "letter.pdf", null, new byte[]{1});
    private static final MockMultipartFile EMPTY = new MockMultipartFile("document", new byte[0]);

    private final DocumentService documentService = mock(DocumentService.class);
    private final ProjectBridgeheadService projectBridgeheadService = mock(ProjectBridgeheadService.class);
    private final OrganisationRoleToProjectRoleMapper roleMapper = mock(OrganisationRoleToProjectRoleMapper.class);
    private final LocalApprovalService service = new LocalApprovalService(documentService, projectBridgeheadService, roleMapper);
    private final Project project = new Project();
    private final ProjectBridgehead site = new ProjectBridgehead();
    private final UserProjectRoles roles = new UserProjectRoles();

    @BeforeEach
    void setUp() {
        site.setBridgehead("site-a");
        when(roleMapper.map(project)).thenReturn(Optional.of(roles));
    }

    @Test
    void applicantNeedsTheDocument() {
        roles.addRoleNotDependentOnBridgehead(ProjectRole.CREATOR);
        roles.addBridgeheadRole("site-b", ProjectRole.BRIDGEHEAD_ADMIN); // admin of another site

        assertThat(service.isDocumentMissing(project, site, null)).isTrue();
        assertThat(service.isDocumentMissing(project, site, EMPTY)).isTrue();
        assertThat(service.isDocumentMissing(project, site, LETTER)).isFalse();
    }

    @Test
    void bridgeheadAdminOfTheSiteDoesNotNeedTheDocument() {
        roles.addBridgeheadRole("site-a", ProjectRole.BRIDGEHEAD_ADMIN);

        assertThat(service.isDocumentMissing(project, site, null)).isFalse();
    }

    @Test
    void projectManagerAdminDoesNotNeedTheDocument() {
        roles.addRoleNotDependentOnBridgehead(ProjectRole.PROJECT_MANAGER_ADMIN);

        assertThat(service.isDocumentMissing(project, site, null)).isFalse();
    }

    @Test
    void storesTheDecisionWithItsDocument() throws Exception {
        service.decide(project, site, LocalApprovalState.REJECTED, LETTER, "Letter");

        verify(documentService).uploadDocument(project, Optional.of(site), LETTER, DocumentType.LOCAL_APPROVAL, Optional.of("Letter"));
        verify(projectBridgeheadService).changeLocalApprovalState(project, site, LocalApprovalState.REJECTED);
    }

    @Test
    void storesTheDecisionWithoutDocument() throws Exception {
        service.decide(project, site, LocalApprovalState.ACCEPTED, null, null);

        verifyNoInteractions(documentService);
        verify(projectBridgeheadService).changeLocalApprovalState(project, site, LocalApprovalState.ACCEPTED);
    }

}
