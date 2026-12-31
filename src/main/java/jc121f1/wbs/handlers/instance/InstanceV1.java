package jc121f1.wbs.handlers.instance;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.javalin.openapi.OpenApiRequired;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;

import java.util.List;
import java.util.Map;

/** Public instance fields shared by all v1 responses. */
public record InstanceV1(@OpenApiRequired String name,
                         @OpenApiRequired int cpu,
                         @OpenApiRequired int memory,
                         @OpenApiRequired String image,
                         String imageDigest,
                         String command,
                         List<String> args,
                         Map<String, String> env,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String instanceType,
                         @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> tags,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String volumeId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String mountPath,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String networkId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String keyPairId,
                         Integer containerPort,
                         Integer hostPort,
                         Integer assignedHostPort,
                         String hostAddress,
                         String readiness,
                         String readinessReason,
                         @OpenApiRequired String id,
                         @OpenApiRequired InstanceState state) {
    public InstanceV1 {
        args = List.copyOf(args);
        tags = tags == null ? Map.of() : Map.copyOf(tags);
        env = Map.copyOf(env);
    }

    static InstanceV1 from(Instance instance) {
        return new InstanceV1(instance.name(), instance.cpu(), instance.memory(),
                instance.image(), instance.imageDigest(), instance.command(), instance.args(), instance.env(),
                instance.instanceType(), instance.tags(),
                instance.volumeId(), instance.mountPath(), instance.networkId(), instance.keyPairId(),
                instance.containerPort(), instance.hostPort(), instance.assignedHostPort(), instance.hostAddress(),
                instance.readiness(), instance.readinessReason(), instance.id(), instance.state());
    }
}
