package de.samply.aop;

import de.samply.annotations.ConditionalOnModule;
import de.samply.annotations.ConditionalOnModuleTest;
import de.samply.annotations.EmailSender;
import de.samply.annotations.EmailSenderIfError;
import de.samply.annotations.EmailSenders;
import de.samply.annotations.EmailSendersIfError;
import de.samply.app.ProjectManagerConst;
import de.samply.bridgehead.BridgeheadsConfiguration;
import de.samply.db.model.Project;
import de.samply.db.model.ProjectBridgehead;
import de.samply.db.model.ProjectBridgeheadUser;
import de.samply.email.*;
import de.samply.modules.OptionalModule;
import de.samply.project.ProjectBridgeheadService;
import de.samply.project.ProjectBridgeheadUserService;
import de.samply.project.state.ProjectBridgeheadState;
import de.samply.project.state.ProjectState;
import de.samply.security.SessionUser;
import de.samply.user.UserService;
import de.samply.user.roles.OrganisationRoleToProjectRoleMapper;
import de.samply.user.roles.ProjectRole;
import de.samply.user.roles.UserProjectRoles;
import de.samply.utils.AspectUtils;
import de.samply.utils.EmailUtils;
import de.samply.utils.LanguageUtils;
import de.samply.utils.ProjectRolesUtils;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Supplier;

// Part of EMAILS: with emails disabled the @EmailSender annotations do nothing, without looking up the recipients
@Component
@Aspect
@ConditionalOnModule(OptionalModule.EMAILS)
// Also in test mode: the emails are rendered and logged instead of sent
@ConditionalOnModuleTest(OptionalModule.EMAILS)
public class EmailSenderAspect {

    // Services
    private final EmailSendingService emailSendingService;
    private final SessionUser sessionUser;
    private final UserService userService;
    private final ProjectBridgeheadService projectBridgeheadService;
    private final ProjectBridgeheadUserService projectBridgeheadUserService;

    private final OrganisationRoleToProjectRoleMapper organisationRoleToProjectRoleMapper;
    private final EmailKeyValuesFactory emailKeyValuesFactory;
    private final BridgeheadsConfiguration bridgeheadsConfiguration;
    private final EmailTemplates emailTemplates;
    private final String defaultLanguage;

    public EmailSenderAspect(EmailSendingService emailSendingService,
                             SessionUser sessionUser,
                             UserService userService,
                             ProjectBridgeheadService projectBridgeheadService,
                             ProjectBridgeheadUserService projectBridgeheadUserService,
                             OrganisationRoleToProjectRoleMapper organisationRoleToProjectRoleMapper,
                             EmailKeyValuesFactory emailKeyValuesFactory,
                             BridgeheadsConfiguration bridgeheadsConfiguration,
                             EmailTemplates emailTemplates,
                             @Value(ProjectManagerConst.DEFAULT_LANGUAGE_SV) String defaultLanguage) {
        this.emailSendingService = emailSendingService;
        this.sessionUser = sessionUser;
        this.userService = userService;
        this.projectBridgeheadService = projectBridgeheadService;
        this.projectBridgeheadUserService = projectBridgeheadUserService;
        this.organisationRoleToProjectRoleMapper = organisationRoleToProjectRoleMapper;
        this.emailKeyValuesFactory = emailKeyValuesFactory;
        this.bridgeheadsConfiguration = bridgeheadsConfiguration;
        this.emailTemplates = emailTemplates;
        this.defaultLanguage = LanguageUtils.normalize(defaultLanguage);
    }

    @SuppressWarnings("EmptyMethod")
    @Pointcut("@annotation(de.samply.annotations.EmailSender)")
    public void emailSenderPointcut() {
    }

    @SuppressWarnings("EmptyMethod")
    @Pointcut("@annotation(de.samply.annotations.EmailSenders)")
    public void emailSendersPointcut() {
    }

    @SuppressWarnings("EmptyMethod")
    @Pointcut("@annotation(de.samply.annotations.EmailSenderIfError)")
    public void emailSenderIfErrorPointcut() {
    }

    @SuppressWarnings("EmptyMethod")
    @Pointcut("@annotation(de.samply.annotations.EmailSendersIfError)")
    public void emailSendersIfErrorPointcut() {
    }


