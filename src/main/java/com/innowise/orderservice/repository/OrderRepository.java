package com.innowise.orderservice.repository;

import com.innowise.orderservice.entity.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from #{#entityName} o where o.id = :id")
  Optional<Order> findForUpdate(@Param("id") Long id);
}
