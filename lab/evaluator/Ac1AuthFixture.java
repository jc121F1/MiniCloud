package jc121f1.lab;

import jc121f1.common.PasswordUtil;
import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;
import jc121f1.dagger.auth.AuthWebServiceComponent;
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
import jc121f1.services.auth.store.AccountStore;
import jc121f1.services.auth.store.CredentialStore;
import jc121f1.services.auth.store.SessionStore;
import jc121f1.services.auth.store.UserStore;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.audit.AuthorizationAudit;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthAuthorizationHandler;
import jc121f1.wbs.handlers.auth.AuthHandlers;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.services.AuthWebService;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared setup for the pinned suites of card MC-036 (issue 54, Auth). Uses only public service methods
 * and the real HTTP routes; persistence is mocked. Lab-owned: candidates must not edit this file.
 */
abstract class Ac1AuthFixture {
    static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    static final String ACCOUNT = "a-1";

    static final String EMAIL = "user@example.com";

    static final String SECRET = "S3CRET-value-that-must-not-leak";

    static final String TOKEN = "T0KEN-value-that-must-not-leak";

    static final String HASH = PasswordUtil.hash(SECRET.toCharArray());

    static final AuthenticatedSession CALLER =
            new AuthenticatedSession(ACCOUNT, "u-1", Session.SubjectType.USER);

    final AccountStore accounts = Mockito.mock(AccountStore.class);

    final UserStore users = Mockito.mock(UserStore.class);

    final CredentialStore credentials = Mockito.mock(CredentialStore.class);

    final SessionStore sessions = Mockito.mock(SessionStore.class);

    final SecureRandom random = Mockito.mock(SecureRandom.class);

    final AuthorizationService authorization = Mockito.mock(AuthorizationService.class);

    final List<AuthorizationAuditEvent> events = new ArrayList<>();

    AuthService service;

