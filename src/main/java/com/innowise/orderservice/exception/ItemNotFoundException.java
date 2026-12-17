package com.innowise.orderservice.exception;

public class ItemNotFoundException extends NotFoundException {
  public ItemNotFoundException(Long id) {
    super("Item with id " + id + " not found");
  }
}
