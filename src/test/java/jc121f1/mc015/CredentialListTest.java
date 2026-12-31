package jc121f1.mc015;

import com.fasterxml.jackson.databind.ObjectMapper;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Credential;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.auth.AuthServiceImpl;
import jc121f1.services.auth.authorization.AuthAction;
import jc121f1.services.auth.store.AccountStore;
import jc121f1.services.auth.store.CredentialStore;
import jc121f1.services.auth.store.SessionStore;
import jc121f1.services.auth.store.UserStore;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

class CredentialListTest {
    @Test
    void account_inventory_requires_current_permission_and_never_lists_verifiers() throws Exception {
        var caller = new AuthenticatedSession("acct", "user", Session.SubjectType.USER);
        var credentials = Mockito.mock(CredentialStore.class);
        var auth = Mockito.mock(AuthorizationService.class);
        var service = new AuthServiceImpl(Mockito.mock(AccountStore.class), Mockito.mock(UserStore.class),
                Clock.systemUTC(), Mockito.mock(SessionStore.class), credentials, new SecureRandom(), auth);
        var key = Credential.builder().credentialId("test-key").secretHash("synthetic-verifier")
                .accountId("acct").createdByUserId("user").createdAt(Instant.EPOCH).revoked(true).build();
        var foreign = key.toBuilder().credentialId("foreign").accountId("other").build();
        Mockito.when(credentials.list()).thenReturn(CompletableFuture.completedFuture(List.of(key, foreign)));
        var target = new ResourceReference("auth", "acct", "account", "acct");
        Mockito.doThrow(new AuthorizationDeniedException()).doNothing().when(auth)
                .authorize(caller, AuthAction.LIST_CREDENTIALS, target);
        Assertions.assertThatThrownBy(() -> service.listCredentials(caller)).isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verifyNoInteractions(credentials);
        var json = new ObjectMapper().writeValueAsString(service.listCredentials(caller));
        Assertions.assertThat(json).contains("test-key", "\"revoked\":true")
                .doesNotContain("secret", "synthetic-verifier", "foreign");
    }
}
