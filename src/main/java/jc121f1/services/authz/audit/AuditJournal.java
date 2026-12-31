package jc121f1.services.authz.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.authorization.PolicyAction;
import jc121f1.services.authz.authorization.PolicyResourceType;
import jc121f1.services.instance.exceptions.ValidationException;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;

/** One partition per caller account. No mutation API. DynamoDB TTL is asynchronous. */
@Singleton
public final class AuditJournal implements AuthorizationAuditSink {
    private static final String TABLE = "MiniCloudAudit";
    private final ObjectMapper json = new ObjectMapper();
    private final DynamoDbAsyncClient db;
    private final Clock clock;
    private final LoggingAuthorizationAuditSink log;
    private final int days;
    private volatile boolean initialized;

    @Inject
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public AuditJournal(DynamoDbAsyncClient db, Clock clock, LoggingAuthorizationAuditSink log) {
        this.db = db;
        this.clock = clock;
        this.log = log;
        days = Integer.parseInt(System.getProperty("minicloud.audit.retention-days", "30"));
        if (days < 1 || days > 3650) {
            throw new IllegalArgumentException("Audit retention must be 1 to 3650 days");
        }
    }

    private synchronized void initialize() {
        if (initialized) {
            return;
        }
        try {
            db.createTable(t -> t.tableName(TABLE).billingMode("PAY_PER_REQUEST")
                    .attributeDefinitions(a -> a.attributeName("tenant").attributeType("S"),
                            a -> a.attributeName("stamp").attributeType("S"))
                    .keySchema(k -> k.attributeName("tenant").keyType("HASH"),
                            k -> k.attributeName("stamp").keyType("RANGE"))).join();
        } catch (CompletionException failure) {
            if (!(failure.getCause() instanceof ResourceInUseException)) {
                throw failure;
            }
        }
        var ttl = db.describeTimeToLive(t -> t.tableName(TABLE)).join().timeToLiveDescription();
        if ("DISABLED".equals(ttl.timeToLiveStatusAsString())) {
            db.updateTimeToLive(t -> t.tableName(TABLE)
                    .timeToLiveSpecification(s -> s.attributeName("expires").enabled(true))).join();
        } else if (!"expires".equals(ttl.attributeName()) || "DISABLING".equals(ttl.timeToLiveStatusAsString())) {
            throw new IllegalStateException("Audit table expiry configuration mismatch");
        }
        initialized = true;
    }

    private static String stamp(Instant instant) {
        return new java.time.format.DateTimeFormatterBuilder().appendInstant(9).toFormatter().format(instant);
    }

    private static AuthorizationAuditEvent visible(AuthorizationAuditEvent event) {
        if (event.caller() == null) {
            return event;
        }
        String account = event.caller().accountId();
        if ((event.resource() == null || account.equals(event.resource().accountId()))
                && (event.attachmentTarget() == null || account.equals(event.attachmentTarget().accountId()))) {
            return event;
        }
        return new AuthorizationAuditEvent(event.occurredAt(), event.kind(), event.caller(), event.action(),
                null, null, null, event.outcome(), event.reason(), List.of());
    }

    @Override
    public void record(AuthorizationAuditEvent event) {
        event = visible(event);
        log.record(event);
        if (event.caller() == null) {
            return;
        }
        initialize();
        Instant time = Instant.parse(event.occurredAt());
        try {
            var row = Map.of("tenant", AttributeValue.fromS(event.caller().accountId()),
                    "stamp", AttributeValue.fromS(stamp(time) + "#" + UUID.randomUUID()),
                    "expires", AttributeValue.fromN(Long.toString(time.getEpochSecond() + days * 86400L)),
                    "event", AttributeValue.fromS(json.writeValueAsString(event)));
            db.putItem(p -> p.tableName(TABLE).item(row).conditionExpression("attribute_not_exists(tenant)")).join();
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Cannot encode audit event");
        }
    }

    public List<AuthorizationAuditEvent> query(AuthorizationService authorization, AuthenticatedSession caller,
                                                String from, String through) {
        String account = caller.accountId();
        var action = PolicyAction.READ_AUDIT;
        authorization.authorize(caller, action, ResourceReference.of(action.service(), account,
                PolicyResourceType.ACCOUNT, account));
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(days * 86400L);
        Instant start;
        Instant end;
        try {
            start = from == null ? cutoff : Instant.parse(from);
            end = through == null ? now : Instant.parse(through);
        } catch (DateTimeParseException invalid) {
            throw new ValidationException("Use UTC timestamps");
        }
        if (start.isBefore(cutoff)) {
            start = cutoff;
        }
        if (end.isBefore(start)) {
            return List.of();
        }
        initialize();
        var values = Map.of(":t", AttributeValue.fromS(account), ":a", AttributeValue.fromS(stamp(start)),
                ":b", AttributeValue.fromS(stamp(end) + "~"), ":now", AttributeValue.fromN(Long.toString(now.getEpochSecond())));
        return db.query(q -> q.tableName(TABLE).consistentRead(true).limit(100).scanIndexForward(false)
                        .keyConditionExpression("tenant = :t AND #s BETWEEN :a AND :b")
                        .filterExpression("#expiry > :now").expressionAttributeNames(Map.of("#s", "stamp", "#expiry", "expires"))
                        .expressionAttributeValues(values)).join().items().stream()
                .map(row -> decode(row.get("event").s())).toList();
    }

    private AuthorizationAuditEvent decode(String encoded) {
        try {
            return visible(json.readValue(encoded, AuthorizationAuditEvent.class));
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid audit record");
        }
    }
}