    @Around("emailSenderPointcut()")
    public Object aroundEmailSender(ProceedingJoinPoint joinPoint) throws Throwable {
        return aroundEmailSender(joinPoint, true, false);
    }

    @Around("emailSendersPointcut()")
    public Object aroundEmailSenders(ProceedingJoinPoint joinPoint) throws Throwable {
        return aroundEmailSender(joinPoint, false, false);
    }

    @Around("emailSenderIfErrorPointcut()")
    public Object aroundEmailSenderIfError(ProceedingJoinPoint joinPoint) throws Throwable {
        return aroundEmailSender(joinPoint, true, true);
    }

    @Around("emailSendersIfErrorPointcut()")
    public Object aroundEmailSendersIfError(ProceedingJoinPoint joinPoint) throws Throwable {
        return aroundEmailSender(joinPoint, false, true);
    }

    private Object aroundEmailSender(ProceedingJoinPoint joinPoint, boolean isSingleEmailSender, boolean ifError) throws Throwable {
        try {
            @SuppressWarnings("rawtypes") ResponseEntity responseEntity = (ResponseEntity) joinPoint.proceed();
            if (responseEntity.getStatusCode().is2xxSuccessful() ^ ifError) {
                sendEmail(joinPoint, isSingleEmailSender, ifError);
            }
            return responseEntity;
        } catch (Exception e) {
            if (ifError) {
                sendEmail(joinPoint, isSingleEmailSender, true);
            }
            throw new RuntimeException(e);
        }
    }

    // An email to send: the recipient and its type
    private record Email(EmailRecipient recipient, EmailTemplateType type) {

        private String address() {
            return EmailUtils.normalize(recipient.getEmail());
        }

        private String site() {
            return recipient.getBridgehead().map(ProjectBridgehead::getBridgehead).orElse("");
        }

        private boolean isApprovalContact() {
            return recipient.getRole() == ProjectRole.BRIDGEHEAD_APPROVAL_CONTACT;
        }

        // One per person; approval contacts have no access to the project manager, so they get one per site
        private String key() {
            return isApprovalContact() ? address() + " " + site() : address();
        }
    }

    private void sendEmail(ProceedingJoinPoint joinPoint, boolean isSingleEmailSender, boolean ifError) {
        List<Email> emails = new ArrayList<>();
        if (isSingleEmailSender) {
            if (ifError) {
                addEmailsFromEmailSenderIfError(joinPoint, fetchEmailSenderIfError(joinPoint), emails);
            } else {
                addEmailsFromEmailSender(joinPoint, fetchEmailSender(joinPoint), emails);
            }
        } else {
            if (ifError) {
                addEmailsFromEmailSendersIfError(joinPoint, fetchEmailSendersIfError(joinPoint), emails);
            } else {
                addEmailsFromEmailSenders(joinPoint, fetchEmailSenders(joinPoint), emails);
            }
        }
        keepOneEmailPerPerson(emails).forEach(email -> sendEmail(email.recipient(), email::type));
    }

    // One email per person and action, also with several roles, sites or email types: in the request they see everything
    // they have to do.
    private Collection<Email> keepOneEmailPerPerson(List<Email> emails) {
        Map<String, Email> result = new LinkedHashMap<>();
        emails.stream()
                .sorted(emailPriority())
                .filter(email -> !result.containsKey(email.address()))
                .forEach(email -> result.putIfAbsent(email.key(), email));
        return result.values();
    }

    // Emails without a template are not sent, so they come last; then the first role in time order
    private Comparator<Email> emailPriority() {
        return Comparator.comparing((Email email) -> !hasTemplate(email))
                .thenComparing(email -> email.recipient().getRole(), ProjectRolesUtils::compare)
                .thenComparing(Email::isApprovalContact)
                .thenComparing(Email::site);
    }

    private boolean hasTemplate(Email email) {
        return emailTemplates.getTemplateAndSubject(email.type(), email.recipient().getRole(),
                email.recipient().getBridgehead().map(ProjectBridgehead::getBridgehead)).isPresent();
    }

    private void addEmailsFromEmailSenders(ProceedingJoinPoint joinPoint, Optional<EmailSenders> emailSendersOptional,
                                           List<Email> emails) {
        emailSendersOptional.ifPresent(emailSenders -> Arrays.stream(emailSenders.value()).forEach(emailSender ->
                addEmailsFromEmailSender(joinPoint, Optional.of(emailSender), emails)));
    }

