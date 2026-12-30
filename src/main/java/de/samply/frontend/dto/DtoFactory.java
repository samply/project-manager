package de.samply.frontend.dto;

import de.samply.app.ProjectManagerConst;
import de.samply.bridgehead.BridgeheadsConfiguration;
import de.samply.db.model.*;
import de.samply.display.DisplayFormatKey;
import de.samply.form.core.*;
import de.samply.form.core.model.*;
import de.samply.form.template.config.FormTemplateConfig;
import de.samply.form.template.config.FormTemplateMetadata;
import de.samply.modules.OptionalModule;
import de.samply.modules.OptionalModules;
import de.samply.project.ProjectBridgeheadUserService;
import de.samply.project.ProjectType;
import de.samply.project.state.ProjectBridgeheadState;
import de.samply.project.state.ProjectState;
import de.samply.project.state.UserProjectState;
import de.samply.user.UserService;
import de.samply.user.roles.ProjectRole;
import de.samply.utils.LanguageUtils;
import de.samply.utils.UserUtils;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Component
public class DtoFactory {

    private final BridgeheadsConfiguration bridgeheadsConfiguration;
    private final FormConfig formConfig;
    private final FormTemplateConfig formTemplateConfig;
    private final FormValueDisplayService formValueDisplayService;
    private final OptionalModules optionalModules;
    private final String defaultLanguage;

    // Services
    private final FormService formService;
    private final UserService userService;
    private final ProjectBridgeheadUserService projectBridgeheadUserService;


    public DtoFactory(BridgeheadsConfiguration bridgeheadsConfiguration,
                      FormService formService, UserService userService,
                      FormConfig formConfig,
                      FormTemplateConfig formTemplateConfig,
                      @Value(ProjectManagerConst.DEFAULT_LANGUAGE_SV) String defaultLanguage,
                      ProjectBridgeheadUserService projectBridgeheadUserService,
                      FormValueDisplayService formValueDisplayService,
                      OptionalModules optionalModules) {
        this.bridgeheadsConfiguration = bridgeheadsConfiguration;
        this.userService = userService;
        this.projectBridgeheadUserService = projectBridgeheadUserService;
        this.formService = formService;
        this.formConfig = formConfig;
        this.formTemplateConfig = formTemplateConfig;
        this.formValueDisplayService = formValueDisplayService;
        this.optionalModules = optionalModules;
        this.defaultLanguage = LanguageUtils.normalize(defaultLanguage);
    }

    public Project convert(@NotNull de.samply.db.model.Project project) {
        Project result = new Project();
        result.setCode(project.getCode());
        result.setCreatorEmail(project.getCreatorEmail());
        result.setCreatorName(fetchEmailUserName(project.getCreatorEmail()));
        result.setCreatedAt(project.getCreatedAt());
        result.setExpiresAt(project.getExpiresAt());
        result.setArchivedAt(project.getArchivedAt());
        result.setModifiedAt(project.getModifiedAt());
        result.setState(project.getState());
        result.setIsCustomConfigSelected(project.getIsCustomConfigSelected());
        result.setQuery(project.getQuery().getQuery());
        result.setHumanReadable(project.getQuery().getHumanReadable());
        result.setQueryFormat(project.getQuery().getQueryFormat());
        result.setLabel(project.getQuery().getLabel());
        result.setQueryDetails(project.getQuery().getDetails());
        result.setDescription(project.getQuery().getDescription());
        result.setExplorerUrl(project.getQuery().getExplorerUrl());
        result.setQueryContext(project.getQuery().getContext());
        result.setCreatorState(project.getCreatorResultsState());
        result.setResultsUrl(project.getResultsUrl());
        result.setCohortDefinition(project.getQuery().getCohortDefinition());
        result.setOutputs(project.getQuery().getOutputs().stream().map(queryOutput ->
                new ProjectOutput(queryOutput.getProjectType(), queryOutput.getOutputFormat(), queryOutput.getTemplateId())
        ).toArray(ProjectOutput[]::new));
        return result;
    }

    public String fetchEmailUserName(String email) {
        return UserUtils.extractFullName(userService.fetchUser(email));
    }


