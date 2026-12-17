package com.innowise.orderservice.controller;

import com.innowise.orderservice.dto.OrderCreateRequest;
import com.innowise.orderservice.dto.OrderResponse;
import com.innowise.orderservice.dto.OrderUpdateRequest;
import com.innowise.orderservice.dto.UserProfile;
import com.innowise.orderservice.entity.OrderStatus;
import com.innowise.orderservice.security.OrderCaller;
import com.innowise.orderservice.service.OrderService;
import com.innowise.orderservice.service.UserProfileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@RestController
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {
  private final OrderService orders;
  private final UserProfileService profiles;

  @PostMapping
  public ResponseEntity<OrderResponse> create(@Valid @RequestBody OrderCreateRequest request,
                                              JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    OrderResponse response = orders.create(caller.id(), request);
    return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
            .path("/{id}").buildAndExpand(response.id()).toUri()).body(response);
  }

  @GetMapping("/{id}")
  public ResponseEntity<OrderResponse> findById(@PathVariable @Positive long id, JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    OrderResponse order = orders.findById(id, caller.id(), caller.administrator());
    UserProfile profile = profiles.find(order.userId(), caller, authentication.getToken().getTokenValue());
    return ResponseEntity.ok(OrderResponse.withUser(order, profile));
  }

  @GetMapping
  public ResponseEntity<Page<OrderResponse>> findAll(
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
          @RequestParam(required = false) OrderStatus status,
          @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable,
          JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    Long userId = caller.administrator() ? null : caller.id();
    return ResponseEntity.ok(addProfiles(orders.findAll(userId, startDate, endDate, status, pageable), caller, authentication));
  }

  @PreAuthorize("hasRole('ADMIN')")
  @GetMapping("/user/{userId}")
  public ResponseEntity<Page<OrderResponse>> findForUser(
          @PathVariable @Positive long userId,
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
          @RequestParam(required = false) OrderStatus status,
          @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable,
          JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    return ResponseEntity.ok(addProfiles(orders.findAll(userId, startDate, endDate, status, pageable), caller, authentication));
  }

  @PutMapping("/{id}")
  public ResponseEntity<OrderResponse> update(@PathVariable @Positive long id, @Valid @RequestBody OrderUpdateRequest request,
                              JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    return ResponseEntity.ok(orders.update(id, caller.id(), caller.administrator(), request));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable @Positive long id, JwtAuthenticationToken authentication) {
    OrderCaller caller = OrderCaller.from(authentication);
    orders.delete(id, caller.id(), caller.administrator());
    return ResponseEntity.noContent().build();
  }

  private Page<OrderResponse> addProfiles(Page<OrderResponse> page, OrderCaller caller,
                                          JwtAuthenticationToken authentication) {
    Map<Long, Optional<UserProfile>> loaded = new HashMap<>();
    String token = authentication.getToken().getTokenValue();
    return page.map(order -> OrderResponse.withUser(order, loaded.computeIfAbsent(order.userId(),
            userId -> Optional.ofNullable(profiles.find(userId, caller, token))).orElse(null)));
  }
}
