package jc121f1.wbs.handlers.auth;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.http.Context;
import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;

import java.util.List;

/** Reads Auth request bodies without exposing parser diagnostics or rejected values. */
public final class AuthRequestBody {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final String ATTRIBUTE_PREFIX = AuthRequestBody.class.getName() + ":";

    private AuthRequestBody() {
    }

    public static <T> T read(Context ctx, Class<T> type) {
        String key = ATTRIBUTE_PREFIX + type.getName();
        Object cached = ctx.attribute(key);
        if (type.isInstance(cached)) {
            return type.cast(cached);
        }
        T request = parse(ctx.body(), type);
        ctx.attribute(key, request);
        return request;
    }

    private static <T> T parse(String body, Class<T> type) {
        if (body == null || body.isBlank()) {
            throw invalid();
        }
        JsonNode node;
        try {
            node = JSON.readTree(body);
        } catch (Exception malformed) {
            // Parser diagnostics can quote the request body, so they are deliberately not retained.
            throw invalid();
        }
        if (node == null || !node.isObject()) {
            throw invalid();
        }
        try {
            T request = JSON.treeToValue(node, type);
            if (request == null) {
                throw invalid();
            }
            return request;
        } catch (Exception malformed) {
            // Unknown fields, wrong value types and parser details all map to one safe shape failure.
            throw invalid();
        }
    }

    private static RequestValidationException invalid() {
        return new RequestValidationException(List.of(new FieldViolation("request", "invalid_format")));
    }
}
