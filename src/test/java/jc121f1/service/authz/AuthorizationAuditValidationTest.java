package jc121f1.service.authz;

import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.services.auth.exceptions.AuthValidationException;
import jc121f1.services.authz.audit.AuthorizationAudit;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.authz.exceptions.PolicyValidationException;
import jc121f1.services.instance.exceptions.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Focused audit classifications for shared and Auth-specific request validation failures. */
class AuthorizationAuditValidationTest {
    private final List<AuthorizationAuditEvent> events = new ArrayList<>();
    private final AuthorizationAudit audit = new AuthorizationAudit(Clock.systemUTC(), events::add);

    @Test
    void shared_request_validation_failures_are_invalid_input() {
        AuthorizationAuditEvent event = record(new RequestValidationException(
                List.of(new FieldViolation("newOwnerUserId", "required"))));

        assertThat(event.outcome()).isEqualTo(AuthorizationAuditEvent.Outcome.ERROR);
        assertThat(event.reason()).isEqualTo("INVALID_INPUT");
        assertThat(event.toString()).doesNotContain("newOwnerUserId");
    }

    @Test
    void auth_specific_and_instance_validation_subclasses_keep_the_classification() {
        for (RuntimeException error : List.of(
                new AuthValidationException("Cannot add user to a non-active account"),
                new ValidationException("private instance detail"))) {
            AuthorizationAuditEvent event = record(error);
            assertThat(event.outcome()).isEqualTo(AuthorizationAuditEvent.Outcome.ERROR);
            assertThat(event.reason()).isEqualTo("INVALID_INPUT");
            assertThat(event.toString()).doesNotContain("private", "non-active");
        }
    }

    @Test
    void other_audit_classifications_do_not_change() {
        assertThat(record(new AuthorizationDeniedException()).reason()).isEqualTo("ACCESS_DENIED");
        assertThat(record(new AuthorizationDeniedException()).outcome())
                .isEqualTo(AuthorizationAuditEvent.Outcome.DENY);
        assertThat(record(new PolicyValidationException("private policy detail")).reason()).isEqualTo("INVALID_INPUT");
        assertThat(record(new IllegalStateException("private failure detail")).reason()).isEqualTo("INTERNAL_ERROR");
        assertThat(events).allSatisfy(event -> assertThat(event.toString()).doesNotContain("private"));
    }

    private AuthorizationAuditEvent record(RuntimeException error) {
        audit.failure(AuthorizationAuditEvent.Kind.IDENTITY_OPERATION,
                new AuthenticatedSession("a-1", "u-1", Session.SubjectType.USER), "auth:TransferOwnership",
                null, null, null, error);
        return events.getLast();
    }
}
