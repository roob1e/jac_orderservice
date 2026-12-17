package com.innowise.orderservice.dto;

import com.innowise.orderservice.entity.OrderStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record OrderUpdateRequest(
        @NotNull OrderStatus status,
        @Size(min = 1) List<@NotNull @Valid OrderLineRequest> items
) {
}
