package jc121f1.services.instance;

import jc121f1.common.validation.FieldViolation;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.services.instance.exceptions.ValidationException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/** Validate new launches after replay lookup so previously accepted requests remain replayable. */
final class LaunchValidation {
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(^|_)(PASSWORD|PASSWD|SECRET|TOKEN|API_KEY|ACCESS_KEY|PRIVATE_KEY|CREDENTIALS?)($|_)");

    private LaunchValidation() { }

    static void check(CreateInstanceRequest request) {
        if (!request.name().matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")) {
            reject("name", "invalid_format");
        }
        if (request.cpu() > 1024) {
            reject("cpu", "too_large");
        }
        if (request.memory() > 1_048_576) {
            reject("memory", "too_large");
        }
        if (request.containerPort() != null && (request.containerPort() < 1 || request.containerPort() > 65535)) {
            reject("containerPort", "invalid_format");
        }
        if (request.hostPort() != null && (request.containerPort() == null
                || request.hostPort() < 1024 || request.hostPort() > 65535)) {
            reject("hostPort", "invalid_format");
        }
        if (request.command() != null && (request.command().isBlank() || !valid(request.command(), 1024))) {
            reject("command", "invalid_format");
        }
        if (request.args().size() > 128 || request.args().stream().anyMatch(arg -> !valid(arg, 4096))) {
            reject("args", "invalid_format");
        }
        if (request.env().size() > 64) {
            reject("env", "too_large");
        }
        for (var entry : request.env().entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.matches("[A-Za-z_][A-Za-z0-9_]{0,127}")
                    || !valid(entry.getValue(), 4096)) {
                reject("env", "invalid_format");
            }
            if (SENSITIVE.matcher(key).find()) {
                reject("env", "non_secret_only");
            }
        }
        // Bound the aggregate payload as well as individual entries, well below DynamoDB's item limit.
        long bytes = request.args().stream().mapToLong(LaunchValidation::bytes).sum()
                + request.env().values().stream().mapToLong(LaunchValidation::bytes).sum();
        if (bytes > 65_536) {
            reject("request", "too_large");
        }
    }

    private static boolean valid(String value, int limit) {
        return value != null && value.length() <= limit && value.indexOf('\0') < 0
                && StandardCharsets.UTF_8.newEncoder().canEncode(value) && bytes(value) <= limit;
    }

    private static int bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static void reject(String field, String code) {
        throw new ValidationException("Invalid launch configuration", List.of(new FieldViolation(field, code)));
    }
}