    public static de.samply.db.model.Project merge(@NotNull Project dtoProject, @NotNull de.samply.db.model.Project dbProject) {
        if (dtoProject.getExpiresAt() != null) {
            dbProject.setExpiresAt(dtoProject.getExpiresAt());
        }
        if (dtoProject.getQuery() != null) {
            dbProject.getQuery().setQuery(dtoProject.getQuery());
        }
        if (dtoProject.getHumanReadable() != null) {
            dbProject.getQuery().setHumanReadable(dtoProject.getHumanReadable());
        }
        if (dtoProject.getQueryFormat() != null) {
            dbProject.getQuery().setQueryFormat(dtoProject.getQueryFormat());
        }
        if (dtoProject.getQueryContext() != null) {
            dbProject.getQuery().setContext(dtoProject.getQueryContext());
        }
        if (dtoProject.getOutputs() != null) {
            merge(dtoProject.getOutputs(), dbProject);
        }
        return dbProject;
    }

    private static void merge(@NotNull ProjectOutput[] dtoOutputs, @NotNull de.samply.db.model.Project project) {
        Map<ProjectType, QueryOutput> outputMap = project.getQuery().getOutputs().stream().collect(Collectors.toMap(QueryOutput::getProjectType, Function.identity()));
        Arrays.stream(dtoOutputs).forEach(dtoOutput ->
                outputMap.compute(dtoOutput.projectType(), (projectType, existingQueryOutput) -> {
                    if (existingQueryOutput == null) {
                        QueryOutput created = new QueryOutput();
                        created.setProjectType(projectType);
                        created.setOutputFormat(dtoOutput.outputFormat());
                        created.setTemplateId(dtoOutput.templateId());
                        project.addOutput(created);
                        return created;
                    }
                    Optional.ofNullable(dtoOutput.outputFormat()).ifPresent(existingQueryOutput::setOutputFormat);
                    Optional.ofNullable(dtoOutput.templateId()).ifPresent(existingQueryOutput::setTemplateId);
                    return existingQueryOutput;
                })
        );

        var dtoTypes = Arrays.stream(dtoOutputs)
                .map(ProjectOutput::projectType)
                .collect(Collectors.toSet());

        project.getQuery().getOutputs()
                .removeIf(o -> !dtoTypes.contains(o.getProjectType()));
    }

    public Notification convert(@NotNull de.samply.db.model.Notification notification, boolean read) {
        return convert(notification, read, this::fetchEmailUserName);
    }

    // userNameResolver: email -> full name; lets a caller converting many notifications look each user up once.
    public Notification convert(@NotNull de.samply.db.model.Notification notification,
                                boolean read,
                                Function<String, String> userNameResolver) {
        return new Notification(
                notification.getId(),
                notification.getEmail(),
                notification.getEmail() != null ? userNameResolver.apply(notification.getEmail()) : null,
                notification.getTimestamp(),
                notification.getProject().getCode(),
                notification.getProject().getQuery() != null ? notification.getProject().getQuery().getLabel() : null,
                notification.getProject().getState(),
                notification.getBridgehead(),
                fetchHumanReadableBridgehead(notification.getBridgehead()),
                notification.getOperationType(),
                notification.getDetails(),
                notification.getError(),
                notification.getHttpStatus(),
                read
        );
    }

    public ProjectDocument convert(@NotNull de.samply.db.model.ProjectDocument projectDocument) {
        return new ProjectDocument(
                projectDocument.getId(),
                projectDocument.getProject().getCode(),
                projectDocument.getOriginalFilename(),
                projectDocument.getUrl(),
                projectDocument.getCreatedAt(),
                projectDocument.getBridgehead(),
                fetchHumanReadableBridgehead(projectDocument.getBridgehead()),
                projectDocument.getCreatorEmail(),
                fetchEmailUserName(projectDocument.getCreatorEmail()),
                projectDocument.getLabel(),
                projectDocument.getDocumentType()
        );
    }

