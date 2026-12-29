package jc121f1.lab;

import jc121f1.common.validation.RequestValidationException;
import jc121f1.model.auth.api.request.CreateUserRequest;
import jc121f1.model.auth.dao.Account;
import jc121f1.services.instance.exceptions.ValidationException;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * New behaviour of card MC-036 (issue 54, Auth). It fails on the base commit. Lab-owned: candidates must not edit this file.
 */
class Ac1AuthTest extends Ac1AuthFixture {
    @Test
    @DisplayName("every entry point rejects a bad shape with the shared exception, not an Instance exception")
    void direct_callers_get_the_shared_validation_exception() {
        for (Call call : invalidCalls()) {
            Throwable thrown = Assertions.catchThrowable(() -> call.action().accept(service));
            assertThat(thrown).as(call.name()).isInstanceOf(RequestValidationException.class)
                    .isNotInstanceOf(ValidationException.class);
            RequestValidationException error = (RequestValidationException) thrown;
            assertThat(error.violations()).as(call.name()).isNotEmpty();
            assertThat(String.valueOf(error.getMessage()) + error.violations()).as(call.name())
                    .doesNotContain(SECRET, TOKEN);
        }
        Mockito.verifyNoInteractions(users, accounts, credentials, sessions, random, authorization);
    }

    @Test
    void adding_a_user_to_an_inactive_account_keeps_its_message_without_the_instance_exception() {
        account(Account.AccountStatus.SUSPENDED);
        Assertions.assertThatThrownBy(() -> service.createUser(CALLER, new CreateUserRequest(EMAIL, SECRET, ACCOUNT)))
                .isInstanceOf(RequestValidationException.class)
                .isNotInstanceOf(ValidationException.class)
                .hasMessage("Cannot add user to a non-active account");
        Mockito.verifyNoInteractions(users);
    }

    @Test
    @DisplayName("a body without the request's shape is a 400 validation error on every route, not a 500")
    void http_bodies_with_the_wrong_shape_are_validation_errors() {
        startHttp();
        for (Route route : routes()) {
            for (String body : new String[] {"null", "", "{", "[]", "\"text\"", "{\"unknownField\":1}",
                    "{\"" + route.field() + "\":{}}", "{\"" + route.field() + "\":[\"x\"]}"}) {
                Ac1Http.Reply reply = http.post(route.path(), body, route.token());
                Ac1Http.assertValidationError(reply, route.path() + " " + body);
            }
        }
        Mockito.verify(users, Mockito.never()).create(Mockito.any());
        Mockito.verify(accounts, Mockito.never()).create(Mockito.any());
    }

    @Test
    @DisplayName("an unknown field is a 400 validation error also when the rest of the request is complete")
    void http_unknown_fields_are_refused_in_complete_requests() {
        startHttp();
        Map<String, String> complete = Map.of(
                "/users/create", "\"userEmail\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "\"",
                "/users/login", "\"email\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "\"",
                "/users/describe", "\"userId\":\"u-1\"",
                "/users/delete", "\"userId\":\"u-1\"",
                "/users/transfer-ownership", "\"newOwnerUserId\":\"u-2\"",
                "/credentials/generate", "\"email\":\"" + EMAIL + "\",\"password\":\"" + SECRET + "\"",
                "/credentials/exchange", "\"credentialId\":\"cre-1\",\"secret\":\"" + SECRET + "\"",
                "/credentials/invalidate", "\"credentialId\":\"cre-1\"");
        for (Route route : routes()) {
            Ac1Http.Reply reply = http.post(route.path(),
                    "{" + complete.get(route.path()) + ",\"unknownField\":1}", route.token());
            Ac1Http.assertValidationError(reply, route.path());
            assertThat(reply.body()).doesNotContain(SECRET, TOKEN);
        }
    }
}