    Ac1Http http;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new AuthServiceImpl(accounts, users, clock, sessions, credentials, random, authorization,
                new AuthorizationAudit(clock, events::add));
    }

    @AfterEach
    void tearDown() {
        if (http != null) {
            http.close();
        }
    }

    List<Call> invalidCalls() {
        List<Call> calls = new ArrayList<>();
        calls.add(new Call("createUser(null)", auth -> auth.createUser(null)));
        calls.add(new Call("createUser(caller, null)", auth -> auth.createUser(CALLER, null)));
        calls.add(new Call("getUser(null)", auth -> auth.getUser(CALLER, null)));
        calls.add(new Call("deleteUser(null)", auth -> auth.deleteUser(CALLER, null)));
        calls.add(new Call("transferOwnership(null)", auth -> auth.transferOwnership(CALLER, null)));
        calls.add(new Call("login(null)", auth -> auth.login(null)));
        calls.add(new Call("exchange(null)", auth -> auth.exchangeServiceCredential(null)));
        calls.add(new Call("generate(null)", auth -> auth.generateCredential(null)));
        calls.add(new Call("invalidate(null)", auth -> auth.invalidateCredential(CALLER, null)));
        calls.add(new Call("authenticate(null)", auth -> auth.authenticate(null)));
        for (String bad : new String[] {null, "", " \t"}) {
            String label = bad == null ? "null" : "'" + bad + "'";
            calls.add(new Call("createUser email " + label,
                    auth -> auth.createUser(new CreateUserRequest(bad, SECRET, null))));
            calls.add(new Call("createUser password " + label,
                    auth -> auth.createUser(new CreateUserRequest(EMAIL, bad, null))));
            calls.add(new Call("login email " + label, auth -> auth.login(new LoginRequest(bad, SECRET))));
            calls.add(new Call("login password " + label, auth -> auth.login(new LoginRequest(EMAIL, bad))));
            calls.add(new Call("generate email " + label,
                    auth -> auth.generateCredential(new GenerateCredentialRequest(bad, SECRET))));
            calls.add(new Call("generate password " + label,
                    auth -> auth.generateCredential(new GenerateCredentialRequest(EMAIL, bad))));
            calls.add(new Call("exchange id " + label,
                    auth -> auth.exchangeServiceCredential(new ExchangeServiceCredentialRequest(bad, SECRET))));
            calls.add(new Call("exchange secret " + label,
                    auth -> auth.exchangeServiceCredential(new ExchangeServiceCredentialRequest("cre-1", bad))));
            calls.add(new Call("invalidate " + label,
                    auth -> auth.invalidateCredential(CALLER, new InvalidateCredentialRequest(bad))));
            calls.add(new Call("transfer " + label,
                    auth -> auth.transferOwnership(CALLER, new TransferOwnershipRequest(bad))));
            calls.add(new Call("getUser email " + label,
                    auth -> auth.getUser(CALLER, new GetUserRequest(bad, null))));
            calls.add(new Call("deleteUser email " + label,
                    auth -> auth.deleteUser(CALLER, new DeleteUserRequest(null, bad))));
        }
        for (String blank : new String[] {"", " "}) {
            calls.add(new Call("createUser accountId blank",
                    auth -> auth.createUser(CALLER, new CreateUserRequest(EMAIL, SECRET, blank))));
            calls.add(new Call("getUser userId blank",
                    auth -> auth.getUser(CALLER, new GetUserRequest(EMAIL, blank))));
            calls.add(new Call("deleteUser userId blank",
                    auth -> auth.deleteUser(CALLER, new DeleteUserRequest(blank, EMAIL))));
        }
        return calls;
    }

    void assertViolations(Runnable call, String... expected) {
        RequestValidationException error = Assertions.catchThrowableOfType(RequestValidationException.class,
                call::run);
        assertThat(error).as(String.join(",", expected)).isNotNull();
        assertThat(error.violations().stream().map(Ac1AuthFixture::describe).toList())
                .containsExactlyInAnyOrder(expected);
    }

    static String describe(FieldViolation violation) {
        return violation.field() + "/" + violation.code();
    }

    void assertHttpViolations(String path, String body, String token, String... expected) {
        Ac1Http.Reply reply = http.post(path, body, token);
        Ac1Http.assertValidationError(reply, path + " " + body);
        assertThat(Ac1Http.violations(reply)).as(reply.toString()).containsExactlyInAnyOrder(expected);
        assertThat(reply.body()).doesNotContain(SECRET, TOKEN);
    }

    void account(Account.AccountStatus status) {
        Mockito.when(accounts.get(ACCOUNT)).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Account.builder().accountId(ACCOUNT).status(status).build())));
    }

    /** A real Auth service behind the real routes; TOKEN is a live session of CALLER in an active account. */
    void startHttp() {
        Mockito.when(sessions.get(Mockito.anyString()))
                .thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Mockito.when(sessions.get(TOKEN)).thenReturn(CompletableFuture.completedFuture(Optional.of(Session.builder()
                .token(TOKEN).accountId(ACCOUNT).subjectId("u-1").subjectType(Session.SubjectType.USER)
                .expiresAt(NOW.plusSeconds(600)).build())));
        account(Account.AccountStatus.ACTIVE);
        AuthWebServiceComponent component = Mockito.mock(AuthWebServiceComponent.class);
        Mockito.when(component.disableJmDNS()).thenReturn(true);
        Mockito.when(component.exceptionMapper()).thenReturn(new MiniCloudExceptionMapper());
        Mockito.when(component.rootHandler()).thenReturn(new RootHandler());
        Mockito.when(component.authAuthorizationHandler())
                .thenReturn(new AuthAuthorizationHandler(new AuthenticateHandler(service)));
        Mockito.when(component.authHandlers()).thenReturn(new AuthHandlers(service));
        http = new Ac1Http(new AuthWebService(component).create());
    }

    static List<Route> routes() {
        return List.of(new Route("/users/create", "userEmail", null), new Route("/users/login", "email", null),
                new Route("/users/describe", "userId", TOKEN), new Route("/users/delete", "userId", TOKEN),
                new Route("/users/transfer-ownership", "newOwnerUserId", TOKEN),
                new Route("/credentials/generate", "email", null),
                new Route("/credentials/exchange", "credentialId", null),
                new Route("/credentials/invalidate", "credentialId", TOKEN));
    }

    record Route(String path, String field, String token) { }

    record Call(String name, Consumer<AuthService> action) { }
}