    public ProjectBridgehead convert(@NotNull de.samply.db.model.ProjectBridgehead projectBridgehead) {
        return new ProjectBridgehead(
                projectBridgehead.getProject().getCode(),
                projectBridgehead.getBridgehead(),
                fetchHumanReadableBridgehead(projectBridgehead),
                fetchBridgeheadContacts(projectBridgehead.getBridgehead(), Optional.empty()),
                convert(bridgeheadsConfiguration.getApprovalContacts(projectBridgehead.getBridgehead()), Optional.empty()),
                projectBridgehead.getState(),
                projectBridgehead.getModifiedAt(),
                projectBridgehead.getExecutions().stream()
                        .map(execution -> new ProjectBridgeheadExecution(
                                execution.getQueryOutput().getProjectType(),
                                execution.getQueryState()))
                        .collect(Collectors.toSet()).toArray(ProjectBridgeheadExecution[]::new),
                projectBridgehead.getCreatorResultsState(),
                optionalModules.isEnabled(OptionalModule.LOCAL_APPROVAL) ? projectBridgehead.getLocalApprovalState() : null
        );
    }

    public String fetchHumanReadableBridgehead(@NotNull de.samply.db.model.ProjectBridgehead projectBridgehead) {
        return fetchHumanReadableBridgehead(projectBridgehead.getBridgehead());
    }

    public String fetchHumanReadableBridgehead(@NotNull String bridgehead) {
        Optional<String> humanReadable = bridgeheadsConfiguration.getHumanReadable(bridgehead);
        return humanReadable.orElse(bridgehead);
    }

    public User convert(@NotNull de.samply.db.model.ProjectBridgeheadUser projectBridgeheadUser) {
        Optional<de.samply.db.model.User> user = userService.fetchUser(projectBridgeheadUser.getEmail());
        return new User(
                projectBridgeheadUser.getEmail(),
                user.map(de.samply.db.model.User::getFirstName).orElse(null),
                user.map(de.samply.db.model.User::getLastName).orElse(null),
                projectBridgeheadUser.getProjectBridgehead().getBridgehead(),
                fetchHumanReadableBridgehead(projectBridgeheadUser.getProjectBridgehead()),
                projectBridgeheadUser.getProjectRole(),
                projectBridgeheadUser.getProjectState(),
                null
        );
    }

    public User convertFilteringProjectRoleAndState(@NotNull de.samply.db.model.ProjectBridgeheadUser projectBridgeheadUser) {
        Optional<de.samply.db.model.User> user = userService.fetchUser(projectBridgeheadUser.getEmail());
        return new User(
                projectBridgeheadUser.getEmail(),
                user.map(de.samply.db.model.User::getFirstName).orElse(null),
                user.map(de.samply.db.model.User::getLastName).orElse(null),
                projectBridgeheadUser.getProjectBridgehead().getBridgehead(),
                fetchHumanReadableBridgehead(projectBridgeheadUser.getProjectBridgehead()),
                null,
                null,
                null
        );
    }

    public Bridgehead convertToBridgehead(@NotNull String bridgehead) {
        Optional<String> humanReadable = bridgeheadsConfiguration.getHumanReadable(bridgehead);
        return new Bridgehead(bridgehead, humanReadable.orElse(null), fetchBridgeheadContacts(bridgehead, Optional.empty()));
    }

    private BridgeheadContact[] fetchBridgeheadContacts(@NotNull String bridgehead, Optional<String> language) {
        var configuredContacts = bridgeheadsConfiguration.getContacts(bridgehead);
        if (!configuredContacts.isEmpty()) {
            return convert(configuredContacts, language);
        }

        return userService.fetchFirstBridgeheadAdmin(bridgehead)
                .map(admin -> fetchFallbackBridgeheadContact(admin.getEmail()))
                .map(contact -> new BridgeheadContact[]{contact})
                .orElseGet(() -> new BridgeheadContact[0]);
    }

    private BridgeheadContact[] convert(List<BridgeheadsConfiguration.Contact> contacts, Optional<String> language) {
        return contacts.stream()
                .map(contact -> new BridgeheadContact(
                        fetchValue(contact.getName(), language),
                        fetchValue(contact.getDescription(), language),
                        contact.getEmailAddress()))
                .toArray(BridgeheadContact[]::new);
    }

    private BridgeheadContact fetchFallbackBridgeheadContact(String email) {
        String name = UserUtils.extractFullName(userService.fetchUser(email));
        if (name == null) {
            name = email;
        }
        return new BridgeheadContact(name, ProjectManagerConst.BRIDGEHEAD_ADMIN_CONTACT_DESCRIPTION, email);
    }

