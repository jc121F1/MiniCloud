package jc121f1.wbs.services;

import io.javalin.http.Context;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiParam;
import io.javalin.openapi.OpenApiResponse;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.model.auth.AuthContext;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.instance.authorization.InstanceAction;
import jc121f1.services.instance.authorization.InstanceResourceType;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore.Quotas;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.services.instance.metrics.UsageReader;
import jc121f1.services.network.PrivateNetworks;
import jc121f1.model.instance.InstanceState;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.volume.AttachmentAction;
import jc121f1.services.volume.AttachmentCatalog.Entry;
import jc121f1.services.volume.AttachmentCatalog.Kind;

import java.util.Map;

/** Account-level administration. Endpoint membership always comes from strongly consistent metadata. */
public final class ResourceHandlers {
    private final InstanceWebServiceComponent component;

    ResourceHandlers(InstanceWebServiceComponent component) {
        this.component = component;
    }

    private static void empty(Context ctx) {
        if (ctx.queryString() != null || ctx.bodyAsBytes().length != 0) {
            throw new ValidationException("No options supported");
        }
    }

    private String endpoint(Context ctx, String name) {
        var caller = AuthContext.require(ctx);
        component.catalog().manage(caller, Kind.NETWORK);
        return component.instanceStore().get(ctx.pathParam(name), true).join()
                .filter(row -> caller.accountId().equals(row.accountId()) && ctx.pathParam("id").equals(row.networkId()))
                .orElseThrow(() -> new ResourceNotFoundException("Unknown endpoint")).id();
    }

    private static int port(Context ctx) {
        String value = ctx.pathParam("port");
        if (!value.matches("[1-9][0-9]{0,4}") || Integer.parseInt(value) > 65535
                || ctx.pathParam("source").equals(ctx.pathParam("target"))) {
            throw new ValidationException("Expected two distinct endpoints and a TCP port");
        }
        return Integer.parseInt(value);
    }

