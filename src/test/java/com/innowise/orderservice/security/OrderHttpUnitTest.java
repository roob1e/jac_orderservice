package com.innowise.orderservice.security;

import com.innowise.orderservice.controller.ItemController;
import com.innowise.orderservice.controller.OrderController;
import com.innowise.orderservice.dto.ItemResponse;
import com.innowise.orderservice.dto.OrderResponse;
import com.innowise.orderservice.dto.UserProfile;
import com.innowise.orderservice.entity.OrderStatus;
import com.innowise.orderservice.service.ItemService;
import com.innowise.orderservice.service.OrderService;
import com.innowise.orderservice.service.UserProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {OrderController.class, ItemController.class})
@ContextConfiguration(classes = {OrderController.class, ItemController.class, SecurityConfig.class,
        ApiErrorResponseWriter.class, ApiErrorAccessDeniedHandler.class, ApiErrorAuthenticationEntryPoint.class})
class OrderHttpUnitTest {
  private static final Instant CREATED_AT = Instant.parse("2026-12-01T12:00:00Z");
  private static final String ITEM_REQUEST = """
          {"name":"Book","price":1.50}
          """;

  @Autowired
  private MockMvc mvc;

  @MockitoBean
  private JwtDecoder decoder;

  @MockitoBean
  private OrderService orders;

  @MockitoBean
  private ItemService items;

  @MockitoBean
  private UserProfileService profiles;

  @BeforeEach
  void testTokens() {
    when(decoder.decode("regular-token")).thenReturn(token("regular-token", 41, "USER"));
    when(decoder.decode("admin-token")).thenReturn(token("admin-token", 1, "ADMIN"));
  }

  @Test
  void requiresBearerAuthentication() throws Exception {
    mvc.perform(get("/api/orders/7")).andExpect(status().isUnauthorized());
    verifyNoInteractions(orders, profiles);
  }

  @Test
  void readsTheCallerIdentityAndIncludesTheFetchedProfile() throws Exception {
    when(orders.findById(7, 41, false)).thenReturn(order(41));
    when(profiles.find(41, new OrderCaller(41, false), "regular-token"))
            .thenReturn(new UserProfile(41L, "Ivan", "Petrov", "ivan@example.test", null, true));

    mvc.perform(get("/api/orders/7").header(HttpHeaders.AUTHORIZATION, "Bearer regular-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.id").value(41))
            .andExpect(jsonPath("$.user.name").value("Ivan"));
  }

  @Test
  void ignoresAnOwnerSuppliedInTheRequestBody() throws Exception {
    when(orders.create(eq(41L), any())).thenReturn(order(41));
    mvc.perform(post("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer regular-token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"userId":42,"items":[{"itemId":2,"quantity":1}]}
                            """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.userId").value(41));
  }

  @Test
  void createsTheOrderForTheAuthenticatedUserWhenTheBodyOmitsUserId() throws Exception {
    when(orders.create(eq(41L), any())).thenReturn(order(41));
    mvc.perform(post("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer regular-token")
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            {"items":[{"itemId":2,"quantity":1}]}
                            """))
            .andExpect(status().isCreated())
            .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost/api/orders/7"))
            .andExpect(jsonPath("$.userId").value(41));
  }

  @Test
  void rejectsInvalidOrderLinesBeforeCallingTheService() throws Exception {
    mvc.perform(post("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer regular-token")
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            {"items":[{"itemId":2,"quantity":0}]}
                            """))
            .andExpect(status().isBadRequest());
    verifyNoInteractions(orders);
  }

  @Test
  void allowsOnlyAdministratorsToCreateCatalogItems() throws Exception {
    mvc.perform(post("/api/items").header(HttpHeaders.AUTHORIZATION, "Bearer regular-token")
                    .contentType(MediaType.APPLICATION_JSON).content(ITEM_REQUEST))
            .andExpect(status().isForbidden());
    verifyNoInteractions(items);

    when(items.create(any())).thenReturn(new ItemResponse(2L, "Book", new BigDecimal("1.50"), CREATED_AT, CREATED_AT));
    mvc.perform(post("/api/items").header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                    .contentType(MediaType.APPLICATION_JSON).content(ITEM_REQUEST))
            .andExpect(status().isCreated())
            .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost/api/items/2"));
  }

  private static OrderResponse order(long userId) {
    return new OrderResponse(7L, userId, OrderStatus.CREATED, new BigDecimal("1.50"),
            CREATED_AT, CREATED_AT, List.of(), null);
  }

  private static Jwt token(String value, long userId, String role) {
    return Jwt.withTokenValue(value).header("alg", "RS256").claim("userId", userId).claim("role", role).build();
  }
}
