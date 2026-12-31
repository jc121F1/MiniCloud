package jc121f1.mc015;

import com.fasterxml.jackson.databind.ObjectMapper;
import jc121f1.model.auth.api.request.CreateKeyPairRequest;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.KeyPairRecord;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.auth.KeyPairService;
import jc121f1.services.auth.authorization.AuthAction;
import jc121f1.services.auth.exceptions.AuthValidationException;
import jc121f1.services.auth.store.nosql.DynamoDbKeyPairStore;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import org.assertj.core.api.Assertions;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil;
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

class KeyPairTest {
    private static final AuthenticatedSession USER = new AuthenticatedSession("acct", "user", Session.SubjectType.USER);
    private final DynamoDbKeyPairStore keys = Mockito.mock(DynamoDbKeyPairStore.class);
    private final AuthorizationService auth = Mockito.mock(AuthorizationService.class);
    private final KeyPairService service = new KeyPairService(keys, auth, new SecureRandom());

    @Test
    void only_public_material_survives_creation_and_launch_requires_current_permission() throws Exception {
        Mockito.when(keys.create(Mockito.any())).thenAnswer(call -> CompletableFuture.completedFuture(call.getArgument(0)));
        var result = service.create(USER, new CreateKeyPairRequest(null));
        String id = result.keyPairId();
        byte[] pem = Base64.getMimeDecoder().decode(result.privateKey().replaceAll("-----[^-]+-----", ""));
        var privateKey = (Ed25519PrivateKeyParameters) OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(pem);
        Assertions.assertThat(result.publicKey()).isEqualTo("ssh-ed25519 " + Base64.getEncoder()
                .encodeToString(OpenSSHPublicKeyUtil.encodePublicKey(privateKey.generatePublicKey())));
        Assertions.assertThat(result.toString()).doesNotContain("PRIVATE KEY");
        var stored = new KeyPairRecord(id, "acct", result.publicKey());
        Mockito.verify(keys).create(stored);
        Assertions.assertThat(TableSchema.fromImmutableClass(KeyPairRecord.class).itemToMap(stored, true))
                .containsOnlyKeys("keyPairId", "accountId", "publicKey");
        var foreign = new KeyPairRecord(id, "other", result.publicKey());
        Mockito.when(keys.list()).thenReturn(CompletableFuture.completedFuture(List.of(stored, foreign)));
        Assertions.assertThat(service.list(USER)).containsExactly(stored);
        Assertions.assertThat(new ObjectMapper().writeValueAsString(service.list(USER))).doesNotContain("privateKey", "PRIVATE KEY");
        Assertions.assertThat(service.create(USER, new CreateKeyPairRequest(result.publicKey())).privateKey()).isNull();
        Mockito.when(keys.get(id, true)).thenReturn(CompletableFuture.completedFuture(Optional.of(stored)));
        Assertions.assertThat(service.publicKeyForLaunch(USER, id)).isEqualTo(result.publicKey());
        var target = new ResourceReference("auth", "acct", "keypair", id);
        Mockito.doThrow(new AuthorizationDeniedException()).when(auth).authorize(USER, AuthAction.USE_KEY_PAIR, target);
        Assertions.assertThatThrownBy(() -> service.publicKeyForLaunch(USER, id)).isInstanceOf(AuthorizationDeniedException.class);
        Mockito.when(keys.delete(stored)).thenReturn(CompletableFuture.completedFuture(null));
        service.delete(USER, id);
        Mockito.verify(auth).authorize(USER, AuthAction.DELETE_KEY_PAIR, target);
        Mockito.verify(keys).delete(stored);
        Mockito.when(keys.get(id, true)).thenReturn(CompletableFuture.completedFuture(Optional.of(foreign)));
        Assertions.assertThatThrownBy(() -> service.delete(USER, id)).isInstanceOf(ResourceNotFoundException.class);
        Assertions.assertThatThrownBy(() -> service.publicKeyForLaunch(USER, id)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejects_non_public_material_and_credential_creation() {
        for (String key : List.of("private fixture", "ssh-ed25519 " + "A".repeat(68), "key\nsecond")) {
            Assertions.assertThatThrownBy(() -> service.create(USER, new CreateKeyPairRequest(key)))
                    .isInstanceOf(AuthValidationException.class).hasMessageNotContaining(key);
        }
        var machine = new AuthenticatedSession("acct", "machine", Session.SubjectType.CREDENTIAL);
        Assertions.assertThatThrownBy(() -> service.create(machine, new CreateKeyPairRequest(null)))
                .isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verifyNoInteractions(keys);
    }
}
