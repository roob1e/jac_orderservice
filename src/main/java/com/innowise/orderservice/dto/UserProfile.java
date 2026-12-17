package com.innowise.orderservice.dto;

import java.time.LocalDate;

public record UserProfile(Long id, String name, String surname, String email, LocalDate birthDate, boolean active) {
}
