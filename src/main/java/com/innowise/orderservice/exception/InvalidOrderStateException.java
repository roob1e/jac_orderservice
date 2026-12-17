package com.innowise.orderservice.exception;

public class InvalidOrderStateException extends ConflictException {
  public InvalidOrderStateException(String message) {
    super(message);
  }
}
