package de.samply.app;

import de.samply.db.model.Project;
import de.samply.db.model.ProjectBridgehead;
import de.samply.modules.OptionalModules;
import de.samply.project.LocalApprovalService;
import de.samply.project.state.LocalApprovalState;
import de.samply.resolvers.AnnotatedParametersWrapper;
import de.samply.resolvers.RequestBodyCache;
import de.samply.resolvers.RequestVariableAndParameterMethodArgumentResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Constructor;
import java.util.Arrays;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The document is optional: with it the UI sends multipart/form-data, without it JSON. */
class LocalApprovalEndpointsTest {

    private static final MockMultipartFile LETTER =
            new MockMultipartFile(ProjectManagerConst.DOCUMENT, "letter.pdf", null, new byte[]{1});

    private final LocalApprovalService localApprovalService = mock(LocalApprovalService.class);
    private final Project project = new Project();
    private final ProjectBridgehead site = new ProjectBridgehead();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        DefaultFormattingConversionService conversionService = new DefaultFormattingConversionService();
        conversionService.addConverter(String.class, Project.class, _ -> project);
        conversionService.addConverter(String.class, ProjectBridgehead.class, _ -> site);
        Constructor<?> constructor = ProjectManagerController.class.getConstructors()[0];
        Object controller = constructor.newInstance(Arrays.stream(constructor.getParameterTypes())
                .map(type -> type == LocalApprovalService.class ? localApprovalService : mock(type)).toArray());
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new RequestVariableAndParameterMethodArgumentResolver(conversionService,
                        new RequestBodyCache(), mock(AnnotatedParametersWrapper.class), mock(OptionalModules.class)))
                .build();
    }

    @Test
    void acceptsWithDocument() throws Exception {
        mockMvc.perform(multipart(ProjectManagerConst.ACCEPT_LOCAL_APPROVAL).file(LETTER)
                        .param(ProjectManagerConst.PROJECT_CODE, "REQ-1")
                        .param(ProjectManagerConst.BRIDGEHEAD, "site-a")
                        .param(ProjectManagerConst.LABEL, "Letter"))
                .andExpect(status().isOk());

        verify(localApprovalService).decide(project, site, LocalApprovalState.ACCEPTED, LETTER, "Letter");
    }

    @Test
    void rejectsWithoutDocument() throws Exception {
        mockMvc.perform(post(ProjectManagerConst.REJECT_LOCAL_APPROVAL).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"%s\": \"REQ-1\", \"%s\": \"site-a\"}".formatted(ProjectManagerConst.PROJECT_CODE, ProjectManagerConst.BRIDGEHEAD)))
                .andExpect(status().isOk());

        verify(localApprovalService).decide(any(), any(), eq(LocalApprovalState.REJECTED), isNull(), isNull());
    }

    @Test
    void refusesTheDecisionIfTheDocumentIsMissing() throws Exception {
        when(localApprovalService.isDocumentMissing(any(), any(), isNull())).thenReturn(true);

        mockMvc.perform(post(ProjectManagerConst.ACCEPT_LOCAL_APPROVAL)
                        .param(ProjectManagerConst.PROJECT_CODE, "REQ-1")
                        .param(ProjectManagerConst.BRIDGEHEAD, "site-a"))
                .andExpect(status().isBadRequest());

        verify(localApprovalService, never()).decide(any(), any(), any(), any(), any());
    }

}
