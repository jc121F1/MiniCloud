package jc121f1.lab;

import jc121f1.common.validation.RequestValidationException;
import jc121f1.common.validation.RequestValidator;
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
import jc121f1.model.auth.dao.Credential;
import jc121f1.model.auth.dao.User;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.instance.exceptions.UnauthorizedException;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour of MiniCloud issue 54 (Auth) that must always hold: it passes on the base commit and
 * on every candidate. Lab-owned: candidates must not edit this file.
 */
class Ac1AuthGuardTest extends Ac1AuthFixture {
    @Test
    void violations_name_the_request_fields() {
        assertViolations(() -> service.login(null), "request/required");
        assertViolations(() -> service.login(new LoginRequest("", " ")), "email/required", "password/required");
        assertViolations(() -> service.generateCredential(new GenerateCredentialRequest(null, "")),
                "email/required", "password/required");
        assertViolations(() -> service.exchangeServiceCredential(new ExchangeServiceCredentialRequest(" ", null)),
                "credentialId/required", "secret/required");
        assertViolations(() -> service.invalidateCredential(CALLER, new InvalidateCredentialRequest(" ")),
                "credentialId/required");
        assertViolations(() -> service.transferOwnership(CALLER, new TransferOwnershipRequest("")),
                "newOwnerUserId/required");
        assertViolations(() -> service.createUser(new CreateUserRequest(" ", null, null)),
                "password/required", "userEmail/required");
        assertViolations(() -> service.createUser(CALLER, new CreateUserRequest(EMAIL, SECRET, " ")),
                "accountId/required");
        assertViolations(() -> service.getUser(CALLER, new GetUserRequest(null, null)),
                "email/one_required", "userId/one_required");
        assertViolations(() -> service.deleteUser(CALLER, new DeleteUserRequest(null, null)),
                "email/one_required", "userId/one_required");
    }

    @Test
    void request_records_still_declare_their_required_fields() {
        for (Object request : new Object[] {
                new CreateUserRequest(" ", SECRET, null), new CreateUserRequest(EMAIL, " ", null),
                new LoginRequest(null, SECRET), new LoginRequest(EMAIL, ""),
                new GenerateCredentialRequest("", SECRET), new GenerateCredentialRequest(EMAIL, null),
                new ExchangeServiceCredentialRequest(" ", SECRET), new ExchangeServiceCredentialRequest("cre-1", " "),
                new InvalidateCredentialRequest(null), new TransferOwnershipRequest(" ")}) {
            Assertions.assertThatThrownBy(() -> RequestValidator.validate(request))
                    .as(request.getClass().getSimpleName()).isInstanceOf(RequestValidationException.class);
        }
    }

    @Test
    void authentication_and_authorization_outcomes_do_not_change() {
        for (String token : new String[] {null, "", " "}) {
            Assertions.assertThatThrownBy(() -> service.authenticate(new AuthenticateRequest(token)))
                    .isInstanceOf(UnauthorizedException.class).hasMessage("Invalid credentials");
        }
        Assertions.assertThatThrownBy(() -> service.createUser(new CreateUserRequest(EMAIL, SECRET, ACCOUNT)))
                .isInstanceOf(UnauthorizedException.class);
        Mockito.verifyNoInteractions(users, accounts, credentials, sessions, random, authorization);

        Mockito.when(users.findByEmail(EMAIL)).thenReturn(CompletableFuture.completedFuture(null));
        Assertions.assertThatThrownBy(() -> service.login(new LoginRequest(EMAIL, SECRET)))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Invalid credentials");
        Assertions.assertThatThrownBy(() -> service.generateCredential(new GenerateCredentialRequest(EMAIL, SECRET)))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Invalid credentials");
        Mockito.when(credentials.get("cre-9")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Assertions.assertThatThrownBy(() ->
                        service.exchangeServiceCredential(new ExchangeServiceCredentialRequest("cre-9", SECRET)))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Invalid credentials");
        Mockito.when(credentials.get("cre-9")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Assertions.assertThatThrownBy(() ->
                        service.invalidateCredential(CALLER, new InvalidateCredentialRequest("cre-9")))
                .isInstanceOf(ResourceNotFoundException.class);
        Mockito.when(users.get("u-9")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Mockito.when(users.findByEmail("u-9")).thenReturn(CompletableFuture.completedFuture(null));
        Assertions.assertThatThrownBy(() -> service.getUser(CALLER, new GetUserRequest(null, "u-9")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void a_denied_caller_is_refused_before_the_rest_of_the_request_is_checked() {
        Mockito.doThrow(new AuthorizationDeniedException()).when(authorization)
                .authorize(Mockito.any(), Mockito.any(jc121f1.model.authz.ActionDefinition.class), Mockito.any());
        Mockito.doThrow(new AuthorizationDeniedException()).when(authorization)
                .authorize(Mockito.any(), Mockito.anyString(), Mockito.any());

        Assertions.assertThatThrownBy(() -> service.createUser(CALLER, new CreateUserRequest(" ", " ", ACCOUNT)))
                .isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verifyNoInteractions(users, accounts);

        account(Account.AccountStatus.ACTIVE);
        Mockito.when(users.get("u-2")).thenReturn(CompletableFuture.completedFuture(Optional.of(
                User.builder().userId("u-2").accountId(ACCOUNT).build())));
        Assertions.assertThatThrownBy(() -> service.deleteUser(CALLER, new DeleteUserRequest("u-2", null)))
                .isInstanceOf(AuthorizationDeniedException.class);
        Mockito.when(credentials.get("cre-1")).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Credential.builder().credentialId("cre-1").accountId(ACCOUNT).build())));
        Assertions.assertThatThrownBy(() ->
                        service.invalidateCredential(CALLER, new InvalidateCredentialRequest("cre-1")))
                .isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verify(accounts, Mockito.never()).deleteUserIfNotOwner(Mockito.any());
        Mockito.verify(credentials, Mockito.never()).update(Mockito.any(), Mockito.any());
    }

    @Test
    void a_rejected_ownership_transfer_is_still_audited_as_invalid_input() {
        Assertions.assertThatThrownBy(() -> service.transferOwnership(CALLER, new TransferOwnershipRequest(" ")))
                .isInstanceOf(RequestValidationException.class);

        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.kind()).isEqualTo(AuthorizationAuditEvent.Kind.IDENTITY_OPERATION);
            assertThat(event.outcome()).isEqualTo(AuthorizationAuditEvent.Outcome.ERROR);
            assertThat(event.reason()).isEqualTo("INVALID_INPUT");
        });
        Mockito.verifyNoInteractions(authorization, accounts, users);
    }

