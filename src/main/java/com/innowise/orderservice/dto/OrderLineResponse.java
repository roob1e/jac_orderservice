package com.innowise.orderservice.dto;

import java.math.BigDecimal;

public record OrderLineResponse(Long id, Long itemId, String name, int quantity, BigDecimal unitPrice) {
}
