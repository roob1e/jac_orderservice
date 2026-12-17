package com.innowise.orderservice;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = {
        "resilience4j.circuitbreaker.instances.order-user-profile.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.instances.order-user-profile.sliding-window-size=2"
})
@AutoConfigureMockMvc
class OrderApiIntegrationTest {
  @Container
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

  @Container
  private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.10").withExposedPorts(6379);

  @Container
  private static final GenericContainer<?> WIREMOCK = new GenericContainer<>("wiremock/wiremock:3.13.2")
          .withExposedPorts(8080)
          .waitingFor(Wait.forHttp("/__admin/mappings").forStatusCode(200));

  private static final RequestPostProcessor ADMIN = jwt().jwt(token -> token
          .tokenValue("admin-token").claim("userId", 1L))
          .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  private static KeyPair signingKey;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private StringRedisTemplate redis;

  @Autowired
  private CircuitBreakerRegistry breakers;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.docker.compose.enabled", () -> false);
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    registry.add("services.user-url", OrderApiIntegrationTest::wireMockUrl);
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> wireMockUrl() + "/jwks");
  }

  @BeforeAll
  static void registerStubs() throws Exception {
    signingKey = KeyPairGenerator.getInstance("RSA").generateKeyPair();
    RSAKey publicKey = new RSAKey.Builder((RSAPublicKey) signingKey.getPublic()).keyID("test").build();
    wireMockStub("/jwks", null, 200, new JWKSet(publicKey).toString());
    wireMockStub("/api/users/me", "user-41",
            200, """
            {"id":41,"name":"Ivan","surname":"Petrov","email":"ivan@example.test","active":true,
            "birthDate":"1990-05-15","cards":[{"id":7}]}
            """);
    wireMockStub("/api/users/41", "admin-token",
            200, """
            {"id":41,"name":"Ivan","surname":"Petrov","email":"ivan@example.test","active":true}
            """);
    wireMockStub("/api/users/me", "user-90", 500, "{}");
  }

  @BeforeEach
  void cleanData() {
    breakers.find("order-user-profile").ifPresent(CircuitBreaker::reset);
    wireMockAdmin().delete().uri("/requests").retrieve().toBodilessEntity();
    jdbc.execute("TRUNCATE order_items, orders, items RESTART IDENTITY");
    redis.delete(List.of("order-service:user-profile:41", "order-service:user-profile:90"));
  }

  @Test
  void createsItemsAndOrdersAndAggregatesTheOwnerProfile() throws Exception {
    long itemId = createItem("Laptop", "12.50");
    long orderId = createOrder(itemId, 41, 3);

    mvc.perform(get("/api/orders/{id}", orderId).with(user(41)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.id").value(41))
            .andExpect(jsonPath("$.user.name").value("Ivan"))
            .andExpect(jsonPath("$.user.cards").doesNotExist())
            .andExpect(jsonPath("$.items[0].itemId").value(itemId))
            .andExpect(jsonPath("$.items[0].quantity").value(3))
            .andExpect(jsonPath("$.items[0].unitPrice").value(12.50))
            .andExpect(jsonPath("$.totalPrice").value(37.50));
    assertThat(redis.opsForValue().get("order-service:user-profile:41")).contains("Ivan");
    assertThat(profileCalls()).isOne();

    mvc.perform(get("/api/orders/{id}", orderId).with(user(41)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.name").value("Ivan"));
    assertThat(profileCalls()).isOne();
  }

  @Test
  void keepsTheRecordedLinePriceWhenTheCatalogChanges() throws Exception {
    long itemId = createItem("Laptop", "20.00");
    long orderId = createOrder(itemId, 41, 2);

    mvc.perform(put("/api/items/{id}", itemId).with(ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"name":"Laptop","price":80.00}
                            """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.price").value(80.0));

    mvc.perform(put("/api/orders/{id}", orderId).with(user(41)).contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"status":"CREATED","items":[{"itemId":%d,"quantity":3}]}
                            """.formatted(itemId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CREATED"))
            .andExpect(jsonPath("$.items[0].unitPrice").value(20.0))
            .andExpect(jsonPath("$.totalPrice").value(60.0));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM order_items WHERE order_id = ?", Long.class, orderId))
            .isEqualTo(1L);
    mvc.perform(delete("/api/items/{id}", itemId).with(ADMIN))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.message").value("Item with id " + itemId + " is referenced by an order"));
  }

  @Test
  void softDeletesTheOrderAndKeepsItsLines() throws Exception {
    long id = createOrder(createItem("Book", "7.20"), 41, 1);
    mvc.perform(delete("/api/orders/{id}", id).with(user(41))).andExpect(status().isNoContent());
    mvc.perform(get("/api/orders/{id}", id).with(ADMIN)).andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/user/41").with(ADMIN))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    assertThat(jdbc.queryForObject("SELECT deleted FROM orders WHERE id = ?", Boolean.class, id)).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM order_items WHERE order_id = ?", Long.class, id)).isEqualTo(1L);
  }

  @Test
  void enforcesOwnershipAndAllowsAnAdministratorToReadAnyOrder() throws Exception {
    long item = createItem("Book", "7.20");
    long id = createOrder(item, 41, 1);
    mvc.perform(get("/api/orders/{id}", id).with(user(42))).andExpect(status().isForbidden());
    mvc.perform(put("/api/orders/{id}", id).with(user(42)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"PAID\"}"))
            .andExpect(status().isForbidden());
    mvc.perform(delete("/api/orders/{id}", id).with(user(42))).andExpect(status().isForbidden());
    mvc.perform(get("/api/orders/user/41").with(user(42))).andExpect(status().isForbidden());
    mvc.perform(get("/api/orders/user/41").with(user(41))).andExpect(status().isForbidden());
    mvc.perform(post("/api/orders").with(ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"userId\":41,\"items\":[{\"itemId\":%d,\"quantity\":1}]}".formatted(item)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").value(1));
    mvc.perform(get("/api/orders/{id}", id).with(ADMIN))
            .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(41));
    mvc.perform(get("/api/orders").with(user(42)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
  }

  @Test
  void filtersOrdersByDateStatusAndOwnerBeforePagination() throws Exception {
    long item = createItem("Book", "3.00");
    long first = createOrder(item, 41, 1);
    createOrder(item, 41, 2);
    createOrder(item, 42, 1);
    mvc.perform(put("/api/orders/{id}", first).with(ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"PAID\"}"))
            .andExpect(status().isOk());

    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    mvc.perform(get("/api/orders/user/41").with(ADMIN)
                    .param("startDate", today.toString()).param("endDate", today.toString())
                    .param("status", "PAID").param("page", "0").param("size", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(first));
    mvc.perform(get("/api/orders").with(ADMIN)
                    .param("startDate", today.toString()).param("endDate", today.minusDays(1).toString()))
            .andExpect(status().isBadRequest());
  }

  @Test
  void returnsTheOrderWhenUserServiceIsUnavailable() throws Exception {
    long id = createOrder(createItem("Book", "3.00"), 90, 1);
    mvc.perform(get("/api/orders/{id}", id).with(user(90)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.user").isEmpty());
    assertThat(profileCalls()).isOne();
    assertThat(redis.hasKey("order-service:user-profile:90")).isFalse();

    mvc.perform(get("/api/orders/{id}", id).with(user(90))).andExpect(status().isOk());
    assertThat(breakers.circuitBreaker("order-user-profile").getState()).isEqualTo(CircuitBreaker.State.OPEN);
    mvc.perform(get("/api/orders/{id}", id).with(user(90)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.user").isEmpty());
    assertThat(profileCalls()).isEqualTo(2);
  }

  @Test
  void rejectsWritesWithoutCsrfWhenAuthenticationHasNoBearerHeader() throws Exception {
    mvc.perform(post("/api/items").with(SecurityMockMvcRequestPostProcessors.user("admin").roles("ADMIN"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Book\",\"price\":1}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.message").value("Access denied"));
  }

  @Test
  void reportsMalformedJsonAsAnApiError() throws Exception {
    mvc.perform(post("/api/items").with(ADMIN).contentType(MediaType.APPLICATION_JSON).content("{"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Malformed request body"))
            .andExpect(jsonPath("$.path").value("/api/items"));
  }

  @Test
  void validatesRequestsAndEnforcesCatalogPermissions() throws Exception {
    mvc.perform(get("/api/items")).andExpect(status().isUnauthorized())
            .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.message").value("Authentication required"));
    mvc.perform(post("/api/items").with(user(41)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Book\",\"price\":1}"))
            .andExpect(status().isForbidden());
    mvc.perform(post("/api/items").with(ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"\",\"price\":-1}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("name:")));
    mvc.perform(post("/api/orders").with(user(41)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"items\":[{\"itemId\":1,\"quantity\":0}]}"))
            .andExpect(status().isBadRequest());

    long id = createItem("Book", "7.20");
    mvc.perform(get("/api/items").with(user(41))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].id").value(id));
    mvc.perform(get("/api/items/{id}", id).with(user(41))).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Book"));
    mvc.perform(delete("/api/items/{id}", id).with(ADMIN)).andExpect(status().isNoContent());
    mvc.perform(get("/api/items/{id}", id).with(user(41))).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.timestamp").exists())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.error").value("Not Found"))
            .andExpect(jsonPath("$.message").value("Item with id " + id + " not found"))
            .andExpect(jsonPath("$.path").value("/api/items/" + id));
  }

  @Test
  void verifiesSignedAccessTokensAndRejectsSignedRefreshTokens() throws Exception {
    mvc.perform(get("/api/items").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("access", 41)))
            .andExpect(status().isOk());
    mvc.perform(get("/api/items").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("refresh", 41)))
            .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/items").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("access", 0)))
            .andExpect(status().isUnauthorized());
  }

  private long createItem(String name, String price) throws Exception {
    String location = mvc.perform(post("/api/items").with(ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"%s\",\"price\":%s}".formatted(name, price)))
            .andExpect(status().isCreated()).andExpect(header().exists(HttpHeaders.LOCATION))
            .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
    return idFromLocation(location);
  }

  private long createOrder(long itemId, long userId, int quantity) throws Exception {
    String location = mvc.perform(post("/api/orders").with(user(userId)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"items\":[{\"itemId\":%d,\"quantity\":%d}]}".formatted(itemId, quantity)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CREATED"))
            .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
    return idFromLocation(location);
  }

  private static long idFromLocation(String location) {
    return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
  }

  private static RequestPostProcessor user(long id) {
    return jwt().jwt(token -> token.tokenValue("user-" + id).claim("userId", id))
            .authorities(new SimpleGrantedAuthority("ROLE_USER"));
  }

  private static String wireMockUrl() {
    return "http://%s:%d".formatted(WIREMOCK.getHost(), WIREMOCK.getFirstMappedPort());
  }

  private static RestClient wireMockAdmin() {
    return RestClient.builder().baseUrl(wireMockUrl() + "/__admin")
            .requestFactory(new SimpleClientHttpRequestFactory()).build();
  }

  private static int profileCalls() {
    record RequestCount(int count) {}
    return wireMockAdmin().post().uri("/requests/count")
            .body(Map.of("method", "GET", "urlPath", "/api/users/me"))
            .retrieve().body(RequestCount.class).count();
  }

  private static void wireMockStub(String path, String token, int statusCode, String body) {
    Map<String, Object> request = token == null ? Map.of("method", "GET", "urlPath", path)
            : Map.of("method", "GET", "urlPath", path,
                    "headers", Map.of(HttpHeaders.AUTHORIZATION, Map.of("equalTo", "Bearer " + token)));
    wireMockAdmin().post().uri("/mappings").contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("request", request, "response", Map.of("status", statusCode, "body", body,
                    "headers", Map.of(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))))
            .retrieve().toBodilessEntity();
  }

  private static String token(String type, long userId) throws Exception {
    Instant now = Instant.now();
    JWTClaimsSet claims = new JWTClaimsSet.Builder().subject("user-41")
            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
            .claim("type", type).claim("userId", userId).claim("role", "USER").build();
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(JOSEObjectType.JWT).keyID("test").build(), claims);
    jwt.sign(new RSASSASigner(signingKey.getPrivate()));
    return jwt.serialize();
  }
}