    private void addEmailsFromEmailSender(ProceedingJoinPoint joinPoint, Optional<EmailSender> emailSenderOptional,
                                          List<Email> emails) {
        emailSenderOptional
                .filter(emailSender -> isInProjectStates(joinPoint, emailSender.projectStates()))
                .ifPresent(emailSender -> fetchEmailRecipients(emailSender::recipients, joinPoint)
                        .forEach(emailRecipient -> emails.add(new Email(emailRecipient, emailSender.templateType()))));
    }

    private boolean isInProjectStates(ProceedingJoinPoint joinPoint, ProjectState[] projectStates) {
        return projectStates.length == 0 || AspectUtils.fetchProject(joinPoint)
                .map(project -> Arrays.asList(projectStates).contains(project.getState()))
                .orElse(false);
    }

    private void addEmailsFromEmailSendersIfError(ProceedingJoinPoint joinPoint, Optional<EmailSendersIfError> emailSendersIfErrorOptional,
                                                  List<Email> emails) {
        emailSendersIfErrorOptional.ifPresent(emailSendersIfError -> Arrays.stream(emailSendersIfError.value()).forEach(emailSenderIfError ->
                addEmailsFromEmailSenderIfError(joinPoint, Optional.of(emailSenderIfError), emails)));
    }

    private void addEmailsFromEmailSenderIfError(ProceedingJoinPoint joinPoint, Optional<EmailSenderIfError> emailSenderIfErrorOptional,
                                                 List<Email> emails) {
        emailSenderIfErrorOptional.ifPresent(emailSenderIfError -> fetchEmailRecipients(emailSenderIfError::recipients, joinPoint)
                .forEach(emailRecipient -> emails.add(new Email(emailRecipient, emailSenderIfError.templateType()))));
    }

    @Async(ProjectManagerConst.ASYNC_EMAIL_SENDER_EXECUTOR)
    protected void sendEmail(EmailRecipient emailRecipient, Supplier<EmailTemplateType> emailTemplateTypeSupplier) {
        try {
            emailSendingService.sendEmail(emailRecipient.getEmail(), emailRecipient.getProject(), emailRecipient.getBridgehead(),
                    emailRecipient.getRole(), emailTemplateTypeSupplier.get(), emailKeyValuesFactory.newInstance().add(emailRecipient));
        } catch (EmailServiceException e) {
            throw new RuntimeException(e);
        }
    }

    private Optional<EmailSender> fetchEmailSender(JoinPoint joinPoint) {
        return AspectUtils.fetchT(joinPoint, EmailSender.class);
    }

    private Optional<EmailSenders> fetchEmailSenders(JoinPoint joinPoint) {
        return AspectUtils.fetchT(joinPoint, EmailSenders.class);
    }

    private Optional<EmailSenderIfError> fetchEmailSenderIfError(JoinPoint joinPoint) {
        return AspectUtils.fetchT(joinPoint, EmailSenderIfError.class);
    }

    private Optional<EmailSendersIfError> fetchEmailSendersIfError(JoinPoint joinPoint) {
        return AspectUtils.fetchT(joinPoint, EmailSendersIfError.class);
    }

