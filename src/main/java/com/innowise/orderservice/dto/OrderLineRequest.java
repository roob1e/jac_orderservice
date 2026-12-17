package com.innowise.orderservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record OrderLineRequest(@NotNull @Positive Long itemId, @NotNull @Positive Integer quantity) {
}
