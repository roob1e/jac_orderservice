package com.innowise.orderservice.service;

import com.innowise.orderservice.dto.OrderCreateRequest;
import com.innowise.orderservice.dto.OrderLineRequest;
import com.innowise.orderservice.dto.OrderResponse;
import com.innowise.orderservice.dto.OrderUpdateRequest;
import com.innowise.orderservice.entity.Item;
import com.innowise.orderservice.entity.Order;
import com.innowise.orderservice.entity.OrderItem;
import com.innowise.orderservice.entity.OrderStatus;
import com.innowise.orderservice.mapper.OrderMapper;
import com.innowise.orderservice.repository.ItemRepository;
import com.innowise.orderservice.repository.OrderItemRepository;
import com.innowise.orderservice.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class OrderService {
  private final OrderRepository orders;
  private final OrderItemRepository orderItems;
  private final ItemRepository items;
  private final OrderMapper mapper;

  public OrderResponse create(long userId, OrderCreateRequest request) {
    Order order = Order.builder().userId(userId).status(OrderStatus.CREATED).build();
    replaceItems(order, request.items());
    return mapper.toResponse(orders.saveAndFlush(order));
  }

  @Transactional(readOnly = true)
  public OrderResponse findById(long id, long callerId, boolean administrator) {
    Order order = orders.findById(id).orElseThrow(OrderService::orderNotFound);
    checkOwnership(order.getUserId(), callerId, administrator);
    return mapper.toResponse(order);
  }

  @Transactional(readOnly = true)
  public Page<OrderResponse> findAll(Long userId, LocalDate startDate, LocalDate endDate, OrderStatus status,
                                     Pageable pageable) {
    if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate must be on or before endDate");
    }
    Specification<Order> filters = Specification.unrestricted();
    if (userId != null) {
      filters = filters.and((root, query, cb) -> cb.equal(root.get("userId"), userId));
    }
    if (startDate != null) {
      filters = filters.and((root, query, cb) ->
              cb.greaterThanOrEqualTo(root.get("createdAt"), startDate.atStartOfDay().toInstant(ZoneOffset.UTC)));
    }
    if (endDate != null) {
      filters = filters.and((root, query, cb) ->
              cb.lessThan(root.get("createdAt"), endDate.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
    }
    if (status != null) {
      filters = filters.and((root, query, cb) -> cb.equal(root.get("status"), status));
    }
    return orders.findAll(filters, pageable).map(mapper::toResponse);
  }

  public OrderResponse update(long id, long callerId, boolean administrator, OrderUpdateRequest request) {
    Order order = orders.findForUpdate(id).orElseThrow(OrderService::orderNotFound);
    checkOwnership(order.getUserId(), callerId, administrator);
    OrderStatus current = order.getStatus();
    if (current != request.status()) {
      if (!administrator) {
        throw new AccessDeniedException("Only administrators can change order status");
      }
      if (!current.canTransitionTo(request.status())) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid order status transition");
      }
    }
    if (request.items() != null) {
      if (current != OrderStatus.CREATED) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Paid orders cannot be edited");
      }
      replaceItems(order, request.items());
    }
    order.setStatus(request.status());
    orders.flush();
    return mapper.toResponse(order);
  }

  public void delete(long id, long callerId, boolean administrator) {
    Order order = orders.findForUpdate(id).orElseThrow(OrderService::orderNotFound);
    checkOwnership(order.getUserId(), callerId, administrator);
    orders.delete(order);
  }

  private void replaceItems(Order order, List<OrderLineRequest> requests) {
    Map<Long, Integer> quantities = new LinkedHashMap<>();
    for (OrderLineRequest request : requests) {
      if (quantities.putIfAbsent(request.itemId(), request.quantity()) != null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate item id: " + request.itemId());
      }
    }
    Map<Long, Item> catalog = items.findAllById(quantities.keySet()).stream()
            .collect(Collectors.toMap(Item::getId, Function.identity()));
    Map<Long, BigDecimal> previousPrices = order.getOrderItems().stream()
            .collect(Collectors.toMap(line -> line.getItem().getId(), OrderItem::getUnitPrice, (first, next) -> first));

    List<OrderItem> replacement = quantities.entrySet().stream().map(line -> {
      Item item = catalog.get(line.getKey());
      if (item == null) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found: " + line.getKey());
      }
      return OrderItem.builder().order(order).item(item).quantity(line.getValue())
              .unitPrice(previousPrices.getOrDefault(line.getKey(), item.getPrice())).build();
    }).toList();
    BigDecimal total = replacement.stream()
            .map(line -> line.getUnitPrice().multiply(BigDecimal.valueOf(line.getQuantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (total.precision() - total.scale() > 17) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Order total exceeds the supported amount");
    }
    orderItems.deleteAll(order.getOrderItems());
    order.getOrderItems().clear();
    order.getOrderItems().addAll(replacement);
    order.setTotalPrice(total);
  }

  public static void checkOwnership(long userId, long callerId, boolean administrator) {
    if (!administrator && userId != callerId) {
      throw new AccessDeniedException("Order belongs to another user");
    }
  }

  private static ResponseStatusException orderNotFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
  }
}
