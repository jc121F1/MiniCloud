package jc121f1.model.instance.dao;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import io.javalin.openapi.OpenApiIgnore;
import io.javalin.openapi.OpenApiRequired;
import jc121f1.model.TruncatedInstantDeserializer;
import jc121f1.model.TruncatedInstantSerializer;
import jc121f1.model.instance.InstanceState;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbIgnore;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbImmutable;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Builder(toBuilder = true)
@JsonDeserialize(builder = Instance.InstanceBuilder.class)
@DynamoDbImmutable(builder = Instance.InstanceBuilder.class)
public record Instance(@OpenApiRequired String name,
                       @OpenApiRequired int cpu,
                       @OpenApiRequired int memory,
                       @OpenApiRequired String image,
                       String imageDigest,
                       String command,
                       List<String> args,
                       Map<String, String> env,
                       String volumeId,
                       String mountPath,
                       String networkId,
                       String keyPairId,
                       @JsonIgnore @OpenApiIgnore String launchPublicKey,
                       String instanceType,
                       Map<String, String> tags,
                       Integer containerPort,
                       Integer hostPort,
                       Integer assignedHostPort,
                       String hostAddress,
                       @DynamoDbIgnore String readiness,
                       @DynamoDbIgnore String readinessReason,
                       @JsonIgnore @OpenApiIgnore Boolean stopRequested,
                       @JsonIgnore @OpenApiIgnore Boolean quotaIdle,
                       @JsonIgnore @OpenApiIgnore Boolean imageExplicit,
                       @JsonIgnore @OpenApiIgnore String clientToken,
                       @OpenApiRequired String id,
                       @JsonIgnore @OpenApiIgnore String accountId,
                       @JsonIgnore @OpenApiIgnore Long revision,
                       @EqualsAndHashCode.Exclude @OpenApiRequired InstanceState state,
                       @JsonIgnore
                       @OpenApiRequired
                       @EqualsAndHashCode.Exclude
                       @JsonSerialize(using = TruncatedInstantSerializer.class)
                       @JsonDeserialize(using = TruncatedInstantDeserializer.class)
                       Instant createdAt) {
    public static final String LEGACY_IMAGE = "jc121f1/alpine";

    public Instance {
        if (readiness == null || readinessReason == null) {
            readiness = "UNKNOWN";
            readinessReason = "OBSERVATION_UNAVAILABLE";
        }
        if (hostAddress != null && (assignedHostPort == null || !"127.0.0.1".equals(hostAddress))) {
            throw new IllegalArgumentException("Only loopback port mappings are supported");
        }
        if (assignedHostPort != null) {
            hostAddress = "127.0.0.1";
        }
        args = args == null ? List.of() : List.copyOf(args);
        tags = tags == null ? Map.of() : Map.copyOf(tags);
        env = env == null ? Map.of() : Map.copyOf(env);
        // Rows written before image selection always used this image, independent of today's default.
        if (image == null) {
            image = LEGACY_IMAGE;
        }
    }

    @DynamoDbIgnore
    @OpenApiIgnore
    public long memoryInBytes() {
        return (long) memory * 1024 * 1024;
    }

    @JsonPOJOBuilder(withPrefix = "")
    public static class InstanceBuilder {

        @DynamoDbIgnore
        public InstanceBuilder readiness(String readiness) {
            this.readiness = readiness;
            return this;
        }

        @DynamoDbIgnore
        public InstanceBuilder readinessReason(String readinessReason) {
            this.readinessReason = readinessReason;
            return this;
        }

        @DynamoDbPartitionKey
        public InstanceBuilder id(String id) {
            this.id = id;
            return this;
        }

        @JsonIgnore
        @OpenApiIgnore
        public InstanceBuilder accountId(String accountId) {
            this.accountId = accountId;
            return this;
        }

        @JsonIgnore
        @OpenApiIgnore
        public InstanceBuilder revision(Long revision) {
            this.revision = revision;
            return this;
        }

        @DynamoDbSecondaryPartitionKey(indexNames = "InstanceNameIndex")
        @OpenApiIgnore
        public InstanceBuilder name(String name) {
            this.name = name;
            return this;
        }
    }

    @DynamoDbIgnore
    @OpenApiIgnore
    public Instance copyOf() {
        return this.toBuilder().build();
    }
}
