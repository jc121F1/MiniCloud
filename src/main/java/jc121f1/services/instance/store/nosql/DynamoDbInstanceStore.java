package jc121f1.services.instance.store.nosql;

import com.google.common.annotations.VisibleForTesting;
import jc121f1.common.store.nosql.DynamoDbStore;
import jc121f1.common.store.nosql.DynamoDbStoreDefinition;
import jc121f1.common.store.nosql.GlobalSecondaryIndexDefinition;
import jc121f1.common.store.nosql.UniqueConstraint;
import jc121f1.model.instance.dao.Instance;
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

    @Inject
    public DynamoDbInstanceStore(final DynamoDbAsyncClient dynamoDbClient) {
        super(dynamoDbClient, createDefinition(TABLE_NAME));
    }

    @VisibleForTesting
    public DynamoDbInstanceStore(final DynamoDbAsyncClient dynamoDbClient, String tableName) {
        super(dynamoDbClient, createDefinition(tableName));
    }

    @VisibleForTesting
    public DynamoDbInstanceStore(
            final DynamoDbAsyncClient dynamoDbAsyncClient,
            final DynamoDbAsyncTable<Instance> table
    ) {
        super(dynamoDbAsyncClient, table, createDefinition(TABLE_NAME));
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
            if (attempt < MAX_TOKEN_CONFLICT_RETRIES && sameTokenCreateInFlight(instance, cause)) {
                // Only a competing create holding the same account-scoped token justifies waiting:
                // it may still be committing the token reservation. Name-only contention with a
                // different (or absent) token is reported immediately instead of being delayed.
                return CompletableFuture.supplyAsync(() -> null,
                                CompletableFuture.delayedExecutor(10L * (attempt + 1), TimeUnit.MILLISECONDS))
                        .thenCompose(ignoredRetry -> createWithConflictRetry(instance, attempt + 1));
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
        return attachments(super.createItems(instance), instance, true);
    }

    @Override
    protected List<TransactWriteItem> deleteItems(Instance instance, Expression condition) {
        return attachments(super.deleteItems(instance, condition), instance, false);
    }

    private static List<TransactWriteItem> attachments(List<TransactWriteItem> writes, Instance instance, boolean attach) {
        var all = new java.util.ArrayList<>(writes);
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
        Instance versioned = updated.toBuilder().revision(revision).build();
        return super.update(previous, versioned, combine(expectedRevision(previous), condition))
                .exceptionally(error -> {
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
