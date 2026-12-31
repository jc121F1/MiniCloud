package jc121f1.wbs.handlers.auth;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.javalin.http.Context;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiRequestBody;
import io.javalin.openapi.OpenApiResponse;
import jc121f1.model.auth.AuthContext;
import jc121f1.model.auth.api.request.CreateUserRequest;
import jc121f1.model.auth.api.request.DeleteUserRequest;
import jc121f1.model.auth.api.request.ExchangeServiceCredentialRequest;
import jc121f1.model.auth.api.request.GenerateCredentialRequest;
import jc121f1.model.auth.api.request.GetUserRequest;
import jc121f1.model.auth.api.request.InvalidateCredentialRequest;
import jc121f1.model.auth.api.request.LoginRequest;
import jc121f1.model.auth.api.request.TransferOwnershipRequest;
import jc121f1.model.auth.dao.Account;
import jc121f1.model.auth.dao.CredentialSummary;
import jc121f1.model.auth.dao.PublicFacingCredential;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.auth.dao.User;
import jc121f1.services.auth.AuthService;
import org.jetbrains.annotations.NotNull;

import javax.inject.Inject;

/** HTTP endpoints owned by the authentication service. Business rules remain in AuthService. */
public final class AuthHandlers {
    private final AuthService service;

    @Inject
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "AuthService is an intentionally shared dependency.")
    public AuthHandlers(AuthService service) {
        this.service = service;
    }

    @OpenApi(summary = "Create user", operationId = "createUser", path = "/users/create",
            methods = HttpMethod.POST, tags = {"User"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = CreateUserRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = User.class)))
    public void createUser(@NotNull Context ctx) {
        CreateUserRequest request = AuthRequestBody.read(ctx, CreateUserRequest.class);
        User user = request.accountId() == null ? service.createUser(request)
                : service.createUser(AuthContext.require(ctx), request);
        ctx.json(user);
    }

    @OpenApi(summary = "Describe specified user", operationId = "describeUser", path = "/users/describe",
            methods = HttpMethod.POST, tags = {"User"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = GetUserRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = User.class)))
    public void getUser(@NotNull Context ctx) {
        ctx.json(service.getUser(AuthContext.require(ctx), AuthRequestBody.read(ctx, GetUserRequest.class)));
    }

    @OpenApi(summary = "Delete specified user", operationId = "deleteUser", path = "/users/delete",
            methods = HttpMethod.POST, tags = {"User"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = DeleteUserRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = User.class)))
    public void deleteUser(@NotNull Context ctx) {
        ctx.json(service.deleteUser(AuthContext.require(ctx), AuthRequestBody.read(ctx, DeleteUserRequest.class)));
    }

    @OpenApi(summary = "Transfer account ownership", operationId = "transferOwnership",
            path = "/users/transfer-ownership", methods = HttpMethod.POST, tags = {"User"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = TransferOwnershipRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Account.class)))
    public void transferOwnership(@NotNull Context ctx) {
        ctx.json(service.transferOwnership(AuthContext.require(ctx),
                AuthRequestBody.read(ctx, TransferOwnershipRequest.class)));
    }

    @OpenApi(summary = "Login to specified user", operationId = "login", path = "/users/login",
            methods = HttpMethod.POST, tags = {"User"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = LoginRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Session.class)))
    public void login(@NotNull Context ctx) {
        ctx.json(service.login(AuthRequestBody.read(ctx, LoginRequest.class)));
    }

    @OpenApi(summary = "List account access keys", operationId = "listCredentials",
            path = "/credentials", methods = HttpMethod.GET, tags = {"Credential"},
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = CredentialSummary[].class)))
    public void listCredentials(@NotNull Context ctx) {
        ctx.json(service.listCredentials(AuthContext.require(ctx)));
    }

    @OpenApi(summary = "GenerateCredential credential operation", operationId = "generateCredential",
            path = "/credentials/generate", methods = HttpMethod.POST, tags = {"Credential"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = GenerateCredentialRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = PublicFacingCredential.class)))
    public void generateCredential(@NotNull Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.json(service.generateCredential(AuthRequestBody.read(ctx, GenerateCredentialRequest.class)));
    }

    @OpenApi(summary = "ExchangeServiceCredential credential operation", operationId = "exchangeServiceCredential",
            path = "/credentials/exchange", methods = HttpMethod.POST, tags = {"Credential"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = ExchangeServiceCredentialRequest.class)),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = Session.class)))
    public void exchangeServiceCredential(@NotNull Context ctx) {
        ctx.json(service.exchangeServiceCredential(
                AuthRequestBody.read(ctx, ExchangeServiceCredentialRequest.class)));
    }

    @OpenApi(summary = "InvalidateCredential credential operation", operationId = "invalidateCredential",
            path = "/credentials/invalidate", methods = HttpMethod.POST, tags = {"Credential"},
            requestBody = @OpenApiRequestBody(content = @OpenApiContent(from = InvalidateCredentialRequest.class)),
            responses = @OpenApiResponse(status = "204"))
    public void invalidateCredential(@NotNull Context ctx) {
        service.invalidateCredential(AuthContext.require(ctx),
                AuthRequestBody.read(ctx, InvalidateCredentialRequest.class));
        ctx.status(204);
    }
}
