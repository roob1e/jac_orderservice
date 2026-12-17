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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
    var order = request(new OrderLineRequest(2L, 1), new OrderLineRequest(2L, 3));
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, order))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    verifyNoInteractions(items, orders);
  }

  @Test
  void rejectsAReferenceToAMissingItem() {
    when(items.findAllById(any())).thenReturn(List.of());
    var order = request(new OrderLineRequest(2L, 1));
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, order))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    verifyNoInteractions(orders);
  }

  @Test
  void rejectsAmountsThatExceedTheDatabasePrecision() {
    when(items.findAllById(any())).thenReturn(List.of(item("99999999999999999.99")));
    var order = request(new OrderLineRequest(2L, 2));
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(41, order))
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

  @Test
  void restrictsReadsToTheOwnerAndAdmins() {
    Order order = Order.builder().id(1L).userId(41L).build();
    when(orders.findById(1L)).thenReturn(Optional.of(order));

    assertThat(service.findById(1, 41, false).id()).isEqualTo(1);
    assertThat(service.findById(1, 42, true).userId()).isEqualTo(41);
    assertThatExceptionOfType(AccessDeniedException.class)
            .isThrownBy(() -> service.findById(1, 42, false));
  }

  @Test
  void mapsTheRequestedPageOfOrders() {
    var page = PageRequest.of(0, 10);
    var date = LocalDate.of(2025, 1, 1);
    Order order = Order.builder().id(1L).userId(41L).status(OrderStatus.PAID).build();
    when(orders.findAll(org.mockito.ArgumentMatchers.<Specification<Order>>any(), eq(page)))
            .thenReturn(new PageImpl<>(List.of(order), page, 1));

    var result = service.findAll(41L, date, date, OrderStatus.PAID, page);
    assertThat(result.getContent()).extracting(OrderResponse::id).containsExactly(1L);
  }

  @Test
  void rejectsReversedDateRangesBeforeQuerying() {
    var date = LocalDate.of(2025, 1, 1);
    var endDate = date.minusDays(1);
    var page = PageRequest.of(0, 10);
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.findAll(null, date, endDate, null, page))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    verifyNoInteractions(orders);
  }

  @Test
  void checksOwnershipBeforeDeletingTheLockedOrder() {
    Order order = Order.builder().userId(41L).build();
    when(orders.findForUpdate(1L)).thenReturn(Optional.of(order));
    assertThatExceptionOfType(AccessDeniedException.class)
            .isThrownBy(() -> service.delete(1, 42, false));
    verify(orders, never()).delete(order);

    service.delete(1, 41, false);
    verify(orders).delete(order);
  }

  @Test
  void reportsMissingOrders() {
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.delete(1, 41, false))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
  }

  private static OrderCreateRequest request(OrderLineRequest... items) {
    return new OrderCreateRequest(List.of(items));
  }

  private static Item item(String price) {
    return Item.builder().id(2L).name("Book").price(new BigDecimal(price)).build();
  }
}
