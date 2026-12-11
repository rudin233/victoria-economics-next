package com.bbmurloc.victoriaeconomics.transaction;

import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Server-derived principal and request identity; receipt and effect share the writer transaction. */
public record EconomicRequest(String principal, UUID id) {
    public EconomicRequest {
        Objects.requireNonNull(id);
        if (principal == null || !principal.matches("[a-zA-Z0-9_:/.-]{1,96}")) {
            throw new IllegalArgumentException("Invalid principal");
        }
    }

    public String apply(Execution execution, String operation, Supplier<String> effect, Object... terms) {
        String key = "request/" + fingerprint(principal, operation, id);
        String prefix = fingerprint(terms) + "/";
        String receipt = execution.once(key, () -> prefix + Objects.requireNonNull(effect.get()));
        if (!receipt.startsWith(prefix)) {
            throw new IllegalArgumentException("Request identity reused for different terms");
        }
        return receipt.substring(prefix.length());
    }

    private static String fingerprint(Object... values) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object value : values) {
                byte[] bytes = Objects.requireNonNull(value).toString().getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
