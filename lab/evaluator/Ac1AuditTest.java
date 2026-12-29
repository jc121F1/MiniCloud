package jc121f1.lab;

import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * New behaviour of card MC-036. It fails on the base commit. The audit trail classifies a shared request-shape failure the same
 * way as the service-specific ones, so a service can throw it. Lab-owned: candidates must not edit this file.
 */
class Ac1AuditTest extends Ac1AuditFixture {
    @Test
    void a_shared_request_validation_failure_is_audited_as_invalid_input() {
        AuthorizationAuditEvent event = record(new RequestValidationException(
                List.of(new FieldViolation("newOwnerUserId", "required"))));

        assertThat(event.outcome()).isEqualTo(AuthorizationAuditEvent.Outcome.ERROR);
        assertThat(event.reason()).isEqualTo("INVALID_INPUT");
    }
}