    private Set<EmailRecipient> fetchEmailRecipients(Supplier<EmailRecipientType[]> emailRecipientTypesSupplier, ProceedingJoinPoint joinPoint) {
        Set<EmailRecipient> result = new HashSet<>();
        Optional<Project> project = AspectUtils.fetchProject(joinPoint);
        Optional<ProjectBridgehead> projectBridgehead = AspectUtils.fetchBridgehead(joinPoint);
        Optional<String> email = AspectUtils.fetchEmail(joinPoint);
        Optional<String> message = AspectUtils.fetchMessage(joinPoint);
        Arrays.stream(emailRecipientTypesSupplier.get()).forEach(emailRecipientType ->
                result.addAll(switch (emailRecipientType) {
                    case SESSION_USER -> fetchEmailRecipientsForSessionUser(project, projectBridgehead);
                    case CREATOR -> fetchEmailRecipientsForCreator(project, projectBridgehead);
                    case EMAIL_ANNOTATION -> fetchEmailRecipientsForEmailAnnotation(project, projectBridgehead, email);
                    case ALL_BRIDGEHEAD_ADMINS -> fetchEmailRecipientsForAllBridgeheadAdminsOfTheProject(project);
                    case ALL_DEVELOPERS -> fetchEmailRecipientsForAllDeveloperUsersOfTheProject(project);
                    case ALL_PILOTS -> fetchEmailRecipientsForAllPilotUsersOfTheProject(project);
                    case ALL_FINALS -> fetchEmailRecipientsForAllFinalUsersOfTheProject(project);
                    case BRIDGEHEAD_ADMIN -> fetchEmailRecipientsForBridgeheadAdmin(project, projectBridgehead);
                    case BRIDGEHEAD_APPROVAL_CONTACTS ->
                            fetchEmailRecipientsForBridgeheadApprovalContacts(project, projectBridgehead);
                    case BRIDGEHEAD_ADMINS_WHO_HAVE_NOT_ACCEPTED_NOR_REJECTED_THE_PROJECT ->
                            fetchEmailRecipientsForBridgeheadAdminsWhoHaveNotAcceptedNorRejectedTheProject(project);
                    case PROJECT_MANAGER_ADMIN ->
                            fetchEmailRecipientsForProjectManagerAdmin(project, projectBridgehead);
                    case CENTRAL_APPROVAL_COMMITTEE ->
                            fetchEmailRecipientsForCentralApprovalCommittee(project, projectBridgehead);
                    case PROJECT_ALL -> fetchEmailRecipientsForAllProjectUsers(project, projectBridgehead);
                }));
        if (message.isPresent()) {
            result.forEach(emailRecipient -> emailRecipient.setMessage(message));
        }
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForCreator(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        if (project.isPresent()) {
            project.ifPresent(value -> result.add(new EmailRecipient(value.getCreatorEmail(), project, bridgehead, ProjectRole.CREATOR)));
        }
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForAllDeveloperUsersOfTheProject(Optional<Project> project) {
        return fetchEmailRecipientsForAllDeveloperUsersOfTheProject(project, ProjectRole.DEVELOPER);
    }

    private Set<EmailRecipient> fetchEmailRecipientsForAllPilotUsersOfTheProject(Optional<Project> project) {
        return fetchEmailRecipientsForAllDeveloperUsersOfTheProject(project, ProjectRole.PILOT);
    }

    private Set<EmailRecipient> fetchEmailRecipientsForAllFinalUsersOfTheProject(Optional<Project> project) {
        return fetchEmailRecipientsForAllDeveloperUsersOfTheProject(project, ProjectRole.FINAL);
    }

    private Set<EmailRecipient> fetchEmailRecipientsForAllDeveloperUsersOfTheProject(Optional<Project> project, ProjectRole projectRole) {
        Set<EmailRecipient> result = new HashSet<>();
        if (project.isPresent()) {
            projectBridgeheadUserService
                    .fetchUsers(projectRole, project.get())
                    .stream()
                    .filter(projectBridgeheadUser -> !projectBridgeheadUser.getEmail().equals(sessionUser.getEmail()))
                    .forEach(projectBridgeheadUser ->
                            result.add(
                                    new EmailRecipient(
                                            projectBridgeheadUser.getEmail(),
                                            project,
                                            Optional.of(projectBridgeheadUser.getProjectBridgehead()),
                                            projectRole)));
        }
        return result;
    }


    private Set<EmailRecipient> fetchEmailRecipientsForAllBridgeheadAdminsOfTheProject(Optional<Project> project) {
        Set<EmailRecipient> result = new HashSet<>();
        if (project.isPresent()) {
            project.ifPresent(value -> projectBridgeheadService
                    .fetchBridgeheads(value)
                    .forEach(projectBridgehead -> userService
                            .fetchBridgeheadAdmin(projectBridgehead)
                            .forEach(bridgeheadAdminUser -> result.add(
                                    new EmailRecipient(
                                            bridgeheadAdminUser.getEmail(),
                                            project,
                                            Optional.of(projectBridgehead),
                                            ProjectRole.BRIDGEHEAD_ADMIN)))));
        }
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForSessionUser(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        Optional<UserProjectRoles> userProjectRolesOptional = fetchSessionUserProjectRoles(project);
        userProjectRolesOptional.ifPresent(userProjectRoles -> {
            ProjectRole projectRole = null;
            if (bridgehead.isPresent()) {
                List<ProjectRole> bridgeheadRolesOrderedInTimeDescendent = userProjectRoles.getBridgeheadRolesOrderedInDescendentTime(bridgehead.get().getBridgehead());
                if (!bridgeheadRolesOrderedInTimeDescendent.isEmpty()) {
                    projectRole = bridgeheadRolesOrderedInTimeDescendent.getFirst();
                }
            }
            if (projectRole == null) {
                Set<ProjectRole> rolesNotDependentOnBridgeheads = userProjectRoles.getRolesNotDependentOnBridgeheads();
                if (!rolesNotDependentOnBridgeheads.isEmpty()) {
                    projectRole = ProjectRolesUtils.orderCollectionInDescendentTime(rolesNotDependentOnBridgeheads).getFirst();
                }
            }
            if (projectRole == null) {
                projectRole = ProjectRole.DEFAULT;
            }
            result.add(new EmailRecipient(sessionUser.getEmail(), project, bridgehead, projectRole));
        });
        return result;
    }

    private Optional<UserProjectRoles> fetchSessionUserProjectRoles(Optional<Project> project) {
        return (project.isPresent()) ? organisationRoleToProjectRoleMapper.map(project.get()) : Optional.empty();
    }

    private Set<EmailRecipient> fetchEmailRecipientsForEmailAnnotation(Optional<Project> project, Optional<ProjectBridgehead> bridgehead, Optional<String> email) {
        Set<EmailRecipient> result = new HashSet<>();
        if (email.isPresent()) {
            ProjectRole projectRole = ProjectRole.DEFAULT;
            if (project.isPresent() && bridgehead.isPresent()) {
                Optional<ProjectBridgeheadUser> projectBridgeheadUser = fetchProjectBridgeheadUser(bridgehead.get(), email.get());
                if (projectBridgeheadUser.isPresent()) {
                    projectRole = projectBridgeheadUser.get().getProjectRole();
                }
            }
            result.add(new EmailRecipient(email.get(), project, bridgehead, projectRole));
        }
        return result;
    }

    private Optional<ProjectBridgeheadUser> fetchProjectBridgeheadUser(ProjectBridgehead bridgehead, String email) {
        List<ProjectBridgeheadUser> projectBridgeheadUserList =
                ProjectRolesUtils.orderCollectionInDescendentTime(
                        projectBridgeheadUserService.fetchUsers(email, bridgehead),
                        ProjectBridgeheadUser::getProjectRole);
        if (!projectBridgeheadUserList.isEmpty()) {
            return Optional.of(projectBridgeheadUserList.getFirst());
        } else {
            return Optional.empty();
        }
    }

    private Set<EmailRecipient> fetchEmailRecipientsForBridgeheadAdmin(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        fetchProjectBridgeheads(project, bridgehead)
                .forEach(projectBridgehead -> userService
                        .fetchBridgeheadAdmin(projectBridgehead)
                        .forEach(bridgeheadAdminUser -> result.add(
                                new EmailRecipient(
                                        bridgeheadAdminUser.getEmail(),
                                        project,
                                        Optional.of(projectBridgehead),
                                        ProjectRole.BRIDGEHEAD_ADMIN))));
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForBridgeheadApprovalContacts(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        fetchProjectBridgeheads(project, bridgehead).forEach(projectBridgehead -> bridgeheadsConfiguration
                .getApprovalContacts(projectBridgehead.getBridgehead()).stream()
                .filter(contact -> contact.getEmailAddress() != null && !contact.getEmailAddress().isBlank())
                .forEach(contact -> {
                    EmailRecipient emailRecipient = new EmailRecipient(contact.getEmailAddress(), project,
                            Optional.of(projectBridgehead), ProjectRole.BRIDGEHEAD_APPROVAL_CONTACT);
                    emailRecipient.setName(fetchName(contact));
                    result.add(emailRecipient);
                }));
        return result;
    }

    // In the default language, else in any configured language
    private Optional<String> fetchName(BridgeheadsConfiguration.Contact contact) {
        return Optional.ofNullable(contact.getName().get(defaultLanguage))
                .or(() -> contact.getName().values().stream().findFirst());
    }

    private Set<EmailRecipient> fetchEmailRecipientsForBridgeheadAdminsWhoHaveNotAcceptedNorRejectedTheProject(Optional<Project> project) {
        Set<EmailRecipient> result = new HashSet<>();
        fetchProjectBridgeheadsNotAcceptedNorRejected(project)
                .forEach(projectBridgehead -> userService
                        .fetchBridgeheadAdmin(projectBridgehead)
                        .forEach(bridgeheadAdminUser -> result.add(
                                new EmailRecipient(
                                        bridgeheadAdminUser.getEmail(),
                                        project,
                                        Optional.of(projectBridgehead),
                                        ProjectRole.BRIDGEHEAD_ADMIN))));
        return result;
    }

    private Set<ProjectBridgehead> fetchProjectBridgeheadsNotAcceptedNorRejected(Optional<Project> project) {
        return project
                .map(p -> projectBridgeheadService.fetchBridgeheads(p, ProjectBridgeheadState.CREATED))
                .orElse(Collections.emptySet());
    }


    private Set<ProjectBridgehead> fetchProjectBridgeheads(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        if (project.isEmpty()) {
            return new HashSet<>();
        }
        return bridgehead.map(Set::of).orElseGet(() -> projectBridgeheadService.fetchBridgeheads(project.get()));
    }

    private Set<EmailRecipient> fetchEmailRecipientsForProjectManagerAdmin(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        userService.fetchAllProjectManagerAdmins().forEach(projectManagerAdminUser ->
                result.add(new EmailRecipient(projectManagerAdminUser.getEmail(), project, bridgehead, ProjectRole.PROJECT_MANAGER_ADMIN)));
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForCentralApprovalCommittee(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Set<EmailRecipient> result = new HashSet<>();
        userService.fetchAllCentralApprovalCommitteeUsers().forEach(committeeUser ->
                result.add(new EmailRecipient(committeeUser.getEmail(), project, bridgehead, ProjectRole.CENTRAL_APPROVAL_COMMITTEE)));
        return result;
    }

    private Set<EmailRecipient> fetchEmailRecipientsForAllProjectUsers(Optional<Project> project, Optional<ProjectBridgehead> bridgehead) {
        Map<String, EmailRecipient> userEmailRecipientMap = new HashMap<>();
        fetchProjectBridgeheads(project, bridgehead).forEach(projectBridgehead -> {
            projectBridgeheadUserService.fetchUsers(projectBridgehead).forEach(projectBridgeheadUser -> {
                boolean addUser;
                EmailRecipient emailRecipient = userEmailRecipientMap.get(projectBridgeheadUser.getEmail());
                if (emailRecipient != null) {
                    addUser = ProjectRolesUtils.compare(emailRecipient.getRole(), projectBridgeheadUser.getProjectRole()) > 0;
                } else {
                    addUser = true;
                }
                if (addUser) {
                    userEmailRecipientMap.put(projectBridgeheadUser.getEmail(),
                            new EmailRecipient(projectBridgeheadUser.getEmail(), project, Optional.of(projectBridgehead), projectBridgeheadUser.getProjectRole()));
                }
            });
            userService
                    .fetchBridgeheadAdmin(projectBridgehead)
                    .forEach(bridgeheadAdminUser -> {
                        if (!userEmailRecipientMap.containsKey(bridgeheadAdminUser.getEmail())) {
                            userEmailRecipientMap.put(
                                    bridgeheadAdminUser.getEmail(),
                                    new EmailRecipient(
                                            bridgeheadAdminUser.getEmail(),
                                            project,
                                            project.flatMap(p -> projectBridgeheadService.fetchBridgehead(p, bridgeheadAdminUser.getBridgehead())),
                                            ProjectRole.BRIDGEHEAD_ADMIN));
                        }
                    });
        });
        userService.fetchAllProjectManagerAdmins().forEach(projectManagerAdminUser -> {
            if (!userEmailRecipientMap.containsKey(projectManagerAdminUser.getEmail())) {
                userEmailRecipientMap.put(projectManagerAdminUser.getEmail(), new EmailRecipient(projectManagerAdminUser.getEmail(), project, Optional.empty(), ProjectRole.PROJECT_MANAGER_ADMIN));
            }
        });
        return new HashSet<>(userEmailRecipientMap.values());
    }


}
