package jc121f1.service.store.nosql;

import jc121f1.annotations.MiniCloudTest;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncTable;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

@MiniCloudTest
class DynamoDbInstanceStoreIdempotencyTest {
    private static final String TABLE_NAME = "MiniCloudInstanceStore";
    private static final String ACCOUNT = "a-alice";
    private static final String TOKEN = "retry-1";
    private static final String INSTANCE_ID = "i-token-holder";
    private static final String TOKEN_LOCK_ID = "__unique_lock__#clientToken#" + ACCOUNT + "#" + TOKEN;

    @Mock
    private DynamoDbAsyncClient client;

    @Mock
    private DynamoDbAsyncTable<Instance> table;

    private DynamoDbInstanceStore store;

    @BeforeEach
    void setUp() {
        store = new DynamoDbInstanceStore(client, table);
    }

    @Test
    void tokenCreateReservesTheNameAndAccountScopedTokenAtomically() {
        mockSuccessfulTransaction();
        Instance instance = instance(TOKEN);

        store.create(instance).join();

        TransactWriteItemsRequest request = capturedTransaction();
        Assertions.assertThat(request.transactItems()).hasSize(3);
        assertTokenItem(request.transactItems().getFirst());
        assertTokenLock(request.transactItems().get(2));
    }

    @Test
    void tokenlessCreateKeepsExactlyTheItemAndNameLock() {
        mockSuccessfulTransaction();
        Instance instance = instance(null);

        store.create(instance).join();

        TransactWriteItemsRequest request = capturedTransaction();
        Assertions.assertThat(request.transactItems()).hasSize(2);
        assertTokenItem(request.transactItems().getFirst());
        Assertions.assertThat(request.transactItems())
                .extracting(item -> item.put().item().get("id").s())
                .doesNotContain(TOKEN_LOCK_ID);
    }

    @Test
    void tokenLookupReadsTheLockAndHolderDirectlyInsteadOfScanning() {
        Instance holder = instance(TOKEN);
        Mockito.when(client.getItem(ArgumentMatchers.any(Consumer.class)))
                .thenReturn(CompletableFuture.completedFuture(GetItemResponse.builder()
                        .item(Map.of(
                                "id", AttributeValue.fromS(TOKEN_LOCK_ID),
                                "__target_id", AttributeValue.fromS(INSTANCE_ID)))
                        .build()));
        Mockito.when(table.getItem(ArgumentMatchers.any(Consumer.class)))
                .thenReturn(CompletableFuture.completedFuture(holder));

        Optional<Instance> found = store.getByClientToken(ACCOUNT, TOKEN).join();

        Assertions.assertThat(found).contains(holder);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<GetItemRequest.Builder>> lookup =
                ArgumentCaptor.forClass(Consumer.class);
        Mockito.verify(client).getItem(lookup.capture());
        GetItemRequest.Builder lookupBuilder = GetItemRequest.builder();
        lookup.getValue().accept(lookupBuilder);
        GetItemRequest lookupRequest = lookupBuilder.build();
        Assertions.assertThat(lookupRequest.consistentRead()).isTrue();
        Assertions.assertThat(lookupRequest.key()).containsEntry("id", AttributeValue.fromS(TOKEN_LOCK_ID));
        Mockito.verify(table).getItem(ArgumentMatchers.any(Consumer.class));
        Mockito.verify(table, Mockito.never()).scan(ArgumentMatchers.any(Consumer.class));
    }

    @Test
    void duplicateNameFromTheStoreBecomesAConflictInsteadOfAnInternalFailure() {
        TransactionCanceledException canceled = TransactionCanceledException.builder()
                .message("Transaction cancelled")
                .cancellationReasons(CancellationReason.builder().code("ConditionalCheckFailed").build())
                .build();
        Mockito.when(client.transactWriteItems(ArgumentMatchers.any(TransactWriteItemsRequest.class)))
                .thenReturn(CompletableFuture.failedFuture(canceled));

        Assertions.assertThatThrownBy(() -> store.create(instance(TOKEN)).join())
                .hasCauseInstanceOf(ConflictException.class);
    }

    private Instance instance(String clientToken) {
        return Instance.builder()
                .id(INSTANCE_ID)
                .name("taken-name")
                .cpu(2)
                .memory(1024)
                .clientToken(clientToken)
                .accountId(ACCOUNT)
                .state(InstanceState.STARTING)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .build();
    }

    private void mockSuccessfulTransaction() {
        Mockito.when(client.transactWriteItems(ArgumentMatchers.any(TransactWriteItemsRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    private TransactWriteItemsRequest capturedTransaction() {
        ArgumentCaptor<TransactWriteItemsRequest> captor =
                ArgumentCaptor.forClass(TransactWriteItemsRequest.class);
        Mockito.verify(client).transactWriteItems(captor.capture());
        return captor.getValue();
    }

    private void assertTokenItem(TransactWriteItem item) {
        Assertions.assertThat(item.put().tableName()).isEqualTo(TABLE_NAME);
        Assertions.assertThat(item.put().item().get("id").s()).isEqualTo(INSTANCE_ID);
    }

    private void assertTokenLock(TransactWriteItem tokenLock) {
        Assertions.assertThat(tokenLock.put()).isNotNull();
        Assertions.assertThat(tokenLock.put().item().get("id").s()).isEqualTo(TOKEN_LOCK_ID);
        Assertions.assertThat(tokenLock.put().item().get("__target_id").s()).isEqualTo(INSTANCE_ID);
        Assertions.assertThat(tokenLock.put().conditionExpression()).isEqualTo("attribute_not_exists(#id)");
    }
}
