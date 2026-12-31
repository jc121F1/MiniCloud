package jc121f1.model.auth.dao;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jc121f1.model.TruncatedInstantSerializer;

import java.time.Instant;

/** Explicit allowlist for account inventory. Never expose a credential verifier. */
public record CredentialSummary(String credentialId, String createdByUserId, boolean revoked,
                                @JsonSerialize(using = TruncatedInstantSerializer.class) Instant createdAt,
                                @JsonSerialize(using = TruncatedInstantSerializer.class) Instant lastUsedAt) {
}
