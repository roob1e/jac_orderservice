package com.innowise.orderservice.security;

import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record OrderCaller(long id, boolean administrator) {
  public static OrderCaller from(JwtAuthenticationToken authentication) {
    if (!(authentication.getToken().getClaim("userId") instanceof Number userId) || userId.longValue() <= 0) {
      throw new InvalidBearerTokenException("Token does not contain a valid userId");
    }
    boolean administrator = authentication.getAuthorities().stream()
            .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
    return new OrderCaller(userId.longValue(), administrator);
  }
}
