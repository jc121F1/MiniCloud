package jc121f1.mc017;

import jc121f1.dagger.ServiceModule;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.AuthorizationDecision;
import jc121f1.model.authz.ResourceReference;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.audit.AuditJournal;
import jc121f1.services.authz.audit.AuthorizationAudit;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.authz.audit.LoggingAuthorizationAuditSink;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
class AuditJournalTest {
    @Test
    void partitionsFiltersAndPreservesSameInstantDecisions() {
        try (var resources = new RuntimeResources()) {
            var clock = Clock.fixed(Instant.now(), ZoneOffset.UTC);
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            var journal = new AuditJournal(client, clock,
                    new LoggingAuthorizationAuditSink());
            var audit = new AuthorizationAudit(clock, journal);
            var caller = new AuthenticatedSession("a-" + UUID.randomUUID(), "u-1", Session.SubjectType.USER);
            var target = new ResourceReference("instance", caller.accountId(), "instance", "i-1");
            var guard = Mockito.mock(AuthorizationService.class);
            for (var outcome : AuthorizationDecision.Outcome.values()) {
                audit.decision(caller, "instance:Describe", target, new AuthorizationDecision(outcome,
                        AuthorizationDecision.Reason.NO_MATCHING_ALLOW, List.of()));
            }
            assertThat(journal.query(guard, caller, null, null)).extracting(AuthorizationAuditEvent::outcome)
                    .containsExactlyInAnyOrder(AuthorizationAuditEvent.Outcome.ALLOW, AuthorizationAuditEvent.Outcome.DENY);
            assertThat(journal.query(guard, caller, null, clock.instant().minusSeconds(1).toString())).isEmpty();
            assertThat(journal.query(guard, new AuthenticatedSession("a-" + UUID.randomUUID(), "u-2",
                    Session.SubjectType.USER), null, null)).isEmpty();
            audit.decision(caller, "instance:Describe", new ResourceReference("instance", "a-foreign", "instance", "i-secret"),
                    new AuthorizationDecision(AuthorizationDecision.Outcome.DENY,
                            AuthorizationDecision.Reason.CROSS_ACCOUNT, List.of()));
            var reopened = new AuditJournal(client, clock, new LoggingAuthorizationAuditSink());
            assertThat(reopened.query(guard, caller, null, null)).filteredOn(e -> e.reason().equals("CROSS_ACCOUNT"))
                    .singleElement().satisfies(e -> assertThat(e.resource()).isNull());
            var denied = Mockito.mock(AuthorizationService.class, invocation -> {
                throw new AuthorizationDeniedException();
            });
            assertThatThrownBy(() -> journal.query(denied, caller, null, null))
                    .isInstanceOf(AuthorizationDeniedException.class);
        }
    }
}
