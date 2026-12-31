package jc121f1.services.auth.store.nosql;

import jc121f1.common.store.nosql.DynamoDbStore;
import jc121f1.common.store.nosql.DynamoDbStoreDefinition;
import jc121f1.model.auth.dao.KeyPairRecord;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.util.List;

@Singleton
public final class DynamoDbKeyPairStore extends DynamoDbStore<KeyPairRecord> {
    @Inject
    public DynamoDbKeyPairStore(DynamoDbAsyncClient client) {
        super(client, new DynamoDbStoreDefinition<>("MiniCloudKeyPairStore",
                TableSchema.fromImmutableClass(KeyPairRecord.class), KeyPairRecord::keyPairId,
                List.of(), List.of()));
    }
}
