package com.innowise.orderservice.mapper;

import com.innowise.orderservice.dto.ItemResponse;
import com.innowise.orderservice.entity.Item;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface OrderMapper {
  ItemResponse toResponse(Item item);
}
