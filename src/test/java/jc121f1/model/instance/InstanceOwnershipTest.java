package jc121f1.model.instance;

import com.fasterxml.jackson.databind.ObjectMapper;
import jc121f1.model.instance.dao.Instance;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

class InstanceOwnershipTest {
    @Test
    void stopIntentIsInternalAndReadinessIsResponseOnly() throws Exception {
        var instance = Instance.builder().id("i-1").state(InstanceState.STOPPED).stopRequested(true)
                .readiness("NOT_READY").readinessReason("STOPPED").build();
        var schema = TableSchema.fromImmutableClass(Instance.class);
        var row = schema.itemToMap(instance, true);
        Assertions.assertThat(row).doesNotContainKeys("readiness", "readinessReason");
        Assertions.assertThat(schema.mapToItem(row).stopRequested()).isTrue();
        Assertions.assertThat(new ObjectMapper().writeValueAsString(instance))
                .contains("readiness", "readinessReason").doesNotContain("stopRequested");
    }

    @Test
    void ownerIsPersistedAndSurvivesStateCopies() {
        Instance instance = Instance.builder()
                .id("i-123")
                .name("example")
                .accountId("a-123")
                .revision(7L)
                .state(InstanceState.STARTING)
                .build();

        TableSchema<Instance> schema = TableSchema.fromImmutableClass(Instance.class);
        Instance restored = schema.mapToItem(schema.itemToMap(instance, true));

        Assertions.assertThat(restored.accountId()).isEqualTo("a-123");
        Assertions.assertThat(restored.revision()).isEqualTo(7L);
        Assertions.assertThat(restored.toBuilder().state(InstanceState.RUNNING).build().accountId())
                .isEqualTo("a-123");
    }

    @Test
    void launchSettingsSurviveDynamoAndLegacyRowsKeepImageDefaults() {
        var schema = TableSchema.fromImmutableClass(Instance.class);
        var instance = Instance.builder().id("i-launch").command("/app")
                .args(java.util.List.of("second", "first", ""))
                .env(java.util.Map.of("MODE", "test", "LABEL", "two words")).build();
        var row = new java.util.HashMap<>(schema.itemToMap(instance, true));
        Assertions.assertThat(schema.mapToItem(row)).isEqualTo(instance);
        row.remove("command");
        row.remove("args");
        row.remove("env");
        Instance old = schema.mapToItem(row);
        Assertions.assertThat(old.command()).isNull();
        Assertions.assertThat(old.args()).isEmpty();
        Assertions.assertThat(old.env()).isEmpty();
    }

    @Test
    void imagePinSurvivesStorageAndOldRowsKeepHistoricalImage() {
        TableSchema<Instance> schema = TableSchema.fromImmutableClass(Instance.class);
        Instance instance = Instance.builder().id("i-123").image("app:v1").imageExplicit(true)
                .imageDigest("sha256:" + "b".repeat(64)).build();
        var row = new java.util.HashMap<>(schema.itemToMap(instance, true));
        Instance restored = schema.mapToItem(row).toBuilder().state(InstanceState.RUNNING).build();
        Assertions.assertThat(restored.imageDigest()).isEqualTo(instance.imageDigest());
        Assertions.assertThat(restored.image()).isEqualTo("app:v1");
        Assertions.assertThat(restored.imageExplicit()).isTrue();

        row.remove("image");
        row.remove("imageDigest");
        row.remove("imageExplicit");
        Instance legacy = schema.mapToItem(row);
        Assertions.assertThat(legacy.image()).isEqualTo("jc121f1/alpine");
        Assertions.assertThat(legacy.imageDigest()).isNull();
        Assertions.assertThat(legacy.imageExplicit()).isNull();
    }

    @Test
    void clientJsonCannotSupplyOrReadOwner() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Instance instance = mapper.readValue("""
                {"id":"i-123","name":"example","accountId":"a-spoofed","revision":999,"state":"RUNNING"}
                """, Instance.class);

        Assertions.assertThat(instance.accountId()).isNull();
        Assertions.assertThat(instance.revision()).isNull();
        Assertions.assertThat(mapper.writeValueAsString(
                instance.toBuilder().accountId("a-123").revision(7L).build()))
                .doesNotContain("accountId", "a-123", "revision");
    }
}
