package jc121f1.service.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import jc121f1.annotations.MiniCloudTest;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.dagger.auth.AuthWebServiceComponent;
import jc121f1.model.auth.AuthenticateRequest;
import jc121f1.model.auth.api.request.CreateUserRequest;
import jc121f1.model.auth.api.request.DeleteUserRequest;
import jc121f1.model.auth.api.request.ExchangeServiceCredentialRequest;
import jc121f1.model.auth.api.request.GenerateCredentialRequest;
import jc121f1.model.auth.api.request.GetUserRequest;
import jc121f1.model.auth.api.request.InvalidateCredentialRequest;
import jc121f1.model.auth.api.request.LoginRequest;
import jc121f1.model.auth.api.request.TransferOwnershipRequest;
import jc121f1.model.auth.dao.Account;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.services.auth.AuthService;
import jc121f1.services.auth.AuthServiceImpl;
import jc121f1.services.auth.exceptions.AuthValidationException;
import jc121f1.services.auth.store.AccountStore;
import jc121f1.services.auth.store.CredentialStore;
import jc121f1.services.auth.store.SessionStore;
import jc121f1.services.auth.store.UserStore;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.exceptions.UnauthorizedException;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthAuthorizationHandler;
import jc121f1.wbs.handlers.auth.AuthHandlers;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.services.AuthWebService;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/** Focused checks for the shared Auth request-shape contract from MC-036. */
@MiniCloudTest
class AuthRequestValidationTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String ACCOUNT = "a-1";
    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "request-password";
    private static final String TOKEN = "request-token";
    private static final AuthenticatedSession CALLER =
            new AuthenticatedSession(ACCOUNT, "u-1", Session.SubjectType.USER);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock private AccountStore accounts;
    @Mock private UserStore users;
    @Mock private CredentialStore credentials;
    @Mock private SessionStore sessions;
    @Mock private SecureRandom random;
    @Mock private AuthorizationService authorization;

    private AuthService service;
    private Javalin app;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        service = new AuthServiceImpl(accounts, users, Clock.fixed(NOW, ZoneOffset.UTC), sessions, credentials,
                random, authorization);
    }

    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
        if (app != null) {
            app.stop();
        }
    }

    @Test
    void missing_requests_and_blank_fields_use_the_shared_validation_exception() {
        List<Runnable> missingRequests = List.of(
                () -> service.createUser(null),
                () -> service.createUser(CALLER, null),
                () -> service.getUser(CALLER, null),
                () -> service.deleteUser(CALLER, null),
                () -> service.transferOwnership(CALLER, null),
                () -> service.login(null),
                () -> service.generateCredential(null),
                () -> service.exchangeServiceCredential(null),
                () -> service.invalidateCredential(CALLER, null),
                () -> service.authenticate(null));
        for (Runnable call : missingRequests) {
            RequestValidationException error = Assertions.catchThrowableOfType(RequestValidationException.class,
                    call::run);
            assertThat(error).isNotNull().isNotInstanceOf(ValidationException.class);
            assertThat(error.violations()).isNotEmpty();
            assertThat(error.getMessage()).doesNotContain(PASSWORD, TOKEN);
        }

        assertViolations(() -> service.login(new LoginRequest("", " ")), "email/required", "password/required");
        assertViolations(() -> service.createUser(new CreateUserRequest(" ", null, null)),
                "password/required", "userEmail/required");
        assertViolations(() -> service.createUser(CALLER, new CreateUserRequest(EMAIL, PASSWORD, " ")),
                "accountId/required");
        assertViolations(() -> service.generateCredential(new GenerateCredentialRequest(null, "")),
                "email/required", "password/required");
        assertViolations(() -> service.exchangeServiceCredential(
                new ExchangeServiceCredentialRequest(" ", null)), "credentialId/required", "secret/required");
        assertViolations(() -> service.invalidateCredential(CALLER, new InvalidateCredentialRequest(" ")),
                "credentialId/required");
        assertViolations(() -> service.transferOwnership(CALLER, new TransferOwnershipRequest("")),
                "newOwnerUserId/required");
        assertViolations(() -> service.getUser(CALLER, new GetUserRequest(null, null)),
                "email/one_required", "userId/one_required");
        assertViolations(() -> service.deleteUser(CALLER, new DeleteUserRequest(null, null)),
                "email/one_required", "userId/one_required");
        Mockito.verifyNoInteractions(users, accounts, credentials, sessions, random, authorization);
    }

    @Test
    void a_non_active_account_uses_the_exact_safe_message_without_the_instance_exception() {
        Mockito.when(accounts.get(ACCOUNT)).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Account.builder().accountId(ACCOUNT).status(Account.AccountStatus.SUSPENDED).build())));

        Assertions.assertThatThrownBy(() ->
                        service.createUser(CALLER, new CreateUserRequest(EMAIL, PASSWORD, ACCOUNT)))
                .isInstanceOf(AuthValidationException.class)
                .isInstanceOf(RequestValidationException.class)
                .isNotInstanceOf(ValidationException.class)
                .hasMessage("Cannot add user to a non-active account");
        Mockito.verifyNoInteractions(users, credentials, sessions, random);
    }

    @Test
    void a_null_or_blank_authentication_token_remains_unauthorized() {
        for (String token : new String[] {null, "", " "}) {
            Assertions.assertThatThrownBy(() -> service.authenticate(new AuthenticateRequest(token)))
                    .isInstanceOf(UnauthorizedException.class)
                    .hasMessage("Invalid credentials");
        }
        Mockito.verifyNoInteractions(users, accounts, credentials, sessions, random, authorization);
    }

    @Test
    void every_auth_route_maps_bad_body_shapes_to_a_safe_validation_error() throws Exception {
        startHttp();
        for (Route route : routes()) {
            for (String body : List.of("null", "", "{", "[]", "\"text\"", "{\"unknownField\":1}",
                    "{\"" + route.field() + "\":{}}", "{\"" + route.field() + "\":[\"x\"]}",
                    "{\"password\":\"" + PASSWORD + "\",")) {
                HttpResponse<String> reply = post(route.path(), body, route.token());
                assertValidationError(reply, route.path() + " " + body);
                assertThat(reply.body()).doesNotContain(PASSWORD, TOKEN);
            }
        }
    }

    @Test
    void unknown_fields_are_rejected_even_when_the_request_is_complete() throws Exception {
        startHttp();
        for (Route route : routes()) {
            String body = "{" + route.completeBody() + ",\"unknownField\":1}";
            assertValidationError(post(route.path(), body, route.token()), route.path());
        }
    }

    @Test
    void protected_routes_authenticate_before_reading_the_body() throws Exception {
        startHttp();
        for (Route route : routes()) {
            if (route.token() != null) {
                for (String body : List.of("null", "{", "{}")) {
                    assertThat(post(route.path(), body, null).statusCode()).as(route.path() + " " + body)
                            .isEqualTo(401);
                }
            }
        }
        assertThat(post("/users/create", "{\"accountId\":\"" + ACCOUNT + "\"}", null).statusCode()).isEqualTo(401);
    }

    @Test
    void a_denied_create_caller_gets_403_before_unknown_fields_are_validated() throws Exception {
        startHttp();
        Mockito.doThrow(new AuthorizationDeniedException()).when(authorization)
                .authorize(Mockito.any(), Mockito.any(jc121f1.model.authz.ActionDefinition.class), Mockito.any());

        String body = "{\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD
                + "\",\"accountId\":\"" + ACCOUNT + "\",\"unknownField\":1}";
        HttpResponse<String> reply = post("/users/create", body, TOKEN);

        assertThat(reply.statusCode()).isEqualTo(403);
        Mockito.verify(users, Mockito.never()).create(Mockito.any());
    }

    @Test
    void existing_outcomes_and_number_coercion_are_preserved() throws Exception {
        startHttp();
        Mockito.when(users.findByEmail("123")).thenReturn(CompletableFuture.completedFuture(null));
        assertThat(post("/users/login", "{\"email\":123,\"password\":\"" + PASSWORD + "\"}", null).statusCode())
                .isEqualTo(401);
        Mockito.verify(users).findByEmail("123");

        Mockito.when(accounts.get("a-2")).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Account.builder().accountId("a-2").status(Account.AccountStatus.SUSPENDED).build())));
        HttpResponse<String> inactive = post("/users/create",
                "{\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\",\"accountId\":\"a-2\"}", TOKEN);
        assertValidationError(inactive, "inactive account");
        assertThat(JSON.readTree(inactive.body()).path("message").asText())
                .isEqualTo("Cannot add user to a non-active account");
    }

    @Test
    void structured_final_account_id_does_not_authenticate_an_earlier_value() throws Exception {
        startHttp();
        for (String value : List.of("{}", "[]")) {
            String body = "{\"accountId\":\"a-test\",\"accountId\":" + value + "}";
            assertValidationError(post("/users/create", body, null), "structured final accountId");
        }
        Mockito.verifyNoInteractions(users, accounts, sessions, authorization);
    }

    @Test
    void numbers_keep_their_original_text_in_every_text_field() throws Exception {
        startHttp();
        for (String number : List.of("1.50", "1e3", "-0", "12345678901234567.89")) {
            Mockito.when(users.findByEmail(number)).thenReturn(CompletableFuture.completedFuture(null));
            post("/users/login", "{\"email\":" + number + ",\"password\":\"" + PASSWORD + "\"}", null);
            Mockito.verify(users).findByEmail(number);

            Mockito.when(accounts.get(number)).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
            post("/users/create", "{\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD
                    + "\",\"accountId\":" + number + "}", TOKEN);
            Mockito.verify(accounts).get(number);
        }
    }

    private void assertViolations(Runnable call, String... expected) {
        RequestValidationException error = Assertions.catchThrowableOfType(RequestValidationException.class,
                call::run);
        assertThat(error).isNotNull();
        assertThat(error.violations().stream().map(violation -> violation.field() + "/" + violation.code()).toList())
                .containsExactlyInAnyOrder(expected);
    }

    private void assertValidationError(HttpResponse<String> reply, String context) throws Exception {
        assertThat(reply.statusCode()).as(context + " -> " + reply.body()).isEqualTo(400);
        JsonNode body = JSON.readTree(reply.body());
        assertThat(body.path("message").isTextual()).as(context).isTrue();
        assertThat(body.path("fields").isArray()).as(context).isTrue();
    }

    private void startHttp() {
        Mockito.lenient().when(sessions.get(TOKEN)).thenReturn(CompletableFuture.completedFuture(Optional.of(Session.builder()
                .token(TOKEN).accountId(ACCOUNT).subjectId("u-1").subjectType(Session.SubjectType.USER)
                .expiresAt(NOW.plusSeconds(600)).build())));
        Mockito.lenient().when(accounts.get(ACCOUNT)).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Account.builder().accountId(ACCOUNT).status(Account.AccountStatus.ACTIVE).build())));
        AuthWebServiceComponent component = Mockito.mock(AuthWebServiceComponent.class);
        Mockito.when(component.disableJmDNS()).thenReturn(true);
        Mockito.when(component.exceptionMapper()).thenReturn(new MiniCloudExceptionMapper());
        Mockito.when(component.rootHandler()).thenReturn(new RootHandler());
        Mockito.when(component.authAuthorizationHandler())
                .thenReturn(new AuthAuthorizationHandler(new AuthenticateHandler(service)));
        Mockito.when(component.authHandlers()).thenReturn(new AuthHandlers(service));
        app = new AuthWebService(component).create().start(0);
        client = HttpClient.newHttpClient();
    }

    private HttpResponse<String> post(String path, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + app.port() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static List<Route> routes() {
        return List.of(
                new Route("/users/create", "userEmail", null,
                        "\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\""),
                new Route("/users/login", "email", null,
                        "\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\""),
                new Route("/users/describe", "userId", TOKEN, "\"userId\":\"u-1\""),
                new Route("/users/delete", "userId", TOKEN, "\"userId\":\"u-1\""),
                new Route("/users/transfer-ownership", "newOwnerUserId", TOKEN, "\"newOwnerUserId\":\"u-2\""),
                new Route("/credentials/generate", "email", null,
                        "\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\""),
                new Route("/credentials/exchange", "credentialId", null,
                        "\"credentialId\":\"cre-1\",\"secret\":\"" + PASSWORD + "\""),
                new Route("/credentials/invalidate", "credentialId", TOKEN, "\"credentialId\":\"cre-1\""));
    }

    private record Route(String path, String field, String token, String completeBody) {
    }
}
