package com.innowise.orderservice.service;

import com.innowise.orderservice.dto.ItemRequest;
import com.innowise.orderservice.dto.ItemResponse;
import com.innowise.orderservice.entity.Item;
import com.innowise.orderservice.exception.ItemInUseException;
import com.innowise.orderservice.exception.ItemNotFoundException;
import com.innowise.orderservice.mapper.OrderMapper;
import com.innowise.orderservice.repository.ItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class ItemService {
  private final ItemRepository repository;
  private final OrderMapper mapper;

  public ItemResponse create(ItemRequest request) {
    Item item = Item.builder().name(request.name().strip()).price(request.price()).build();
    return mapper.toResponse(repository.saveAndFlush(item));
  }

  @Transactional(readOnly = true)
  public ItemResponse findById(long id) {
    return mapper.toResponse(getItem(id));
  }

  @Transactional(readOnly = true)
  public Page<ItemResponse> findAll(Pageable pageable) {
    return repository.findAll(pageable).map(mapper::toResponse);
  }

  public ItemResponse update(long id, ItemRequest request) {
    Item item = getItem(id);
    item.setName(request.name().strip());
    item.setPrice(request.price());
    repository.flush();
    return mapper.toResponse(item);
  }

  public void delete(long id) {
    repository.delete(getItem(id));
    try {
      repository.flush();
    } catch (DataIntegrityViolationException e) {
      throw new ItemInUseException(id, e);
    }
  }

  private Item getItem(long id) {
    return repository.findById(id)
            .orElseThrow(() -> new ItemNotFoundException(id));
  }
}
