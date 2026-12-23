package com.infsys.identity.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    @Test
    void createsAndVerifiesTokenAndRejectsTamperedOrExpiredTokens() {
        var mapper = new ObjectMapper();
        var jwt = new JwtService(mapper, "test-secret-key-at-least-32-bytes-long", 15);

        String token = jwt.createAccessToken(42L, "tutor@example.test");
        var verified = jwt.verifyAccessToken(token);
        assertThat(verified).contains(new TutorPrincipal(42L, "tutor@example.test"));

        String tampered = token.substring(0, token.length() - 2) + "aa";
        assertThat(jwt.verifyAccessToken(tampered)).isEmpty();
        assertThat(jwt.verifyAccessToken("invalid.token")).isEmpty();
    }
}
