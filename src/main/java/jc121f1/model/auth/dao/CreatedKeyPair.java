package jc121f1.model.auth.dao;

/** One-time response. An imported key never has private material. */
public record CreatedKeyPair(String keyPairId, String publicKey, String privateKey) {
    @Override
    public String toString() {
        return "CreatedKeyPair[keyPairId=" + keyPairId + "]";
    }
}
