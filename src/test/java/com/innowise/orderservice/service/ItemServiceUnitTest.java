package com.innowise.orderservice.service;

import com.innowise.orderservice.dto.ItemRequest;
import com.innowise.orderservice.entity.Item;
import com.innowise.orderservice.mapper.OrderMapperImpl;
import com.innowise.orderservice.repository.ItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemServiceUnitTest {
  private final ItemRepository items = mock(ItemRepository.class);
  private final ItemService service = new ItemService(items, new OrderMapperImpl());
  private final Item book = Item.builder().id(2L).name("Book").price(BigDecimal.TEN).build();

  @Test
  void trimsTheNameBeforeSaving() {
    when(items.saveAndFlush(any(Item.class))).thenAnswer(call -> call.getArgument(0));
    var result = service.create(new ItemRequest("  Book ", BigDecimal.TEN));
    assertThat(result.name()).isEqualTo("Book");
    assertThat(result.price()).isEqualByComparingTo("10");
  }

  @Test
  void preservesPageMetadataWhenMappingItems() {
    var page = PageRequest.of(1, 1);
    when(items.findAll(page)).thenReturn(new PageImpl<>(List.of(book), page, 3));
    when(items.findById(2L)).thenReturn(Optional.of(book));

    var result = service.findAll(page);
    assertThat(result.getTotalElements()).isEqualTo(3);
    assertThat(result.getNumber()).isOne();
    assertThat(result.getContent()).containsExactly(service.findById(2L));
  }

  @Test
  void updatesTheExistingItem() {
    when(items.findById(2L)).thenReturn(Optional.of(book));
    var result = service.update(2, new ItemRequest(" Notebook ", BigDecimal.ONE));
    assertThat(result.id()).isEqualTo(2);
    assertThat(result.name()).isEqualTo("Notebook");
    assertThat(book.getPrice()).isEqualByComparingTo("1");
    verify(items).flush();
  }

  @Test
  void deletesAnUnusedItem() {
    when(items.findById(2L)).thenReturn(Optional.of(book));
    service.delete(2);
    verify(items).delete(book);
    verify(items).flush();
  }

  @Test
  void reportsAConflictWhenAnOrderReferencesTheItem() {
    when(items.findById(2L)).thenReturn(Optional.of(book));
    doThrow(new DataIntegrityViolationException("foreign key")).when(items).flush();
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.delete(2))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
  }

  @Test
  void reportsMissingItems() {
    assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.findById(99))
            .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
  }
}
