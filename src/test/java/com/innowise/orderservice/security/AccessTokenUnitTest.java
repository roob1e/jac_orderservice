package com.innowise.orderservice.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AccessTokenUnitTest {
  @Test
  void acceptsPositiveIntegerAndLongClaims() {
    assertThat(SecurityConfig.accessTokenClaims().validate(token("access", 41)).hasErrors()).isFalse();
    assertThat(SecurityConfig.accessTokenClaims().validate(token("access", Long.MAX_VALUE)).hasErrors()).isFalse();
  }

  @ParameterizedTest
  @MethodSource("invalidIdentities")
  void rejectsNonPositiveOrNonIntegralClaims(Object userId) {
    assertThat(SecurityConfig.accessTokenClaims().validate(token("access", userId)).hasErrors()).isTrue();
  }

  @Test
  void rejectsRefreshTokensAndTokensWithoutAnIdentity() {
    assertThat(SecurityConfig.accessTokenClaims().validate(token("refresh", 41)).hasErrors()).isTrue();
    assertThat(SecurityConfig.accessTokenClaims().validate(token("access", null)).hasErrors()).isTrue();
  }

  static Stream<Object> invalidIdentities() {
    return Stream.of(0L, -1, "41", 41.5, new BigDecimal("41.5"), BigInteger.ONE.shiftLeft(64).add(BigInteger.ONE));
  }

  private static Jwt token(String type, Object userId) {
    Jwt.Builder builder = Jwt.withTokenValue("test").header("alg", "RS256").claim("type", type);
    if (userId != null) {
      builder.claim("userId", userId);
    }
    return builder.build();
  }
}
