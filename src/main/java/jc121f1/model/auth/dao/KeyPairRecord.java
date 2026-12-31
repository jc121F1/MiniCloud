package jc121f1.model.auth.dao;

import lombok.Builder;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbImmutable;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/** Only public material is retained. A changed key requires a new identifier. */
@Builder
@DynamoDbImmutable(builder = KeyPairRecord.KeyPairRecordBuilder.class)
public record KeyPairRecord(@DynamoDbPartitionKey String keyPairId, String accountId, String publicKey) {
}