    @OpenApi(operationId = "quotas", path = "/v1/quotas", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Quotas.class)))
    public void quotas(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        var account = caller.accountId();
        component.authorization().authorize(caller, InstanceAction.LIST,
                ResourceReference.of(InstanceAction.LIST.service(), account, InstanceResourceType.ACCOUNT, account));
        ctx.header("Cache-Control", "no-store").json(component.initializableInstanceStore().quotas(account));
    }

    @OpenApi(operationId = "audit", path = "/v1/audit", methods = HttpMethod.GET,
            queryParams = {@OpenApiParam(name = "from"), @OpenApiParam(name = "through")},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = AuthorizationAuditEvent[].class)))
    public void audit(Context ctx) {
        ctx.header("Cache-Control", "no-store").json(component.auditJournal().query(component.authorization(),
                AuthContext.require(ctx), ctx.queryParam("from"), ctx.queryParam("through")));
    }

    @OpenApi(operationId = "metrics", path = "/v1/instances/{instanceId}/metrics", methods = HttpMethod.GET,
            pathParams = {@OpenApiParam(name = "instanceId", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = UsageReader.Usage.class)))
    public void metrics(Context ctx) {
        ctx.header("Cache-Control", "no-store").json(component.usageReader().read(AuthContext.require(ctx),
                ctx.pathParam("instanceId")));
    }

    @OpenApi(operationId = "volumes", path = "/v1/volumes", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry[].class)))
    public void volumes(Context ctx) {
        ctx.json(component.catalog().list(AuthContext.require(ctx), Kind.VOLUME));
    }

    @OpenApi(operationId = "createSnapshot", path = "/v1/snapshots/{source}/{token}", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "token", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry.class)))
    public void createSnapshot(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        ctx.json(component.catalog().derive(caller, Kind.SNAPSHOT,
                ctx.pathParam("source"), ctx.pathParam("token"), null));
    }

    @OpenApi(operationId = "snapshots", path = "/v1/snapshots", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry[].class)))
    public void snapshots(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        ctx.header("Cache-Control", "no-store").json(component.catalog().list(caller, Kind.SNAPSHOT));
    }

    @OpenApi(operationId = "deleteSnapshot", path = "/v1/snapshots/{id}", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void deleteSnapshot(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        component.catalog().delete(caller, Kind.SNAPSHOT, ctx.pathParam("id"));
        ctx.status(204);
    }

    @OpenApi(operationId = "createImage", path = "/v1/images/{source}/{token}", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "token", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry.class)))
    public void createImage(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        ctx.json(component.managedInstanceService().captureImage(caller,
                ctx.pathParam("source"), ctx.pathParam("token")));
    }

    @OpenApi(operationId = "images", path = "/v1/images", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry[].class)))
    public void images(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        ctx.header("Cache-Control", "no-store").json(component.catalog().list(caller, Kind.IMAGE));
    }

    @OpenApi(operationId = "deleteImage", path = "/v1/images/{id}", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void deleteImage(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        component.catalog().delete(caller, Kind.IMAGE, ctx.pathParam("id"),
                id -> new jc121f1.services.volume.DockerImages(component.dockerClient()).delete(id));
        ctx.status(204);
    }

    @OpenApi(operationId = "createRestore", path = "/v1/restores/{source}/{token}", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "token", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry.class)))
    public void createRestore(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        ctx.json(component.catalog().derive(caller, Kind.VOLUME,
                ctx.pathParam("source"), ctx.pathParam("token"), null));
    }

    @OpenApi(operationId = "storageUsage", path = "/v1/storage", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(
                    from = jc121f1.services.volume.AttachmentCatalog.Storage.class)))
    public void storage(Context ctx) {
        empty(ctx);
        ctx.header("Cache-Control", "no-store").json(component.catalog().storage(AuthContext.require(ctx)));
    }

    @OpenApi(operationId = "createVolume", path = "/v1/volumes", methods = HttpMethod.POST,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry.class)))
    public void createVolume(Context ctx) {
        empty(ctx);
        ctx.json(component.catalog().create(AuthContext.require(ctx), Kind.VOLUME));
    }

    @OpenApi(operationId = "deleteVolume", path = "/v1/volumes/{id}", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void deleteVolume(Context ctx) {
        empty(ctx);
        component.catalog().delete(AuthContext.require(ctx), Kind.VOLUME, ctx.pathParam("id"));
        ctx.status(204);
    }

    @OpenApi(operationId = "networks", path = "/v1/networks", methods = HttpMethod.GET,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry[].class)))
    public void networks(Context ctx) {
        ctx.json(component.catalog().list(AuthContext.require(ctx), Kind.NETWORK));
    }

    @OpenApi(operationId = "createNetwork", path = "/v1/networks", methods = HttpMethod.POST,
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Entry.class)))
    public void createNetwork(Context ctx) {
        empty(ctx);
        ctx.json(component.catalog().create(AuthContext.require(ctx), Kind.NETWORK));
    }

    @OpenApi(operationId = "deleteNetwork", path = "/v1/networks/{id}", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void deleteNetwork(Context ctx) {
        empty(ctx);
        component.catalog().delete(AuthContext.require(ctx), Kind.NETWORK, ctx.pathParam("id"));
        ctx.status(204);
    }

    @OpenApi(operationId = "address", path = "/v1/networks/{id}/addresses/{source}", methods = HttpMethod.GET,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Map.class)))
    public void address(Context ctx) {
        String source = endpoint(ctx, "source");
        ctx.json(Map.of("address", new PrivateNetworks(component.dockerClient()).address(ctx.pathParam("id"), source)));
    }

    @OpenApi(operationId = "allow", path = "/v1/networks/{id}/tcp/{source}/{target}/{port}", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "target", required = true),
                    @OpenApiParam(name = "port", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Map.class)))
    public void allow(Context ctx) {
        empty(ctx);
        String source = endpoint(ctx, "source");
        String target = endpoint(ctx, "target");
        var networks = new PrivateNetworks(component.dockerClient());
        ctx.json(Map.of("host", networks.allow(ctx.pathParam("id"), source, target, port(ctx))));
    }

    private PrivateNetworks replacementOwner(Context ctx) {
        empty(ctx);
        var caller = AuthContext.require(ctx);
        component.authorization().authorize(caller, AttachmentAction.REPLACE,
                ResourceReference.of(AttachmentAction.REPLACE.service(), caller.accountId(),
                        InstanceResourceType.ACCOUNT, caller.accountId()));
        if (!ctx.pathParam("target").matches("i-[a-zA-Z0-9-]{1,48}")) {
            throw new ValidationException("Invalid private endpoint");
        }
        return new PrivateNetworks(component.dockerClient());
    }

    @OpenApi(operationId = "suspendEndpoint", path = "/v1/networks/{id}/tcp/{source}/{target}/{port}/suspend", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "target", required = true),
                    @OpenApiParam(name = "port", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Map.class)))
    public void suspend(Context ctx) {
        var networks = replacementOwner(ctx);
        ctx.json(Map.of("host", networks.suspend(ctx.pathParam("id"), endpoint(ctx, "source"),
                endpoint(ctx, "target"), port(ctx))));
    }

    @OpenApi(operationId = "cancelEndpoint", path = "/v1/networks/{id}/tcp/{source}/{target}/{port}/suspend", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "target", required = true),
                    @OpenApiParam(name = "port", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void cancel(Context ctx) {
        var networks = replacementOwner(ctx);
        networks.cancel(ctx.pathParam("id"), endpoint(ctx, "source"), ctx.pathParam("target"), port(ctx));
        ctx.status(204);
    }

    @OpenApi(operationId = "replaceEndpoint", path = "/v1/networks/{id}/tcp/{source}/{target}/{port}/replace/{replacement}", methods = HttpMethod.POST,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "target", required = true),
                    @OpenApiParam(name = "port", required = true), @OpenApiParam(name = "replacement", required = true)},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Map.class)))
    public void replace(Context ctx) {
        var networks = replacementOwner(ctx);
        String source = endpoint(ctx, "source");
        String old = ctx.pathParam("target");
        String next = endpoint(ctx, "replacement");
        if (source.equals(next)) {
            throw new ValidationException("Expected a distinct replacement");
        }
        ctx.json(Map.of("host", networks.replace(ctx.pathParam("id"), source, old, port(ctx), next, () -> {
            if (component.instanceStore().get(old, true).join().isPresent()) {
                throw new ConflictException("Delete the suspended target before replacement");
            }
            for (String id : java.util.List.of(source, next)) {
                var instance = component.instanceStore().get(id, true).join().orElseThrow(
                        () -> new ResourceNotFoundException("Unknown endpoint"));
                if (instance.state() != InstanceState.RUNNING || !ctx.pathParam("id").equals(instance.networkId())
                        || !AuthContext.require(ctx).accountId().equals(instance.accountId())) {
                    throw new ConflictException("Both private endpoints must be running");
                }
            }
        })));
    }

    @OpenApi(operationId = "revoke", path = "/v1/networks/{id}/tcp/{source}/{target}/{port}", methods = HttpMethod.DELETE,
            pathParams = {@OpenApiParam(name = "id", required = true),
                    @OpenApiParam(name = "source", required = true),
                    @OpenApiParam(name = "target", required = true),
                    @OpenApiParam(name = "port", required = true)},
            responses = @OpenApiResponse(status = "204"))
    public void revoke(Context ctx) {
        empty(ctx);
        String source = endpoint(ctx, "source");
        String target = endpoint(ctx, "target");
        var networks = new PrivateNetworks(component.dockerClient());
        networks.revoke(ctx.pathParam("id"), source, target, port(ctx));
        ctx.status(204);
    }
}
