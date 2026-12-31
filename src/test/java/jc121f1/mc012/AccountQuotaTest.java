package jc121f1.mc012;

import jc121f1.dagger.ServiceModule;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.instance.quota.AccountQuota;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
class AccountQuotaTest {
    @Test
    void atomicAdmissionAtEachBoundary() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            String table = "QuotaTest" + UUID.randomUUID();
            client.createTable(t -> t.tableName(table).billingMode("PAY_PER_REQUEST")
                    .keySchema(k -> k.attributeName("id").keyType("HASH"))
                    .attributeDefinitions(a -> a.attributeName("id").attributeType("S"))).join();
            try {
                for (var quota : List.of(new AccountQuota(1, 10, 1024), new AccountQuota(10, 1, 1024),
                        new AccountQuota(10, 10, 64))) {
                    String tenant = "a-" + UUID.randomUUID();
                    var init = new AccountQuota(0, 0, 0).initialize(table, tenant);
                    var take = quota.change(table, tenant, 1, 1, 64, true);
                    var free = quota.change(table, tenant, 1, 1, 64, false);
                    client.transactWriteItems(r -> r.transactItems(init)).join();
                    var a = client.transactWriteItems(r -> r.transactItems(take)).handle((response, e) -> e == null);
                    var b = client.transactWriteItems(r -> r.transactItems(take)).handle((response, e) -> e == null);
                    assertThat(a.join()).isNotEqualTo(b.join());
                    var row = client.getItem(r -> r.tableName(table).consistentRead(true).key(take.update().key())).join();
                    assertThat(AccountQuota.usage(row.item())).isEqualTo(new AccountQuota(1, 1, 64));
                    assertThatThrownBy(() -> client.transactWriteItems(r -> r.transactItems(take)).join())
                            .hasRootCauseInstanceOf(TransactionCanceledException.class);
                    client.transactWriteItems(r -> r.transactItems(free)).join();
                    assertThatThrownBy(() -> client.transactWriteItems(r -> r.transactItems(free)).join())
                            .hasRootCauseInstanceOf(TransactionCanceledException.class);
                    client.transactWriteItems(r -> r.transactItems(take)).join();
                }
            } finally {
                client.deleteTable(r -> r.tableName(table)).join();
            }
        }
    }
}
