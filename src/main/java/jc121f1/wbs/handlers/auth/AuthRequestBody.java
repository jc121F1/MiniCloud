package jc121f1.wbs.handlers.auth;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.http.Context;
import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.model.auth.api.request.CreateUserRequest;

import java.util.Iterator;
import java.util.List;
import java.util.Set;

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
        if (type == CreateUserRequest.class) {
            return type.cast(parseCreateUser(node));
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

    /**
     * Reads the accountId needed to choose authentication, but leaves the other shape checks until
     * after the service has authorized the caller. This keeps a denied caller's 403 ahead of field
     * validation while still returning a safe 400 once an authorized caller reaches the service.
     */
    private static CreateUserRequest parseCreateUser(JsonNode node) {
        boolean[] invalid = new boolean[1];
        Set<String> knownFields = Set.of("userEmail", "password", "accountId");
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            if (!knownFields.contains(names.next())) {
                invalid[0] = true;
            }
        }

        String userEmail = scalarText(node.get("userEmail"), invalid);
        String password = scalarText(node.get("password"), invalid);
        JsonNode accountNode = node.get("accountId");
        String accountId = accountNode == null || accountNode.isNull()
                ? null : scalarText(accountNode, invalid);
        return new CreateUserRequest(userEmail, password, accountId, invalid[0]);
    }

    private static String scalarText(JsonNode node, boolean[] invalid) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isValueNode()) {
            return node.asText();
        }
        invalid[0] = true;
        return null;
    }

    private static RequestValidationException invalid() {
        return new RequestValidationException(List.of(new FieldViolation("request", "invalid_format")));
    }
}
