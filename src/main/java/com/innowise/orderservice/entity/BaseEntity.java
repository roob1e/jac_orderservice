package com.innowise.orderservice.entity;

import jakarta.persistence.MappedSuperclass;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

@MappedSuperclass
public abstract class BaseEntity extends AuditingEntityListener {
  @CreatedDate
  Instant createdAt;

  @LastModifiedDate
  Instant updatedAt;
}
