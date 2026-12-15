package com.innowise.orderservice.mapper;

import com.innowise.orderservice.dto.ItemResponse;
import com.innowise.orderservice.dto.OrderLineResponse;
import com.innowise.orderservice.dto.OrderResponse;
import com.innowise.orderservice.entity.Item;
import com.innowise.orderservice.entity.Order;
import com.innowise.orderservice.entity.OrderItem;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface OrderMapper {
  ItemResponse toResponse(Item item);

  @Mapping(target = "items", source = "orderItems")
  @Mapping(target = "user", ignore = true)
  OrderResponse toResponse(Order order);

  @Mapping(target = "itemId", source = "item.id")
  @Mapping(target = "name", source = "item.name")
  OrderLineResponse toResponse(OrderItem line);
}
