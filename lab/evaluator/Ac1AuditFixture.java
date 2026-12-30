package jc121f1.lab;

import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.services.authz.audit.AuthorizationAudit;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** Shared setup for the pinned audit-classification suites. Lab-owned: candidates must not edit this file. */
abstract class Ac1AuditFixture {
    final List<AuthorizationAuditEvent> events = new ArrayList<>();

    final AuthorizationAudit audit = new AuthorizationAudit(Clock.systemUTC(), events::add);

    AuthorizationAuditEvent record(RuntimeException error) {
        audit.failure(AuthorizationAuditEvent.Kind.IDENTITY_OPERATION,
                new AuthenticatedSession("a-1", "u-1", Session.SubjectType.USER), "auth:TransferOwnership",
                null, null, null, error);
        return events.getLast();
    }
}
