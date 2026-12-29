package jc121f1.wbs.handlers.instance;

import io.javalin.openapi.OpenApiRequired;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;

/** Public instance fields shared by all v1 responses. */
public record InstanceV1(@OpenApiRequired String name,
                         @OpenApiRequired int cpu,
                         @OpenApiRequired int memory,
                         @OpenApiRequired String image,
                         String imageDigest,
                         @OpenApiRequired String id,
                         @OpenApiRequired InstanceState state) {
    static InstanceV1 from(Instance instance) {
        return new InstanceV1(instance.name(), instance.cpu(), instance.memory(),
                instance.image(), instance.imageDigest(), instance.id(), instance.state());
    }
}
