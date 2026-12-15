package com.example.campus_lost_and_found_backend.security;

import com.example.campus_lost_and_found_backend.model.User;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class JwtService {

    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final byte[] secretBytes;
    private final long expirationMs;

    public JwtService(
            @Value("${app.jwt.secret:}") String secret,
            @Value("${app.jwt.expiration-ms:604800000}") long expirationMs
    ) {
        if (secret == null || secret.isBlank()) {
            byte[] randomKey = new byte[32];
            new SecureRandom().nextBytes(randomKey);
            this.secretBytes = randomKey;
            System.out.println("JWT_SECRET not set - generated ephemeral per-run 256-bit signing key.");
        } else {
            byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
            if (raw.length < 32) {
                throw new IllegalStateException("Configured app.jwt.secret / JWT_SECRET must be at least 32 bytes.");
            }
            this.secretBytes = raw;
        }
        this.expirationMs = expirationMs;
    }

    public String generateToken(User user) {
        long nowSec = Instant.now().getEpochSecond();
        long expSec = nowSec + Math.max(60L, expirationMs / 1000L);

        Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", user.getEmail().toLowerCase());
        payload.put("uid", user.getId());
        payload.put("name", user.getName());
        payload.put("role", user.getRole() != null ? user.getRole().toUpperCase() : "USER");
        payload.put("iat", nowSec);
        payload.put("exp", expSec);

        try {
            String h = URL_ENCODER.encodeToString(MAPPER.writeValueAsBytes(header));
            String p = URL_ENCODER.encodeToString(MAPPER.writeValueAsBytes(payload));
            String signingInput = h + "." + p;
            String sig = sign(signingInput);
            return signingInput + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    public Map<String, Object> parseAndValidate(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Empty token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new IllegalArgumentException("Malformed JWT");
        }
        String signingInput = parts[0] + "." + parts[1];
        try {
            String expectedSig = sign(signingInput);
            if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), parts[2].getBytes(StandardCharsets.UTF_8))) {
                throw new IllegalArgumentException("Invalid JWT signature");
            }

            byte[] payloadBytes = URL_DECODER.decode(parts[1]);
            Map<String, Object> claims = MAPPER.readValue(payloadBytes, new TypeReference<>() {});
            Object expObj = claims.get("exp");
            if (expObj == null) {
                throw new IllegalArgumentException("Missing exp claim");
            }
            long exp = ((Number) expObj).longValue();
            if (Instant.now().getEpochSecond() >= exp) {
                throw new IllegalArgumentException("JWT expired");
            }
            return claims;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JWT payload", e);
        }
    }

    private String sign(String input) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
        byte[] raw = mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        return URL_ENCODER.encodeToString(raw);
    }
}
