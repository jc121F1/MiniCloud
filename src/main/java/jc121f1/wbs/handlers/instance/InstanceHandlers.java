package jc121f1.wbs.handlers.instance;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiParam;
import io.javalin.openapi.OpenApiRequestBody;
import io.javalin.openapi.OpenApiResponse;
import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.model.auth.AuthContext;
import jc121f1.model.instance.InstanceDiagnostics;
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
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

/** HTTP endpoints owned by the instance service. Business rules remain in InstanceService. */
public final class InstanceHandlers {
    private static final Pattern INSTANCE_ID = Pattern.compile("i-[A-Za-z0-9_-]+");
    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_LOG_TAIL = 100;
    private final InstanceService service;

    @Inject
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "InstanceService is an intentionally shared dependency.")
    public InstanceHandlers(InstanceService service) {
        this.service = service;
    }

    @OpenApi(summary = "Create instance", operationId = "createInstanceV1", path = "/v1/instances",
            methods = HttpMethod.POST, tags = {"Instance"},
            requestBody = @OpenApiRequestBody(required = true, content = @OpenApiContent(from = CreateInstanceRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = InstanceV1.class)))
    public void createV1(@NotNull Context ctx) {
        var caller = AuthContext.require(ctx);
        String contentType = ctx.header("Content-Type");
        if (contentType == null || !"application/json".equalsIgnoreCase(contentType.split(";", 2)[0].strip())) {
            InstanceV1Errors.rejectHttp(ctx, 415);
            return;
        }
        CreateInstanceRequest request;
        try {
            request = ctx.bodyAsClass(CreateInstanceRequest.class);
        } catch (HttpResponseException rejection) {
            throw rejection;
        } catch (Exception malformed) {
            // Parser diagnostics may include the request body.
            throw invalidField("request");
        }
        if (request == null) {
            throw invalidField("request");
        }
        ctx.json(InstanceV1.from(service.create(caller, request)));
    }

    @OpenApi(summary = "Describe instance by ID", operationId = "describeInstanceV1",
            path = "/v1/instances/{instanceId}", methods = HttpMethod.GET, tags = {"Instance"},
            pathParams = @OpenApiParam(name = "instanceId", required = true),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = InstanceV1.class)))
    public void getV1(@NotNull Context ctx) {
        var caller = AuthContext.require(ctx);
        ctx.json(InstanceV1.from(service.get(caller, new GetInstanceRequest(pathId(ctx), null))));
    }

    @OpenApi(summary = "Read process outcome and recent output", operationId = "diagnoseInstanceV1",
            path = "/v1/instances/{instanceId}/diagnostics", methods = HttpMethod.GET, tags = {"Instance"},
            pathParams = @OpenApiParam(name = "instanceId", required = true),
            queryParams = {
                @OpenApiParam(name = "tail", type = Integer.class,
                        description = "Newest records to return, 1 to 1000 (default 100)"),
                @OpenApiParam(name = "since", description = "RFC 3339 UTC time, inclusive")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = InstanceDiagnostics.class)))
    public void diagnoseV1(@NotNull Context ctx) {
        var caller = AuthContext.require(ctx);
        String id = pathId(ctx);
        String tail = singleQueryParam(ctx, "tail");
        if (tail != null && !tail.matches("[1-9][0-9]{0,2}|1000")) {
            throw invalidField("tail");
        }
        Instant since = null;
        String requestedSince = singleQueryParam(ctx, "since");
        if (requestedSince != null) {
            try {
                since = Instant.parse(requestedSince);
            } catch (DateTimeParseException malformed) {
                throw invalidField("since");
            }
            if (since.getEpochSecond() < 0 || since.getEpochSecond() > Integer.MAX_VALUE) {
                throw invalidField("since");
            }
        }
        ctx.header("Cache-Control", "no-store").json(service.diagnose(caller, id,
                tail == null ? DEFAULT_LOG_TAIL : Integer.parseInt(tail), since));
    }

    private static String pathId(Context ctx) {
        String id = ctx.pathParam("instanceId");
        if (!INSTANCE_ID.matcher(id).matches()) {
            throw invalidField("instanceId");
        }
        return id;
    }

    private static String lifecycleTarget(Context ctx) {
        if (ctx.queryString() != null || ctx.bodyAsBytes().length != 0) {
            throw invalidField("request");
        }
        return pathId(ctx);
    }

    @OpenApi(summary = "Start an instance by ID", operationId = "startInstanceV1",
            path = "/v1/instances/{instanceId}/start", methods = HttpMethod.POST, tags = {"Instance"},
            pathParams = @OpenApiParam(name = "instanceId", required = true),
            responses = @OpenApiResponse(status = "202"))
    public void startV1(@NotNull Context ctx) {
        service.startById(AuthContext.require(ctx), lifecycleTarget(ctx));
        ctx.status(202);
    }

    @OpenApi(summary = "Stop an instance by ID", operationId = "stopInstanceV1",
            path = "/v1/instances/{instanceId}/stop", methods = HttpMethod.POST, tags = {"Instance"},
            pathParams = @OpenApiParam(name = "instanceId", required = true),
            responses = @OpenApiResponse(status = "202"))
    public void stopV1(@NotNull Context ctx) {
        service.stopById(AuthContext.require(ctx), lifecycleTarget(ctx));
        ctx.status(202);
    }

    @OpenApi(summary = "Delete an instance by ID", operationId = "deleteInstanceV1",
            path = "/v1/instances/{instanceId}", methods = HttpMethod.DELETE, tags = {"Instance"},
            pathParams = @OpenApiParam(name = "instanceId", required = true),
            responses = @OpenApiResponse(status = "204"))
    public void deleteV1(@NotNull Context ctx) {
        service.deleteById(AuthContext.require(ctx), lifecycleTarget(ctx));
        ctx.status(204);
    }

    @OpenApi(summary = "List visible instances in ascending ID order", operationId = "listInstancesV1",
            path = "/v1/instances", methods = HttpMethod.GET, tags = {"Instance"},
            queryParams = {
                @OpenApiParam(name = "limit", type = Integer.class, description = "Page size, 1 to 100 (default 100)"),
                @OpenApiParam(name = "after", description = "Last instance ID on the previous page, exclusive")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = InstanceV1[].class)))
    public void listV1(@NotNull Context ctx) {
        var caller = AuthContext.require(ctx);
        String after = singleQueryParam(ctx, "after");
        if (after != null && !INSTANCE_ID.matcher(after).matches()) {
            throw invalidField("after");
        }
        String limit = singleQueryParam(ctx, "limit");
        if (limit != null && !limit.matches("[1-9][0-9]?|100")) {
            throw invalidField("limit");
        }
        int pageSize = limit == null ? MAX_PAGE_SIZE : Integer.parseInt(limit);

        ctx.json(service.list(caller, new ListInstanceRequest(after, pageSize)).stream()
                .map(InstanceV1::from)
                .toList());
    }

    private static String singleQueryParam(Context ctx, String name) {
        List<String> values = ctx.queryParams(name);
        if (values.size() > 1) {
            throw invalidField(name);
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static RequestValidationException invalidField(String field) {
        return new RequestValidationException(List.of(new FieldViolation(field, "invalid_format")));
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
