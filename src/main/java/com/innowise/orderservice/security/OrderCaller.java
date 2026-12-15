package com.innowise.orderservice.security;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record OrderCaller(long id, boolean administrator) {
  public static OrderCaller from(JwtAuthenticationToken authentication) {
    long userId = userId(authentication.getToken());
    if (userId <= 0) {
      throw new InvalidBearerTokenException("Token does not contain a valid userId");
    }
    boolean administrator = authentication.getAuthorities().stream()
            .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
    return new OrderCaller(userId, administrator);
  }

  static long userId(Jwt jwt) {
    Object claim = jwt.getClaim("userId");
    return switch (claim) {
      case Integer id -> id.longValue();
      case Long id -> id;
      case null, default -> 0;
    };
  }
}
