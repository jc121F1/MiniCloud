package jc121f1.wbs.handlers.auth;

import io.javalin.http.Context;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiParam;
import io.javalin.openapi.OpenApiRequestBody;
import io.javalin.openapi.OpenApiResponse;
import jc121f1.model.auth.AuthContext;
import jc121f1.model.auth.api.request.CreateKeyPairRequest;
import jc121f1.model.auth.dao.CreatedKeyPair;
import jc121f1.model.auth.dao.KeyPairRecord;
import jc121f1.services.auth.KeyPairService;

import javax.inject.Inject;

public final class KeyPairHandlers {
    private final KeyPairService service;

    @Inject
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public KeyPairHandlers(KeyPairService service) {
        this.service = service;
    }

    @OpenApi(summary = "Generate or import an Ed25519 key", operationId = "createKeyPair", path = "/key-pairs",
            methods = HttpMethod.POST, tags = {"KeyPair"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = CreateKeyPairRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = CreatedKeyPair.class)))
    public void create(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.json(service.create(AuthContext.require(ctx), AuthRequestBody.read(ctx, CreateKeyPairRequest.class)));
    }

    @OpenApi(summary = "List public keys", operationId = "listKeyPairs", path = "/key-pairs",
            methods = HttpMethod.GET, tags = {"KeyPair"},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = KeyPairRecord[].class)))
    public void list(Context ctx) {
        ctx.json(service.list(AuthContext.require(ctx)));
    }

    @OpenApi(summary = "Delete a key pair", operationId = "deleteKeyPair", path = "/key-pairs/{id}",
            pathParams = @OpenApiParam(name = "id", required = true),
            methods = HttpMethod.DELETE, tags = {"KeyPair"}, responses = @OpenApiResponse(status = "204"))
    public void delete(Context ctx) {
        service.delete(AuthContext.require(ctx), ctx.pathParam("id"));
        ctx.status(204);
    }
}
