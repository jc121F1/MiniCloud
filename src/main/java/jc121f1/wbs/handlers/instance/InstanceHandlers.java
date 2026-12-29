package jc121f1.wbs.handlers.instance;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.javalin.http.Context;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiRequestBody;
import io.javalin.openapi.OpenApiResponse;
import jc121f1.model.auth.AuthContext;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.model.instance.api.request.DeleteInstanceRequest;
import jc121f1.model.instance.api.request.GetInstanceRequest;
import jc121f1.model.instance.api.request.ListInstanceRequest;
import jc121f1.model.instance.api.request.StartInstanceRequest;
import jc121f1.model.instance.api.request.StopInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.InstanceService;
import org.jetbrains.annotations.NotNull;

import javax.inject.Inject;
import java.util.List;

/** HTTP endpoints owned by the instance service. Business rules remain in InstanceService. */
public final class InstanceHandlers {
    private final InstanceService service;

    @Inject
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "InstanceService is an intentionally shared dependency.")
    public InstanceHandlers(InstanceService service) {
        this.service = service;
    }

    @OpenApi(summary = "Create instance", operationId = "createInstance", path = "/instances",
            methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = CreateInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance.class)))
    public void create(@NotNull Context ctx) {
        ctx.json(service.create(AuthContext.require(ctx), ctx.bodyAsClass(CreateInstanceRequest.class)));
    }

    @OpenApi(summary = "Describe specified instance", operationId = "describeInstance",
            path = "/instances/describe", methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = GetInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance.class)))
    public void get(@NotNull Context ctx) {
        ctx.json(service.get(AuthContext.require(ctx), ctx.bodyAsClass(GetInstanceRequest.class)));
    }

    @OpenApi(summary = "List all instances", operationId = "listInstances", path = "/instances",
            methods = HttpMethod.GET, tags = {"Instance"},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance[].class)))
    public void list(@NotNull Context ctx) {
        List<Instance> instances = service.list(AuthContext.require(ctx), new ListInstanceRequest());
        ctx.json(instances);
    }

    @OpenApi(summary = "Delete specified instance", operationId = "deleteInstance",
            path = "/instances/delete", methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = DeleteInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance.class)))
    public void delete(@NotNull Context ctx) {
        ctx.json(service.delete(AuthContext.require(ctx), ctx.bodyAsClass(DeleteInstanceRequest.class)));
    }

    @OpenApi(summary = "Start specified instance", operationId = "startInstance", path = "/instances/start",
            methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = StartInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance.class)))
    public void start(@NotNull Context ctx) {
        ctx.json(service.start(AuthContext.require(ctx), ctx.bodyAsClass(StartInstanceRequest.class)));
    }

    @OpenApi(summary = "Stop specified instance", operationId = "stopInstance", path = "/instances/stop",
            methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = StopInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Instance.class)))
    public void stop(@NotNull Context ctx) {
        ctx.json(service.stop(AuthContext.require(ctx), ctx.bodyAsClass(StopInstanceRequest.class)));
    }
}
