package com.innowise.orderservice.client;

import com.innowise.orderservice.dto.UserProfile;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "user-service", url = "${services.user-url}")
public interface UserProfileClient {
  @GetMapping("/api/users/me")
  UserProfile findCurrent(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization);

  @GetMapping("/api/users/{id}")
  UserProfile findById(@PathVariable("id") long id,
                       @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization);
}
