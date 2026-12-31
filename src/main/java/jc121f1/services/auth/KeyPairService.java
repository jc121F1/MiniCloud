package jc121f1.services.auth;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jc121f1.model.auth.api.request.CreateKeyPairRequest;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.CreatedKeyPair;
import jc121f1.model.auth.dao.KeyPairRecord;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.ResourceReference;
import jc121f1.model.authz.ServiceId;
import jc121f1.services.auth.authorization.AuthAction;
import jc121f1.services.auth.authorization.AuthResourceType;
import jc121f1.services.auth.exceptions.AuthValidationException;
import jc121f1.services.auth.store.nosql.DynamoDbKeyPairStore;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil;
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil;
import org.bouncycastle.math.ec.rfc8032.Ed25519;

import javax.inject.Inject;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

public final class KeyPairService {
    private static final String PREFIX = "ssh-ed25519 ";
    // SSH wire format: length-prefixed algorithm name, then length-prefixed point.
    private static final byte[] HEADER = ByteBuffer.allocate(19).putInt(11)
            .put("ssh-ed25519".getBytes(StandardCharsets.US_ASCII)).putInt(32).array();
    private final DynamoDbKeyPairStore keys;
    private final AuthorizationService authorization;
    private final SecureRandom random;

    @Inject
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "SecureRandom is an intentionally shared, thread-safe injected dependency.")
    public KeyPairService(DynamoDbKeyPairStore keys, AuthorizationService authorization, SecureRandom random) {
        this.keys = keys;
        this.authorization = authorization;
        this.random = random;
    }

    public CreatedKeyPair create(AuthenticatedSession caller, CreateKeyPairRequest request) {
        authorizeAccount(caller, AuthAction.CREATE_KEY_PAIR);
        if (caller.subjectType() != Session.SubjectType.USER) {
            throw new AuthorizationDeniedException();
        }
        if (request == null) {
            throw new AuthValidationException("Key pair request required");
        }
        String id = "kp-" + UUID.randomUUID();
        CreatedKeyPair result = request.publicKey() == null ? generate(id)
                : new CreatedKeyPair(id, checkedPublicKey(request.publicKey()), null);
        keys.create(new KeyPairRecord(id, caller.accountId(), result.publicKey())).join();
        return result;
    }

    public List<KeyPairRecord> list(AuthenticatedSession caller) {
        authorizeAccount(caller, AuthAction.LIST_KEY_PAIRS);
        return keys.list().join().stream().filter(key -> caller.accountId().equals(key.accountId())).toList();
    }

    public void delete(AuthenticatedSession caller, String id) {
        keys.delete(authorizedKey(caller, id, AuthAction.DELETE_KEY_PAIR)).join();
    }

    public String publicKeyForLaunch(AuthenticatedSession caller, String keyPairId) {
        return checkedPublicKey(authorizedKey(caller, keyPairId, AuthAction.USE_KEY_PAIR).publicKey());
    }

    private void authorizeAccount(AuthenticatedSession caller, AuthAction action) {
        authorization.authorize(caller, action, ResourceReference.of(ServiceId.AUTH, caller.accountId(),
                AuthResourceType.ACCOUNT, caller.accountId()));
    }

    private KeyPairRecord authorizedKey(AuthenticatedSession caller, String id, AuthAction action) {
        if (id == null || !id.matches("kp-[0-9a-f-]{36}")) {
            throw new AuthValidationException("Invalid key pair ID");
        }
        KeyPairRecord key = keys.get(id, true).join()
                .filter(row -> caller.accountId().equals(row.accountId()) && id.equals(row.keyPairId()))
                .orElseThrow(() -> new ResourceNotFoundException("Key pair not found"));
        authorization.authorize(caller, action, ResourceReference.of(ServiceId.AUTH, key.accountId(),
                AuthResourceType.KEY_PAIR, key.keyPairId()));
        return key;
    }

    private CreatedKeyPair generate(String id) {
        Ed25519PrivateKeyParameters key = new Ed25519PrivateKeyParameters(random);
        try {
            String publicKey = PREFIX + Base64.getEncoder().encodeToString(
                    OpenSSHPublicKeyUtil.encodePublicKey(key.generatePublicKey()));
            String privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder(68, new byte[]{10}).encodeToString(OpenSSHPrivateKeyUtil.encodePrivateKey(key))
                    + "\n-----END OPENSSH PRIVATE KEY-----\n";
            return new CreatedKeyPair(id, publicKey, privateKey);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to encode key pair");
        }
    }

    // Exactly one OpenSSH Ed25519 blob. No comments, options, other algorithms or additional lines.
    private static String checkedPublicKey(String value) {
        if (value != null && value.startsWith(PREFIX) && value.length() == PREFIX.length() + 68) {
            try {
                byte[] blob = Base64.getDecoder().decode(value.substring(PREFIX.length()));
                if (blob.length == HEADER.length + Ed25519.PUBLIC_KEY_SIZE
                        && Arrays.equals(blob, 0, HEADER.length, HEADER, 0, HEADER.length)
                        && Ed25519.validatePublicKeyFull(blob, HEADER.length)) {
                    return value;
                }
            } catch (IllegalArgumentException malformed) {
                // Do not echo input or parser diagnostics.
            }
        }
        throw new AuthValidationException("Expected one OpenSSH Ed25519 public key without options or comment");
    }
}