    @Test
    void http_missing_and_blank_fields_keep_the_400_contract() {
        startHttp();
        assertHttpViolations("/users/login", "{}", null, "email/required", "password/required");
        assertHttpViolations("/users/create", "{}", null, "password/required", "userEmail/required");
        assertHttpViolations("/credentials/generate", "{\"email\":\" \",\"password\":\"" + SECRET + "\"}", null,
                "email/required");
        assertHttpViolations("/credentials/exchange", "{\"credentialId\":\"cre-1\",\"secret\":\"\"}", null,
                "secret/required");
        assertHttpViolations("/users/describe", "{}", TOKEN, "email/one_required", "userId/one_required");
        assertHttpViolations("/users/delete", "{}", TOKEN, "email/one_required", "userId/one_required");
        assertHttpViolations("/users/transfer-ownership", "{}", TOKEN, "newOwnerUserId/required");
        assertHttpViolations("/credentials/invalidate", "{}", TOKEN, "credentialId/required");
    }

    @Test
    void http_authentication_still_comes_before_body_checks_on_protected_routes() {
        startHttp();
        for (String path : new String[] {"/users/describe", "/users/delete", "/users/transfer-ownership",
                "/credentials/invalidate"}) {
            for (String body : new String[] {"null", "{", "{}"}) {
                assertThat(http.post(path, body, null).status()).as(path + " " + body).isEqualTo(401);
            }
        }
        assertThat(http.post("/users/create", "{\"accountId\":\"" + ACCOUNT + "\"}", null).status()).isEqualTo(401);
    }

    @Test
    void http_status_codes_of_other_outcomes_do_not_change() {
        startHttp();
        Mockito.when(users.findByEmail(EMAIL)).thenReturn(CompletableFuture.completedFuture(null));
        Ac1Http.Reply login = http.post("/users/login",
                "{\"email\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "\"}", null);
        assertThat(login.status()).isEqualTo(401);
        assertThat(login.json().path("message").asText()).isEqualTo("Invalid credentials");

        Mockito.when(accounts.get("a-2")).thenReturn(CompletableFuture.completedFuture(Optional.of(
                Account.builder().accountId("a-2").status(Account.AccountStatus.SUSPENDED).build())));
        Ac1Http.Reply inactive = http.post("/users/create",
                "{\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "\",\"accountId\":\"a-2\"}", TOKEN);
        Ac1Http.assertValidationError(inactive, "inactive account");
        assertThat(inactive.json().path("message").asText()).isEqualTo("Cannot add user to a non-active account");

        assertThat(http.post("/users/login", "{\"email\":\"" + "a".repeat(1_100_000) + "\"}", null).status())
                .isEqualTo(413);
        assertThat(http.send("POST", "/users/login", "{\"email\":\"" + EMAIL + "\",\"password\":\"x\"}", null, null)
                .status()).as("a request without a content type").isEqualTo(401);
    }

    @Test
    void credential_and_token_values_never_appear_in_responses_or_logs() {
        startHttp();
        Mockito.when(users.findByEmail(EMAIL)).thenReturn(CompletableFuture.completedFuture(
                User.builder().userId("u-1").email(EMAIL).accountId(ACCOUNT).passwordHash(HASH).build()));
        account(Account.AccountStatus.ACTIVE);
        List<String> responses = new ArrayList<>();
        String console = Ac1Http.capturedConsole(() -> {
            for (Route route : routes()) {
                for (String body : new String[] {
                        "{\"password\":\"" + SECRET + "\",", "{\"secret\":\"" + SECRET + "\"} x",
                        "{\"" + SECRET + "\":1}", "\"" + SECRET + "\"",
                        "{\"" + route.field() + "\":{\"value\":\"" + SECRET + "\"}}",
                        "{\"password\":\"" + SECRET + "\",\"secret\":\"" + SECRET + "\"}"}) {
                    responses.add(http.post(route.path(), body, route.token()).body());
                }
            }
            responses.add(http.post("/users/describe", "{}", SECRET).body());
            responses.add(http.post("/users/login",
                    "{\"email\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "-wrong\"}", null).body());
        });
        assertThat(console).doesNotContain(SECRET, TOKEN, HASH);
        assertThat(responses).allSatisfy(body -> assertThat(body).doesNotContain(SECRET, TOKEN, HASH));
    }

    @Test
    void a_number_is_still_read_as_text() {
        startHttp();
        Mockito.when(users.findByEmail("123")).thenReturn(CompletableFuture.completedFuture(null));
        assertThat(http.post("/users/login", "{\"email\":123,\"password\":\"" + SECRET + "\"}", null).status())
                .isEqualTo(401);
        Mockito.verify(users).findByEmail("123");
    }
}
