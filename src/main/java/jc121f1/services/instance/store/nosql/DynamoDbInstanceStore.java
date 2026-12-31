package jc121f1.services.instance.store.nosql;

import com.google.common.annotations.VisibleForTesting;
import jc121f1.common.store.nosql.DynamoDbStore;
import jc121f1.common.store.nosql.DynamoDbStoreDefinition;
import jc121f1.common.store.nosql.GlobalSecondaryIndexDefinition;
import jc121f1.common.store.nosql.UniqueConstraint;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.quota.AccountQuota;
import jc121f1.services.instance.quota.QuotaExceededException;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.services.instance.exceptions.ConflictException;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.util.List;
import jc121f1.services.volume.AttachmentCatalog;
import java.util.Optional;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

@Slf4j
@Singleton
public final class DynamoDbInstanceStore extends DynamoDbStore<Instance> implements InstanceStore {

    public static final String INSTANCE_GSI = "InstanceNameIndex";
    private static final String TABLE_NAME = "MiniCloudInstanceStore";
    private static final String CLIENT_TOKEN_CONSTRAINT = "clientToken";
    private static final String TRANSACTION_CONFLICT = "TransactionConflict";
    private static final int MAX_TOKEN_CONFLICT_RETRIES = 20;

    private static final AccountQuota EMPTY = new AccountQuota(0, 0, 0);
    private final AccountQuota limits;

    public record Quotas(AccountQuota limits, AccountQuota usage) { }

    @Inject
    public DynamoDbInstanceStore(final DynamoDbAsyncClient dynamoDbClient) {
        this(dynamoDbClient, TABLE_NAME, new AccountQuota(8, 8, 8192));
    }

    @VisibleForTesting
    public DynamoDbInstanceStore(final DynamoDbAsyncClient dynamoDbClient, String tableName) {
        this(dynamoDbClient, tableName, null);
    }

    @VisibleForTesting
    public DynamoDbInstanceStore(DynamoDbAsyncClient client, String tableName, AccountQuota limits) {
        super(client, createDefinition(tableName));
        this.limits = limits;
    }

    @VisibleForTesting
    public DynamoDbInstanceStore(
            final DynamoDbAsyncClient dynamoDbAsyncClient,
            final DynamoDbAsyncTable<Instance> table
    ) {
        super(dynamoDbAsyncClient, table, createDefinition(TABLE_NAME));
        limits = null;
    }

    @Override
    public CompletableFuture<Void> initialize() {
        if (limits == null) {
            return super.initialize();
        }
        // Single-host upgrade, before recovery and before the HTTP listener opens.
        return super.initialize().thenCompose(ignored -> list()).thenCompose(rows -> {
            Map<String, AccountQuota> inventory = new java.util.HashMap<>();
            for (var row : rows) {
                inventory.put(row.accountId(), inventory.getOrDefault(row.accountId(), EMPTY).add(row));
            }
            CompletableFuture<Void> result = CompletableFuture.completedFuture(null);
            for (var entry : inventory.entrySet()) {
                var seed = entry.getValue().initialize(table.tableName(), entry.getKey()).put();
                result = result.thenCompose(ignored -> dynamoDbAsyncClient.putItem(r -> r.tableName(seed.tableName())
                        .item(seed.item()).conditionExpression(seed.conditionExpression())).handle((response, failure) -> {
                            if (failure != null && !(unwrap(failure) instanceof
                                    software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException)) {
                                throw new CompletionException(failure);
                            }
                            return null;
                        }));
            }
            return result;
        });
    }

    public Quotas quotas(String account) {
        var row = dynamoDbAsyncClient.getItem(r -> r.tableName(table.tableName())
                .key(AccountQuota.key(account)).consistentRead(true)).join();
        return new Quotas(limits, row.hasItem() ? AccountQuota.usage(row.item()) : EMPTY);
    }

    private List<TransactWriteItem> charge(List<TransactWriteItem> items, Instance row, int count, boolean reserve) {
        if (limits == null) {
            return items;
        }
        var all = new java.util.ArrayList<>(items);
        boolean active = AccountQuota.active(row);
        all.add(limits.change(table.tableName(), row.accountId(), count, active ? row.cpu() : 0,
                active ? row.memory() : 0, reserve));
        return List.copyOf(all);
    }

    @Override
    protected List<TransactWriteItem> updateItems(Instance previous, Instance updated, Expression condition) {
        var items = super.updateItems(previous, updated, condition);
        if (AccountQuota.active(previous) == AccountQuota.active(updated)) {
            return items;
        }
        boolean reserve = AccountQuota.active(updated);
        return charge(items, reserve ? updated : previous, 0, reserve);
    }

