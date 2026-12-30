package de.samply.project;

import de.samply.db.model.Project;
import de.samply.db.model.ProjectBridgehead;
import de.samply.document.DocumentService;
import de.samply.document.DocumentServiceException;
import de.samply.document.DocumentType;
import de.samply.project.state.LocalApprovalState;
import de.samply.user.roles.OrganisationRoleToProjectRoleMapper;
import de.samply.user.roles.ProjectRole;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Optional;

/** The decision of a site in its local approval, with its document (approval or rejection letter). */
@Service
public class LocalApprovalService {

    private final DocumentService documentService;
    private final ProjectBridgeheadService projectBridgeheadService;
    private final OrganisationRoleToProjectRoleMapper organisationRoleToProjectRoleMapper;

    public LocalApprovalService(DocumentService documentService,
                                ProjectBridgeheadService projectBridgeheadService,
                                OrganisationRoleToProjectRoleMapper organisationRoleToProjectRoleMapper) {
        this.documentService = documentService;
        this.projectBridgeheadService = projectBridgeheadService;
        this.organisationRoleToProjectRoleMapper = organisationRoleToProjectRoleMapper;
    }

    /** The applicant needs the document as proof; the site's bridgehead admin and the project manager admin do not. */
    public boolean isDocumentMissing(Project project, ProjectBridgehead bridgehead, MultipartFile document) {
        return isEmpty(document) && organisationRoleToProjectRoleMapper.map(project)
                .filter(roles -> roles.containsRole(ProjectRole.PROJECT_MANAGER_ADMIN)
                        || roles.containsRole(ProjectRole.BRIDGEHEAD_ADMIN, Optional.of(bridgehead.getBridgehead())))
                .isEmpty();
    }

    public void decide(Project project, ProjectBridgehead bridgehead, LocalApprovalState state, MultipartFile document,
                       String label) throws DocumentServiceException, ProjectBridgeheadServiceException {
        if (!isEmpty(document)) {
            documentService.uploadDocument(project, Optional.of(bridgehead), document, DocumentType.LOCAL_APPROVAL,
                    Optional.ofNullable(label));
        }
        projectBridgeheadService.changeLocalApprovalState(project, bridgehead, state);
    }

    private boolean isEmpty(MultipartFile document) {
        return document == null || document.isEmpty();
    }

}
