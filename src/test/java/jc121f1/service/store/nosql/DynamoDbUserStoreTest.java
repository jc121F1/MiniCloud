package jc121f1.service.store.nosql;

import jc121f1.annotations.MiniCloudTest;
import jc121f1.model.auth.dao.User;
import jc121f1.services.auth.store.nosql.DynamoDbUserStore;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import software.amazon.awssdk.core.async.SdkPublisher;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncTable;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;

import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

@MiniCloudTest
class DynamoDbUserStoreTest {
    @Mock
    private DynamoDbAsyncClient client;
    @Mock
    private DynamoDbAsyncTable<User> table;
    @Mock
    private DynamoDbAsyncIndex<User> index;

    @Test
    void absentEmailAfterRestoreReturnsNoUser() {
        Mockito.when(table.index("UserEmailIndex")).thenReturn(index);
        Mockito.when(index.query(Mockito.<Consumer<QueryEnhancedRequest.Builder>>any()))
                .thenReturn(SdkPublisher.fromIterable(List.of(Page.create(List.of()))));
        var store = new DynamoDbUserStore(client, table);
        Assertions.assertNull(store.findByEmail("after@example.invalid").join());
    }

    @Test
    void failedIndexReadIsNotAnAbsentEmail() {
        Mockito.when(table.index("UserEmailIndex")).thenReturn(index);
        var failure = new IllegalStateException("unavailable");
        Mockito.when(index.query(Mockito.<Consumer<QueryEnhancedRequest.Builder>>any()))
                .thenReturn(subscriber -> subscriber.onError(failure));
        var store = new DynamoDbUserStore(client, table);
        var error = Assertions.assertThrows(CompletionException.class,
                () -> store.findByEmail("after@example.invalid").join());
        Assertions.assertSame(failure, error.getCause());
    }
}
