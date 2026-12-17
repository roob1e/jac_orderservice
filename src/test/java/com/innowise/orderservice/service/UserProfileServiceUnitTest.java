package com.innowise.orderservice.service;

import com.innowise.orderservice.client.UserProfileClient;
import com.innowise.orderservice.dto.UserProfile;
import com.innowise.orderservice.security.OrderCaller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserProfileServiceUnitTest {
  private static final String KEY = "order-service:user-profile:41";
  private static final OrderCaller OWNER = new OrderCaller(41, false);
  private static final OrderCaller ADMIN = new OrderCaller(1, true);
  private static final UserProfile PROFILE =
          new UserProfile(41L, "Ivan", "Petrov", "ivan@example.test", LocalDate.of(1990, 5, 15), true);

  private UserProfileClient client;
  private ValueOperations<String, String> values;
  private JsonMapper json;
  private UserProfileService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    client = mock(UserProfileClient.class);
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    values = mock(ValueOperations.class);
    when(redis.opsForValue()).thenReturn(values);
    CircuitBreakerFactory<?, ?> breakers = mock(CircuitBreakerFactory.class);
    CircuitBreaker circuitBreaker = mock(CircuitBreaker.class);
    when(breakers.create("order-user-profile")).thenReturn(circuitBreaker);
    when(circuitBreaker.run(any(), any())).thenAnswer(call -> {
      Supplier<UserProfile> fetch = call.getArgument(0);
      Function<Throwable, UserProfile> fallback = call.getArgument(1);
      try {
        return fetch.get();
      } catch (RuntimeException error) {
        return fallback.apply(error);
      }
    });
    json = JsonMapper.builder().findAndAddModules().build();
    service = new UserProfileService(client, breakers, redis, json);
  }

  @Test
  void returnsTheCachedProfileWithoutCallingUserService() {
    when(values.get(KEY)).thenReturn(json.writeValueAsString(PROFILE));
    assertThat(service.find(41, OWNER, "test")).isEqualTo(PROFILE);
    verifyNoInteractions(client);
  }

  @Test
  void usesTheAdminEndpointAndCachesAValidResponseForFiveMinutes() {
    when(client.findById(41, "Bearer test")).thenReturn(PROFILE);
    assertThat(service.find(41, ADMIN, "test")).isEqualTo(PROFILE);
    verify(values).set(KEY, json.writeValueAsString(PROFILE), Duration.ofMinutes(5));
  }

  @Test
  void returnsTheLiveProfileWhenRedisIsUnavailable() {
    when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("Redis unavailable"));
    doThrow(new RedisConnectionFailureException("Redis unavailable"))
            .when(values).set(KEY, json.writeValueAsString(PROFILE), Duration.ofMinutes(5));
    when(client.findCurrent("Bearer test")).thenReturn(PROFILE);
    assertThat(service.find(41, OWNER, "test")).isEqualTo(PROFILE);
  }

  @Test
  void rejectsAnotherUsersProfileBeforeConsultingTheCache() {
    var caller = new OrderCaller(42, false);
    assertThatThrownBy(() -> service.find(41, caller, "test"))
            .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(values, client);
  }

  @Test
  void doesNotCacheTheFallbackWhenUserServiceIsUnavailable() {
    when(client.findCurrent("Bearer test")).thenThrow(new IllegalStateException("User Service unavailable"));
    assertThat(service.find(41, OWNER, "test")).isNull();
    verify(values, never()).set(any(), any(), any(Duration.class));
  }
}
