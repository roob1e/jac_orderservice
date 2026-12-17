package com.innowise.orderservice.controller;

import com.innowise.orderservice.dto.ItemRequest;
import com.innowise.orderservice.dto.ItemResponse;
import com.innowise.orderservice.service.ItemService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
@RequestMapping("/api/items")
@RequiredArgsConstructor
public class ItemController {
  private final ItemService items;

  @PreAuthorize("hasRole('ADMIN')")
  @PostMapping
  public ResponseEntity<ItemResponse> create(@Valid @RequestBody ItemRequest request) {
    ItemResponse item = items.create(request);
    return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
            .path("/{id}").buildAndExpand(item.id()).toUri()).body(item);
  }

  @GetMapping("/{id}")
  public ResponseEntity<ItemResponse> findById(@PathVariable @Positive long id) {
    return ResponseEntity.ok(items.findById(id));
  }

  @GetMapping
  public ResponseEntity<Page<ItemResponse>> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
    return ResponseEntity.ok(items.findAll(pageable));
  }

  @PreAuthorize("hasRole('ADMIN')")
  @PutMapping("/{id}")
  public ResponseEntity<ItemResponse> update(@PathVariable @Positive long id, @Valid @RequestBody ItemRequest request) {
    return ResponseEntity.ok(items.update(id, request));
  }

  @PreAuthorize("hasRole('ADMIN')")
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable @Positive long id) {
    items.delete(id);
    return ResponseEntity.noContent().build();
  }
}
