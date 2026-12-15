package com.innowise.orderservice.service;

import com.innowise.orderservice.client.UserProfileClient;
import com.innowise.orderservice.dto.UserProfile;
import com.innowise.orderservice.security.OrderCaller;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserProfileService {
  private static final Duration CACHE_TTL = Duration.ofMinutes(5);
  private final UserProfileClient client;
  private final CircuitBreakerFactory<?, ?> breakers;
  private final StringRedisTemplate redis;
  private final JsonMapper json;

  public UserProfile find(long userId, OrderCaller caller, String token) {
    OrderService.checkOwnership(userId, caller.id(), caller.administrator());
    String key = "order-service:user-profile:" + userId;
    UserProfile cached = readCache(key, userId);
    if (cached != null) {
      return cached;
    }

    UserProfile profile = breakers.create("order-user-profile").run(
            () -> fetch(userId, caller, "Bearer " + token),
            failure -> {
              log.warn("User profile lookup failed for id {} ({})", userId, failure.getClass().getSimpleName());
              return null;
            });
    if (profile != null && Objects.equals(profile.id(), userId)) {
      try {
        redis.opsForValue().set(key, json.writeValueAsString(profile), CACHE_TTL);
      } catch (DataAccessException | JacksonException e) {
        log.warn("Could not cache user profile for id {}", userId);
      }
      return profile;
    }
    return null;
  }

  private UserProfile fetch(long userId, OrderCaller caller, String authorization) {
    try {
      return caller.id() == userId ? client.findCurrent(authorization) : client.findById(userId, authorization);
    } catch (FeignException.NotFound e) {
      return null;
    }
  }

  private UserProfile readCache(String key, long userId) {
    try {
      String jsonValue = redis.opsForValue().get(key);
      if (jsonValue != null) {
        UserProfile profile = json.readValue(jsonValue, UserProfile.class);
        if (profile != null && Objects.equals(profile.id(), userId)) {
          return profile;
        }
      }
    } catch (DataAccessException | JacksonException e) {
      log.warn("Could not read cached user profile for id {}", userId);
    }
    return null;
  }
}
