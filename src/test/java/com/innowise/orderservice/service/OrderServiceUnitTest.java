package com.innowise.orderservice.service;

import com.innowise.orderservice.dto.OrderCreateRequest;
import com.innowise.orderservice.dto.OrderLineRequest;
import com.innowise.orderservice.dto.OrderResponse;
import com.innowise.orderservice.dto.OrderUpdateRequest;
import com.innowise.orderservice.entity.Item;
import com.innowise.orderservice.entity.Order;
import com.innowise.orderservice.entity.OrderItem;
import com.innowise.orderservice.entity.OrderStatus;
import com.innowise.orderservice.mapper.OrderMapperImpl;
import com.innowise.orderservice.repository.ItemRepository;
import com.innowise.orderservice.repository.OrderItemRepository;
import com.innowise.orderservice.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderServiceUnitTest {
  private OrderRepository orders;
  private OrderItemRepository orderItems;
  private ItemRepository items;
  private OrderService service;

  @BeforeEach
  void setUp() {
    orders = mock(OrderRepository.class);
    orderItems = mock(OrderItemRepository.class);
    items = mock(ItemRepository.class);
    service = new OrderService(orders, orderItems, items, new OrderMapperImpl());
  }

  @Test
  void createsAnOrderUsingTheCatalogPricesAndAuthenticatedOwner() {
    when(items.findAllById(any())).thenReturn(List.of(item("3.10")));
    when(orders.saveAndFlush(any(Order.class))).thenAnswer(call -> call.getArgument(0));
    OrderResponse response = service.create(41, request(new OrderLineRequest(2L, 3)));

    assertThat(response.userId()).isEqualTo(41);
    assertThat(response.status()).isEqualTo(OrderStatus.CREATED);
    assertThat(response.totalPrice()).isEqualByComparingTo("9.30");
    assertThat(response.items()).singleElement().satisfies(line -> {
      assertThat(line.itemId()).isEqualTo(2);
      assertThat(line.unitPrice()).isEqualByComparingTo("3.10");
    });
  }

  @Test
  void preservesThePriceOfAnExistingLineWhenReplacingItems() {
    Item item = item("9.00");
    Order order = Order.builder().id(1L).userId(41L).status(OrderStatus.CREATED).build();
    OrderItem previous = OrderItem.builder().item(item).order(order).quantity(1)
            .unitPrice(new BigDecimal("2.50")).build();
    order.getOrderItems().add(previous);
    when(items.findAllById(any())).thenReturn(List.of(item));
    when(orders.findForUpdate(1L)).thenReturn(Optional.of(order));

    OrderResponse response = service.update(1, 41, false,
            new OrderUpdateRequest(OrderStatus.CREATED, List.of(new OrderLineRequest(2L, 2))));

    assertThat(response.status()).isEqualTo(OrderStatus.CREATED);
    assertThat(response.totalPrice()).isEqualByComparingTo("5.00");
    assertThat(new ArrayList<>(order.getOrderItems())).hasSize(1).doesNotContain(previous);
    verify(orders).flush();
  }

  @Test
  void rejectsDuplicateItemsBeforeReadingTheCatalog() {
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, request(new OrderLineRequest(2L, 1), new OrderLineRequest(2L, 3))))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    verifyNoInteractions(items, orders);
  }

  @Test
  void rejectsAReferenceToAMissingItem() {
    when(items.findAllById(any())).thenReturn(List.of());
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, request(new OrderLineRequest(2L, 1))))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    verifyNoInteractions(orders);
  }

  @Test
  void rejectsAmountsThatExceedTheDatabasePrecision() {
    when(items.findAllById(any())).thenReturn(List.of(item("99999999999999999.99")));
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, request(new OrderLineRequest(2L, 2))))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    verifyNoInteractions(orders);
  }

  @Test
  void onlyAdminsCanAdvanceAnOrderThroughPaymentAndShipping() {
    Order order = Order.builder().userId(41L).status(OrderStatus.CREATED).build();
    when(orders.findForUpdate(1L)).thenReturn(Optional.of(order));
    var payment = new OrderUpdateRequest(OrderStatus.PAID, null);
    var shipment = new OrderUpdateRequest(OrderStatus.SHIPPED, null);

    assertThatExceptionOfType(AccessDeniedException.class)
            .isThrownBy(() -> service.update(1, 41, false, payment));
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.update(1, 1, true, shipment));
    assertThat(service.update(1, 1, true, payment).status()).isEqualTo(OrderStatus.PAID);
    assertThat(service.update(1, 1, true, shipment).status()).isEqualTo(OrderStatus.SHIPPED);
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.update(1, 1, true, payment));
  }

  @Test
  void locksOrderLinesAfterPayment() {
    Order order = Order.builder().userId(41L).status(OrderStatus.PAID).build();
    when(orders.findForUpdate(1L)).thenReturn(Optional.of(order));
    var edit = new OrderUpdateRequest(OrderStatus.PAID, List.of(new OrderLineRequest(2L, 3)));

    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.update(1, 41, false, edit))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    verifyNoInteractions(items, orderItems);
  }

  private static OrderCreateRequest request(OrderLineRequest... items) {
    return new OrderCreateRequest(List.of(items));
  }

  private static Item item(String price) {
    return Item.builder().id(2L).name("Book").price(new BigDecimal(price)).build();
  }
}
