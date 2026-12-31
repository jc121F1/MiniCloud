package jc121f1.wbs.handlers.instance;

import io.javalin.http.Context;
import io.javalin.http.Handler;
import io.javalin.http.HandlerType;
import io.javalin.http.HttpResponseException;
import jc121f1.common.validation.FieldViolation;
import jc121f1.services.instance.quota.QuotaExceededException;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.exceptions.customererrors.CustomerFacingError;
import jc121f1.wbs.exceptions.customererrors.ValidationError;

import java.util.List;
import java.util.UUID;

/** Attach the response contract before authentication, scoped to registered v1 instance routes. */
public final class InstanceV1Errors {
    private static final String COLLECTION = "/v1/instances";
    private static final String REQUEST_ID = InstanceV1Errors.class.getName() + ".requestId";
    private static final String TOKEN_CONFLICT = "clientToken was already used with different parameters";

    private InstanceV1Errors() { }

    public static void beginIfMatched(Context ctx) {
        var endpoint = ctx.endpoints().matchedHttpEndpoint();
        if (endpoint == null || !(endpoint.path.equals(COLLECTION) || endpoint.path.startsWith(COLLECTION + "/"))) {
            return;
        }
        String id = UUID.randomUUID().toString();
        ctx.attribute(REQUEST_ID, id);
        ctx.header("X-Request-ID", id);
        MiniCloudExceptionMapper.renderWith(ctx, InstanceV1Errors::render);
    }

    // Javalin handles HTTP exceptions ahead of the application's exception mapper.
    public static Handler withHttpErrors(Handler handler) {
        return ctx -> {
            try {
                handler.handle(ctx);
            } catch (HttpResponseException rejection) {
                rejectHttp(ctx, rejection.getStatus());
            }
        };
    }

    static void rejectHttp(Context ctx, int status) {
        write(ctx, status, "HTTP request rejected", List.of());
    }

    private static void render(Context ctx, CustomerFacingError error) {
        List<FieldViolation> fields = error instanceof ValidationError validation ? validation.getFields() : List.of();
        String message = switch (error.getStatusCode()) {
            case 401 -> "Invalid credentials";
            case 403 -> "Access denied";
            case 404 -> "Instance not found";
            case 409 -> TOKEN_CONFLICT.equals(error.getMessage()) || QuotaExceededException.MESSAGE.equals(error.getMessage())
                    ? error.getMessage()
                    : "Instance operation conflicts with the current configuration or state";
            case 500 -> "We cannot confirm the result of this request.";
            default -> error.getMessage();
        };
        write(ctx, error.getStatusCode(), message, fields);
    }

    private static void write(Context ctx, int status, String message, List<FieldViolation> fields) {
        boolean mutation = ctx.method() == HandlerType.POST || ctx.method() == HandlerType.DELETE;
        boolean unknown = mutation && status >= 500;
        var endpoint = ctx.endpoints().matchedHttpEndpoint();
        boolean create = ctx.method() == HandlerType.POST && endpoint != null && COLLECTION.equals(endpoint.path);
        String recovery = switch (status) {
            case 400 -> "Correct the indicated fields before retrying.";
            case 401 -> "Sign in again.";
            case 403 -> "Check permissions with the account owner.";
            case 404 -> "Check the instance ID and account.";
            case 409 -> QuotaExceededException.MESSAGE.equals(message) ? "Check account quotas before retrying."
                    : TOKEN_CONFLICT.equals(message)
                    ? "Use the original parameters with this clientToken."
                    : "Check existing instances, state and port reservations before retrying.";
            case 413 -> "Reduce the request size.";
            case 415 -> "Send an application/json request.";
            default -> {
                if (!unknown) {
                    yield mutation ? "Check the request before retrying." : "Retry the read later.";
                }
                yield create ? "Check existing instances by name. Replay only with the original clientToken "
                        + "and unchanged parameters." : "Check instance state before retrying.";
            }
        };
        ctx.status(status).json(new Response(status, message, fields, ctx.attribute(REQUEST_ID), unknown, recovery));
    }

    private record Response(int statusCode, String message, List<FieldViolation> fields,
                            String requestId, boolean outcomeUnknown, String recovery) { }
}