    public static User convert(de.samply.db.model.User user) {
        return new User(user.getEmail(), user.getFirstName(), user.getLastName(), null, null, null, null, null);
    }

    public FormField convert(@NotNull String title, Optional<String> label, Optional<Integer> blockInstance, Optional<Integer> fieldInstance, Optional<String> value, Optional<String> language) {
        return convert(title, label, blockInstance, fieldInstance, value, language, null);
    }

    public FormField convert(@NotNull String title, Optional<String> label, Optional<Integer> blockInstance,
                             Optional<Integer> fieldInstance, Optional<String> value,
                             Optional<String> language, ProjectState projectState) {
        ContextualDisplayMetadata titleMetadata = formConfig.getFormTitleDisplaMetadataMap().get(title);
        FormFieldConfig fieldMetadata = label
                .map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                .map(fields -> fields.get(label.get()))
                .orElse(null);
        DataType dataType = Optional.ofNullable(fieldMetadata)
                .map(FormFieldConfig::getDataType).orElse(null);
        FormFieldBlock blockMetadata = Optional.ofNullable(fieldMetadata)
                .map(FormFieldConfig::getBlock)
                .map(block -> formConfig.fetchBlock(title, block))
                .orElse(null);

        return new FormField(
                title,
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(titleMetadata, true, language, projectState),
                fetchDisplayInfo(titleMetadata, false, language, projectState),
                label.orElse(null),
                Optional.ofNullable(fieldMetadata)
                        .map(FormFieldConfig::getFieldType)
                        .orElse(null),
                fetchInactiveFixedFlag(fieldMetadata),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(fieldMetadata, true, language, projectState),
                fetchDisplayInfo(fieldMetadata, false, language, projectState),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getPlaceholder)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getGroups)
                        .map(groups -> convertGroups(title, groups, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getProperties)
                        .orElse(null),
                dataType,
                Optional.ofNullable(fieldMetadata).map(FormFieldConfig::getDisplayFormat).orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getAllowedValues)
                        .map(values -> convert(values, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::isMandatory)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::isMultiple)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getAsFile)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(blockMetadata, true, language, projectState),
                fetchDisplayInfo(blockMetadata, false, language, projectState),
                blockInstance.orElse(null),
                fieldInstance.orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(FormFieldBlock::getMultiple)
                        .orElse(null),
                label.map(_ -> formConfig.getFormTitleLabelFieldMap().get(title))
                        .map(tm -> tm.get(label.get()))
                        .map(FormFieldConfig::getBlock)
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(FormFieldBlock::getMinInstances)
                        .orElse(null),
                label.map(l -> fetchFormFieldOrder(title, l)).orElse(null),
                value.orElse(null),
                formValueDisplayService.format(
                        dataType,
                        value.orElse(null),
                        language.orElse(null),
                        Optional.ofNullable(fieldMetadata).map(FormFieldConfig::getDisplayFormat).orElse(null))
        );
    }

    private FormFieldAllowedValue[] convert(de.samply.form.core.model.FormFieldAllowedValue[] values, Optional<String> language) {
        return Optional.ofNullable(values)
                .map(Arrays::stream)
                .map(stream -> stream
                        .map(value -> convert(value, language))
                        .toArray(FormFieldAllowedValue[]::new))
                .orElse(null);
    }

    private FormFieldAllowedValue convert(de.samply.form.core.model.FormFieldAllowedValue value, Optional<String> language) {
        return Optional.ofNullable(value)
                .map(v -> new FormFieldAllowedValue(
                        v.getLabel(),
                        fetchValue(v.getDisplayName(), language),
                        fetchValue(v.getDescription(), language),
                        fetchValue(v.getShortDescription(), language)
                ))
                .orElse(null);
    }

    private FormFieldGroup[] convertGroups(String title, String[] groups, Optional<String> language) {
        if (groups == null) {
            return null;
        }
        return Arrays.stream(groups)
                .map(group -> Map.entry(
                        group,
                        formConfig.fetchGroup(title, group)
                ))
                .filter(entry -> entry.getValue() != null)
                .map(entry -> {
                    var group = entry.getKey();
                    var metadata = entry.getValue();

                    return new FormFieldGroup(
                            group,
                            fetchValue(metadata.getDisplayName(), language),
                            fetchValue(metadata.getDescription(), language),
                            fetchValue(metadata.getShortDescription(), language)
                    );
                })
                .toArray(FormFieldGroup[]::new);
    }

    private <T> T fetchValue(Map<String, T> languageMapper, Optional<String> languageCode) {
        return languageCode
                .map(languageMapper::get)  // returns the value or null
                .orElse(languageMapper.get(defaultLanguage));
    }

    // Without the project's values a conditional information is not shown; DtoFormService shows it where its
    // condition holds.
    private String fetchDisplayInfo(ContextualDisplayMetadata metadata, boolean preInfo,
                                    Optional<String> language, ProjectState projectState) {
        return fetchDisplayInfo(metadata, preInfo, language, projectState, _ -> false);
    }

    /**
     * The pre_info (or post_info) text of a form, block or field, or null if there is none, it is restricted to
     * other project states, or its condition is not met.
     */
    public String fetchDisplayInfo(ContextualDisplayMetadata metadata, boolean preInfo,
                                   Optional<String> language, ProjectState projectState,
                                   Predicate<String> isConditionMet) {
        DisplayInfo info = metadata == null
                ? null
                : (preInfo ? metadata.getPreInfo() : metadata.getPostInfo());
        if (info == null || !info.appliesTo(projectState) || info.getContent() == null
                || (info.isConditional() && !isConditionMet.test(info.getCondition()))) {
            return null;
        }
        return fetchValue(info.getContent(), language);
    }

    public FormField convert(@NotNull String title, @NotNull FormFieldConfig formFieldConfig, Optional<Integer> blockInstance, Optional<Integer> fieldInstance, Optional<String> value, Optional<String> language) {
        return convert(title, formFieldConfig, blockInstance, fieldInstance, value, language, null);
    }

    public FormField convert(@NotNull String title, @NotNull FormFieldConfig formFieldConfig,
                             Optional<Integer> blockInstance, Optional<Integer> fieldInstance,
                             Optional<String> value, Optional<String> language, ProjectState projectState) {
        ContextualDisplayMetadata titleMetadata = formConfig.getFormTitleDisplaMetadataMap().get(title);
        FormFieldBlock blockMetadata = Optional.ofNullable(formFieldConfig.getBlock())
                .map(block -> formConfig.fetchBlock(title, block))
                .orElse(null);

        return new FormField(
                title,
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(title))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(titleMetadata, true, language, projectState),
                fetchDisplayInfo(titleMetadata, false, language, projectState),
                formFieldConfig.getLabel(),
                formFieldConfig.getFieldType(),
                fetchInactiveFixedFlag(formFieldConfig),
                fetchValue(formFieldConfig.getDisplayName(), language),
                fetchValue(formFieldConfig.getDescription(), language),
                fetchValue(formFieldConfig.getShortDescription(), language),
                fetchDisplayInfo(formFieldConfig, true, language, projectState),
                fetchDisplayInfo(formFieldConfig, false, language, projectState),
                formFieldConfig.getPlaceholder(),
                convertGroups(title, formFieldConfig.getGroups(), language),
                formFieldConfig.getProperties(),
                formFieldConfig.getDataType(),
                resolveDisplayFormat(formFieldConfig),
                convert(formFieldConfig.getAllowedValues(), language),
                formFieldConfig.isMandatory(),
                formFieldConfig.isMultiple(),
                formFieldConfig.getAsFile(),
                formFieldConfig.getBlock(),
                Optional.ofNullable(formFieldConfig.getBlock())
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formFieldConfig.getBlock())
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formFieldConfig.getBlock())
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(blockMetadata, true, language, projectState),
                fetchDisplayInfo(blockMetadata, false, language, projectState),
                blockInstance.orElse(null),
                fieldInstance.orElse(null),
                Optional.ofNullable(formFieldConfig.getBlock())
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(FormFieldBlock::getMultiple)
                        .orElse(null),
                Optional.ofNullable(formFieldConfig.getBlock())
                        .map(b -> formConfig.fetchBlock(title, b))
                        .map(FormFieldBlock::getMinInstances)
                        .orElse(null),
                fetchFormFieldOrder(title, formFieldConfig.getLabel()),
                value.orElse(null),
                formValueDisplayService.format(
                        formFieldConfig.getDataType(), value.orElse(null), language.orElse(null),
                        formFieldConfig.getDisplayFormat())
        );
    }

    private int fetchFormFieldOrder(String title, String label) {
        return formTemplateConfig.isProjectFormFieldTitle(title) ?
                formTemplateConfig.fetchProjectFormFieldOrder(title, label) :
                formConfig.getFormTitleLabelOrderMap().get(title).get(label);
    }

    // FIXED entries have no persisted value, so unlike DYNAMIC fields (whose
    // displayValue already reflects the default applied internally by
    // FormValueDisplayService.format), an unset display_format would leave
    // the frontend with no hint of which config key its own native rendering
    // should follow. Resolve the same default here so a FIXED field's
    // effective format is never silently null.
    private DisplayFormatKey resolveDisplayFormat(FormFieldConfig formFieldConfig) {
        DisplayFormatKey configured = formFieldConfig.getDisplayFormat();
        if (configured != null || formFieldConfig.getFieldType() != FormFieldType.FIXED) {
            return configured;
        }
        return formValueDisplayService.defaultDisplayFormat(formFieldConfig.getDataType());
    }

    private Boolean fetchInactiveFixedFlag(FormFieldConfig fieldConfig) {
        // Active is true by default and remains an internal backend concern for
        // DYNAMIC fields. The frontend only needs an explicit false marker to
        // suppress a native field referenced by an inactive FIXED entry.
        return fieldConfig != null
                && fieldConfig.getFieldType() == FormFieldType.FIXED
                && !fieldConfig.isActive()
                ? Boolean.FALSE
                : null;
    }

    public FormField convert(@NotNull ProjectFormField projectFormField, Optional<String> language) {
        return convert(
                projectFormField.getFormTitle(),
                Optional.of(projectFormField.getLabel()),
                Optional.ofNullable(projectFormField.getBlockInstance()),
                Optional.ofNullable(projectFormField.getFieldInstance()),
                Optional.ofNullable(projectFormField.getValue()),
                language,
                Optional.ofNullable(projectFormField.getProject()).map(de.samply.db.model.Project::getState).orElse(null));
    }

    public Form convert(@NotNull ProjectForm projectForm, Optional<String> language) {
        return convertForm(
                projectForm.getFormTitle(),
                language,
                Optional.ofNullable(projectForm.getProject()).map(de.samply.db.model.Project::getState).orElse(null));
    }

    public Form convertForm(@NotNull String formTitle, Optional<String> language, ProjectState projectState) {
        return convertForm(formTitle, language, projectState, _ -> false);
    }

    /** A form with the conditions of its pre_info/post_info decided by {@code isConditionMet}. */
    public Form convertForm(@NotNull String formTitle, Optional<String> language, ProjectState projectState,
                            Predicate<String> isConditionMet) {
        ContextualDisplayMetadata metadata = formConfig.getFormTitleDisplaMetadataMap().get(formTitle);
        return new Form(
                formTitle,
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(formTitle))
                        .map(DisplayMetadata::getDisplayName)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(formTitle))
                        .map(DisplayMetadata::getDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                Optional.ofNullable(formConfig.getFormTitleDisplaMetadataMap().get(formTitle))
                        .map(DisplayMetadata::getShortDescription)
                        .map(m -> fetchValue(m, language))
                        .orElse(null),
                fetchDisplayInfo(metadata, true, language, projectState, isConditionMet),
                fetchDisplayInfo(metadata, false, language, projectState, isConditionMet)
        );
    }

    public Optional<Results> fetchResults(@NotNull de.samply.db.model.Project project) {
        Set<ProjectBridgeheadUser> finalUsers = projectBridgeheadUserService.fetchUsers(ProjectRole.FINAL, project);
        Optional<ProjectBridgeheadUser> finalUser = finalUsers.stream().filter(user -> user.getProjectState() == UserProjectState.ACCEPTED).findAny();
        AtomicReference<Optional<String>> email = new AtomicReference<>(Optional.empty());
        AtomicReference<Optional<String>> firstName = new AtomicReference<>(Optional.empty());
        AtomicReference<Optional<String>> lastName = new AtomicReference<>(Optional.empty());
        if (finalUser.isEmpty()) {
            if (finalUsers.isEmpty()) {
                return Optional.empty();
            }
            finalUser = finalUsers.stream().findAny();
        }
        finalUser.ifPresent(user -> email.set(Optional.of(user.getEmail())));
        email.get().flatMap(userService::fetchUser).ifPresent(tempUser -> {
            // A user's names can be missing (e.g. no last name in the identity provider)
            firstName.set(Optional.ofNullable(tempUser.getFirstName()));
            lastName.set(Optional.ofNullable(tempUser.getLastName()));
        });
        return Optional.of(new Results(null, null, fetchValue(email), fetchValue(firstName), fetchValue(lastName),
                fetchProjectResultsUrl(project, finalUser),
                project.getCreatorResultsState(),
                null,
                fetchValue(new AtomicReference<>(finalUser), ProjectBridgeheadUser::getProjectState)));
    }

    private String fetchProjectResultsUrl(@NotNull de.samply.db.model.Project project, Optional<ProjectBridgeheadUser> finalUser) {
        return (finalUser.isPresent() && finalUser.get().getProjectState() == UserProjectState.ACCEPTED) ? project.getResultsUrl() : ProjectManagerConst.NOT_AUTHORIZED;
    }

    public Results fetchResults(@NotNull de.samply.db.model.ProjectBridgehead projectBridgehead) {
        Optional<BridgeheadAdminUser> bridgeheadAdmin = userService.fetchFirstBridgeheadAdmin(projectBridgehead);
        AtomicReference<Optional<de.samply.db.model.User>> user = new AtomicReference<>(Optional.empty());
        bridgeheadAdmin.ifPresent(tempUser -> user.set(userService.fetchUser(tempUser.getEmail())));
        AtomicReference<Optional<String>> humanReadableBridgehead = new AtomicReference<>(bridgeheadsConfiguration.getHumanReadable(projectBridgehead.getBridgehead()));
        return new Results(projectBridgehead.getBridgehead(),
                fetchValue(humanReadableBridgehead),
                fetchValue(user, de.samply.db.model.User::getEmail),
                fetchValue(user, de.samply.db.model.User::getFirstName),
                fetchValue(user, de.samply.db.model.User::getLastName),
                fetchProjectBridgeheadResults(projectBridgehead),
                projectBridgehead.getCreatorResultsState(),
                projectBridgehead.getState(),
                null
        );
    }

    public ProjectAndForms convertToProjectAndForms(@NotNull de.samply.db.model.Project project, Optional<String> language) {
        return new ProjectAndForms(
                convert(project),
                formService
                        .fetchProjectForms(project)
                        .stream()
                        .map(f -> convert(f, language))
                        .toArray(Form[]::new),
                formService
                        .fetchProjectFormFields(project)
                        .stream()
                        .map(f -> convert(f, language))
                        .toArray(FormField[]::new)
        );
    }

    public FormTemplate convert(@NotNull FormTemplateMetadata formTemplateMetadata, Optional<String> language) {
        return new FormTemplate(
                formTemplateMetadata.getTemplate(),
                Optional.ofNullable(formTemplateMetadata.getLanguageDisplayNameMap().get(language.orElse(defaultLanguage)))
                        .orElse(formTemplateMetadata.getLanguageDisplayNameMap().get(defaultLanguage)));
    }

    private String fetchProjectBridgeheadResults(@NotNull de.samply.db.model.ProjectBridgehead projectBridgehead) {
        return (projectBridgehead.getState() == ProjectBridgeheadState.ACCEPTED) ? projectBridgehead.getResultsUrl() : ProjectManagerConst.NOT_AUTHORIZED;
    }

    private <O> O fetchValue(AtomicReference<Optional<O>> value) {
        return value.get().isPresent() ? value.get().get() : null;
    }

    private <I, O> O fetchValue(AtomicReference<Optional<I>> value, Function<I, O> function) {
        return value.get().isPresent() ? function.apply(value.get().get()) : null;
    }

}
