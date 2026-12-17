package com.innowise.orderservice.entity;

public enum OrderStatus {
  CREATED,
  PAID,
  SHIPPED;

  public boolean canTransitionTo(OrderStatus next) {
    return switch (this) {
      case CREATED -> next == PAID;
      case PAID -> next == SHIPPED;
      case SHIPPED -> false;
    };
  }
}
