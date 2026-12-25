package com.infsys.identity.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

@Component
public class JwtService {
    private static final String HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final ObjectMapper objectMapper;
    private final byte[] secretBytes;
    private final Duration accessTtl;

    public JwtService(ObjectMapper objectMapper,
                      @Value("${app.auth.jwt-secret}") String secret,
                      @Value("${app.auth.access-ttl-minutes:15}") long accessTtlMinutes) {
        this.objectMapper = objectMapper;
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.accessTtl = Duration.ofMinutes(Math.max(1, accessTtlMinutes));
    }

    public String createAccessToken(long tutorId, String email) {
        try {
            long nowEpoch = Instant.now().getEpochSecond();
            long expEpoch = nowEpoch + accessTtl.toSeconds();
            byte[] payloadBytes = objectMapper.writeValueAsBytes(Map.of(
                    "sub", String.valueOf(tutorId),
                    "email", email,
                    "iat", nowEpoch,
                    "exp", expEpoch));
            String payloadB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes);
            String signingInput = HEADER_B64 + "." + payloadB64;
            String signatureB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(hmacSha256(signingInput));
            return signingInput + "." + signatureB64;
        } catch (Exception exception) {
            throw new IllegalStateException("Не удалось сформировать токен доступа", exception);
        }
    }

    public Optional<TutorPrincipal> verifyAccessToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }
        try {
            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = hmacSha256(signingInput);
            byte[] actualSig = Base64.getUrlDecoder().decode(parts[2]);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Optional.empty();
            }
            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            JsonNode claims = objectMapper.readTree(payloadBytes);
            long exp = claims.path("exp").asLong(0L);
            if (exp <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            long id = Long.parseLong(claims.path("sub").asText());
            String email = claims.path("email").asText("");
            if (email.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new TutorPrincipal(id, email));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public long accessTtlSeconds() {
        return accessTtl.toSeconds();
    }

    private byte[] hmacSha256(String input) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
        return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
    }
}
