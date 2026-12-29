package jc121f1.lab;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** HTTP client, response checks and log capture shared by the AC-1 suites. Lab-owned. */
final class Ac1Http implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Javalin app;
    private final HttpClient client = HttpClient.newHttpClient();

    Ac1Http(Javalin created) {
        app = created.start(0);
    }

    record Reply(int status, String body) {
        JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (Exception error) {
                throw new AssertionError("Response is not JSON: " + this, error);
            }
        }
    }

    Reply post(String path, String body, String token) {
        return send("POST", path, body, token, "application/json");
    }

    Reply send(String method, String path, String body, String token, String contentType) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        } catch (Exception error) {
            throw new AssertionError("Request failed: " + method + " " + path, error);
        }
    }

    /** The established 400 body: a textual message and an array of field violations. */
    static void assertValidationError(Reply reply, String context) {
        assertThat(reply.status()).as(context + " -> " + reply).isEqualTo(400);
        assertThat(reply.json().path("message").isTextual()).as(context + " -> " + reply).isTrue();
        assertThat(reply.json().path("fields").isArray()).as(context + " -> " + reply).isTrue();
    }

    static java.util.List<String> violations(Reply reply) {
        return reply.json().path("fields").valueStream()
                .map(field -> field.path("field").asText() + "/" + field.path("code").asText())
                .toList();
    }

    /** Runs the action and returns everything written to the console (the Logback appender writes there). */
    static String capturedConsole(Runnable action) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream capture = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            System.setErr(capture);
            LoggerFactory.getLogger(Ac1Http.class).warn("ac1-log-capture-is-working");
            action.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String captured = buffer.toString(StandardCharsets.UTF_8);
        assertThat(captured).contains("ac1-log-capture-is-working");
        return captured;
    }

    @Override
    public void close() {
        client.close();
        app.stop();
    }
}
