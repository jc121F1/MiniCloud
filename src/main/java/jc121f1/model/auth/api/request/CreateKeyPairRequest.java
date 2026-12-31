package jc121f1.model.auth.api.request;

/** Omit publicKey to generate a new Ed25519 key pair. */
public record CreateKeyPairRequest(String publicKey) {
}
