package com.innowise.orderservice.exception;

public class ItemInUseException extends ConflictException {
  public ItemInUseException(long id, Throwable cause) {
    super("Item with id " + id + " is referenced by an order", cause);
  }
}