    private boolean lastReason(Throwable error, String code) {
        return limits != null && unwrap(error) instanceof TransactionCanceledException canceled
                && !canceled.cancellationReasons().isEmpty()
                && code.equals(canceled.cancellationReasons().getLast().code());
    }

    private static DynamoDbStoreDefinition<Instance> createDefinition(String tableName) {
        return new DynamoDbStoreDefinition<>(
                tableName,
                TableSchema.fromImmutableClass(Instance.class),
                Instance::id,
                List.of(new UniqueConstraint<>("name", Instance::name),
                        new UniqueConstraint<>(CLIENT_TOKEN_CONSTRAINT,
                                DynamoDbInstanceStore::clientTokenKey),
                        new UniqueConstraint<>("hostPort", row -> row.assignedHostPort() == null
                                ? null : row.assignedHostPort().toString())),
                List.of(new GlobalSecondaryIndexDefinition(INSTANCE_GSI, ProjectionType.ALL))
        );
    }

    private static String clientTokenKey(Instance instance) {
        return instance.clientToken() == null
                ? null
                : instance.accountId() + "#" + instance.clientToken();
    }

    @Override
    public CompletableFuture<Instance> create(Instance instance) {
        return createWithConflictRetry(instance, 0);
    }

    private CompletableFuture<Instance> createWithConflictRetry(Instance instance, int attempt) {
        return super.create(instance).handle((ignored, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(instance);
            }
            Throwable cause = unwrap(error);
            if (attempt < MAX_TOKEN_CONFLICT_RETRIES && (sameTokenCreateInFlight(instance, cause)
                    || lastReason(cause, TRANSACTION_CONFLICT))) {
                // Retry a competing token or a concurrent write to the shared account counter.
                return CompletableFuture.supplyAsync(() -> null,
                                CompletableFuture.delayedExecutor(10L * (attempt + 1), TimeUnit.MILLISECONDS))
                        .thenCompose(ignoredRetry -> createWithConflictRetry(instance, attempt + 1));
            }
            if (lastReason(error, "ConditionalCheckFailed")) {
                throw new QuotaExceededException();
            }
            throw mutationFailure(error);
        }).thenCompose(future -> future);
    }

    /**
     * DynamoDB reports cancellation reasons in transaction-item order, so a conflict on the
     * token-lock item is the only signal that another create is racing for this exact
     * account + clientToken. A conflict limited to the name lock belongs to a different token.
     */
    private boolean sameTokenCreateInFlight(Instance instance, Throwable cause) {
        if (instance.clientToken() == null || !(cause instanceof TransactionCanceledException canceled)) {
            return false;
        }
        List<CancellationReason> reasons = canceled.cancellationReasons();
        if (reasons == null) {
            return false;
        }
        int tokenLockIndex = tokenLockIndex(instance);
        return tokenLockIndex >= 0
                && tokenLockIndex < reasons.size()
                && reasons.get(tokenLockIndex) != null
                && TRANSACTION_CONFLICT.equals(reasons.get(tokenLockIndex).code());
    }

    @Override
    protected List<TransactWriteItem> createItems(Instance instance) {
        return charge(attachments(super.createItems(instance), instance, true), instance, 1, true);
    }

    @Override
    protected List<TransactWriteItem> deleteItems(Instance instance, Expression condition) {
        return charge(attachments(super.deleteItems(instance, condition), instance, false), instance, 1, false);
    }

    private static List<TransactWriteItem> attachments(List<TransactWriteItem> writes, Instance instance, boolean attach) {
        var all = new java.util.ArrayList<>(writes);
        if (AttachmentCatalog.custom(instance.image())) {
            all.add(AttachmentCatalog.change(instance.accountId(), AttachmentCatalog.Kind.IMAGE,
                    AttachmentCatalog.imageId(instance.image()), attach));
        }
        if (instance.volumeId() != null) {
            all.add(AttachmentCatalog.change(instance.accountId(), AttachmentCatalog.Kind.VOLUME, instance.volumeId(), attach));
        }
        if (instance.networkId() != null) {
            all.add(AttachmentCatalog.change(instance.accountId(), AttachmentCatalog.Kind.NETWORK, instance.networkId(), attach));
        }
        return List.copyOf(all);
    }

    private int tokenLockIndex(Instance instance) {
        String tokenKey = clientTokenKey(instance);
        if (tokenKey == null) {
            return -1;
        }
        String tokenLockId = uniqueLockId(CLIENT_TOKEN_CONSTRAINT, tokenKey);
        List<TransactWriteItem> items = createItems(instance);
        for (int index = 0; index < items.size(); index++) {
            Put put = items.get(index).put();
            if (put != null && put.item().values().stream()
                    .anyMatch(value -> tokenLockId.equals(value.s()))) {
                return index;
            }
        }
        return -1;
    }

    @Override
    public CompletableFuture<Instance> update(Instance previous, Instance updated, Expression condition) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(updated, "updated");
        if (!Objects.equals(previous.accountId(), updated.accountId())) {
            throw new IllegalArgumentException("Instance ownership cannot change");
        }
        if (!Objects.equals(previous.image(), updated.image())
                || !Objects.equals(previous.imageExplicit(), updated.imageExplicit())
                || !Objects.equals(previous.imageDigest(), updated.imageDigest())) {
            throw new IllegalArgumentException("Instance image cannot change");
        }
        if (!Objects.equals(previous.volumeId(), updated.volumeId())
                || !Objects.equals(previous.mountPath(), updated.mountPath())
                || !Objects.equals(previous.networkId(), updated.networkId())
                || !Objects.equals(previous.keyPairId(), updated.keyPairId())
                || !Objects.equals(previous.launchPublicKey(), updated.launchPublicKey())
                || !Objects.equals(previous.command(), updated.command())
                || !previous.args().equals(updated.args()) || !previous.env().equals(updated.env())
                || !Objects.equals(previous.containerPort(), updated.containerPort())
                || !Objects.equals(previous.hostPort(), updated.hostPort())
                || !Objects.equals(previous.assignedHostPort(), updated.assignedHostPort())
                || !Objects.equals(previous.instanceType(), updated.instanceType())
                || !previous.tags().equals(updated.tags())
                || previous.cpu() != updated.cpu() || previous.memory() != updated.memory()) {
            throw new IllegalArgumentException("Instance launch configuration cannot change");
        }
        long revision = previous.revision() == null ? 1 : Math.incrementExact(previous.revision());
        // Deletion and reconciliation of an already idle workload must never charge it again.
        boolean idle = limits != null && switch (updated.state()) {
            case STOPPED -> true;
            case STARTING, RUNNING -> false;
            default -> !AccountQuota.active(previous);
        };
        Instance versioned = updated.toBuilder().revision(revision).quotaIdle(idle ? true : null).build();
        return super.update(previous, versioned, combine(expectedRevision(previous), condition))
                .exceptionally(error -> {
                    if (!AccountQuota.active(previous) && AccountQuota.active(versioned)
                            && lastReason(error, "ConditionalCheckFailed")) {
                        throw new QuotaExceededException();
                    }
                    throw mutationFailure(error);
                });
    }

    @Override
    public CompletableFuture<Void> delete(Instance instance, Expression condition) {
        return super.delete(instance, combine(expectedRevision(instance), condition))
                .exceptionally(error -> {
                    throw mutationFailure(error);
                });
    }

    private Expression expectedRevision(Instance instance) {
        Expression.Builder expression = Expression.builder()
                .expressionNames(Map.of("#revision", "revision", "#instanceId", "id"));
        if (instance.revision() == null) {
            return expression.expression("attribute_exists(#instanceId) AND attribute_not_exists(#revision)").build();
        }
        return expression.expression("attribute_exists(#instanceId) AND #revision = :revision")
                .expressionValues(Map.of(":revision", AttributeValue.fromN(instance.revision().toString())))
                .build();
    }

    private RuntimeException mutationFailure(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof TransactionCanceledException canceled && canceled.cancellationReasons() != null
                && canceled.cancellationReasons().stream().anyMatch(reason -> reason != null
                && ("ConditionalCheckFailed".equals(reason.code())
                || "TransactionConflict".equals(reason.code())))) {
            return new ConflictException("Instance changed concurrently or name is already in use");
        }
        return cause instanceof RuntimeException runtime ? runtime : new CompletionException(cause);
    }

    @Override
    public CompletableFuture<Optional<Instance>> getByName(String name) {
        // Leverage the new generic query method
        return queryByIndex(INSTANCE_GSI, name)
                .thenApply(instances -> {
                    if (instances.size() > 1) {
                        throw new IllegalStateException("More than one instance returned from get by name!");
                    }
                    return instances.stream().findFirst();
                });
    }

    @Override
    public CompletableFuture<Optional<Instance>> getByClientToken(String accountId, String clientToken) {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(clientToken, "clientToken");
        return findByUniqueConstraint(CLIENT_TOKEN_CONSTRAINT, accountId + "#" + clientToken)
                .thenApply(instance -> instance.filter(holder ->
                        Objects.equals(accountId, holder.accountId())
                                && Objects.equals(clientToken, holder.clientToken())));
    }
}
