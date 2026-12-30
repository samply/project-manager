package de.samply.annotations;

import de.samply.project.state.LocalApprovalState;
import de.samply.project.state.ProjectBridgeheadState;
import de.samply.project.state.ProjectState;
import de.samply.project.state.UserProjectState;
import de.samply.query.QueryState;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)

public @interface StateConstraints {
    ProjectState[] projectStates() default {};
    ProjectBridgeheadState[] projectBridgeheadStates() default {};
    QueryState[] queryStates() default {};
    UserProjectState[] userProjectStates() default {};
    // Only checked with the module LOCAL_APPROVAL (ENABLE_LOCAL_APPROVAL)
    LocalApprovalState[] localApprovalStates() default {};
}
