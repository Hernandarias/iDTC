package com.idtc.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.idtc.backend.auth.service.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Encoders;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

class JwtServiceTest {

    @Test
    void localKeysAreEphemeralAndConfiguredKeysAreStable() {
        var environment = new MockEnvironment();
        assertThat(key("", environment)).isNotEqualTo(key("", environment));
        var secret = Encoders.BASE64.encode(Jwts.SIG.HS512.key().build().getEncoded());
        environment.setActiveProfiles("prod");
        assertThat(key(secret, environment)).isEqualTo(key(secret, environment));
        assertThatThrownBy(() -> new JwtService(" ", environment))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("JWT_SECRET");
    }

    private Object key(String secret, MockEnvironment environment) {
        return ReflectionTestUtils.getField(new JwtService(secret, environment), "signingKey");
    }
}
