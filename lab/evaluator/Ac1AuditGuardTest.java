package jc121f1.lab;

import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.authz.exceptions.PolicyValidationException;
import jc121f1.services.instance.exceptions.ValidationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Audit classifications that must always hold. Lab-owned: candidates must not edit this file. */
class Ac1AuditGuardTest extends Ac1AuditFixture {
    @Test
    void existing_classifications_do_not_change() {
        assertThat(record(new PolicyValidationException("private-text")).reason()).isEqualTo("INVALID_INPUT");
        assertThat(record(new ValidationException("private-text")).reason()).isEqualTo("INVALID_INPUT");
        assertThat(record(new AuthorizationDeniedException()).reason()).isEqualTo("ACCESS_DENIED");
        assertThat(record(new AuthorizationDeniedException()).outcome())
                .isEqualTo(AuthorizationAuditEvent.Outcome.DENY);
        assertThat(record(new IllegalStateException("private-text")).reason()).isEqualTo("INTERNAL_ERROR");
        assertThat(events).allSatisfy(event -> assertThat(event.toString()).doesNotContain("private-text"));
    }
}
