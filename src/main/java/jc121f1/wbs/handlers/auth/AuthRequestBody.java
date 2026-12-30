package jc121f1.wbs.handlers.auth;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.http.Context;
import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.model.auth.api.request.CreateUserRequest;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads Auth request bodies without exposing parser diagnostics or rejected values. */
public final class AuthRequestBody {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Set<String> CREATE_USER_FIELDS = Set.of("userEmail", "password", "accountId");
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
            // Bind from the body, not the tree: a tree rewrites numbers such as 1.50 that are read as text.
            if (type == CreateUserRequest.class) {
                return type.cast(parseCreateUser(body));
            }
            T request = JSON.readValue(body, type);
            if (request == null) {
                throw invalid();
            }
            return request;
        } catch (Exception malformed) {
            // Unknown fields, wrong value types and parser details all map to one safe shape failure.
            throw invalid();
        }
    }

    /**
     * Reads the accountId needed to choose authentication, but leaves the other shape checks until
     * after the service has authorized the caller. This keeps a denied caller's 403 ahead of field
     * validation while still returning a safe 400 once an authorized caller reaches the service.
     */
    private static CreateUserRequest parseCreateUser(String body) throws IOException {
        Map<String, String> values = new HashMap<>();
        boolean invalid = false;
        try (JsonParser parser = JSON.createParser(body)) {
            parser.nextToken();
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String field = parser.currentName();
                JsonToken value = parser.nextToken();
                if (!CREATE_USER_FIELDS.contains(field) || value.isStructStart()) {
                    invalid = true;
                    values.remove(field); // A final structured accountId must not retain an earlier scalar.
                    parser.skipChildren();
                } else {
                    values.put(field, value == JsonToken.VALUE_NULL ? null : parser.getText());
                }
            }
        }
        return new CreateUserRequest(values.get("userEmail"), values.get("password"), values.get("accountId"), invalid);
    }

    private static RequestValidationException invalid() {
        return new RequestValidationException(List.of(new FieldViolation("request", "invalid_format")));
    }
}
