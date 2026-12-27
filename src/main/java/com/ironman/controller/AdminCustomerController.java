package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.PlaceOrderRequest;
import com.ironman.dto.order.QuoteRequest;
import com.ironman.dto.order.QuoteResponse;
import com.ironman.dto.user.AddressRequest;
import com.ironman.dto.user.AddressResponse;
import com.ironman.dto.user.CustomerDetailResponse;
import com.ironman.dto.user.CustomerListResponse;
import com.ironman.dto.user.OpenCustomerRequest;
import com.ironman.dto.user.RenameRequest;
import com.ironman.service.CustomerService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/customers")
@RequiredArgsConstructor
@Needs(Right.CUSTOMERS)
public class AdminCustomerController {
  private final CustomerService customerService;

  @GetMapping
  public CustomerListResponse list(
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "25") int size
  ) {
    return customerService.list(q, page, size);
  }

  @GetMapping("/{id}")
  public CustomerDetailResponse detail(@PathVariable UUID id) {
    return customerService.detail(id);
  }

  @Needs(Right.BOOK_FOR_CALLER)
  @PostMapping
  public CustomerDetailResponse open(@Valid @RequestBody OpenCustomerRequest request) {
    return customerService.open(request);
  }

  @Needs(Right.BOOK_FOR_CALLER)
  @PutMapping("/{id}/name")
  public CustomerDetailResponse rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest request) {
    return customerService.rename(id, request);
  }

  @Needs(Right.BOOK_FOR_CALLER)
  @PostMapping("/{id}/addresses")
  public AddressResponse addAddress(@PathVariable UUID id, @Valid @RequestBody AddressRequest request) {
    return customerService.addAddress(id, request);
  }

  @Needs(Right.BOOK_FOR_CALLER)
  @PostMapping("/{id}/quote")
  public QuoteResponse quote(@PathVariable UUID id, @Valid @RequestBody QuoteRequest request) {
    return customerService.quote(id, request);
  }

  @Needs(Right.BOOK_FOR_CALLER)
  @PostMapping("/{id}/orders")
  public OrderResponse book(@PathVariable UUID id, @Valid @RequestBody PlaceOrderRequest request) {
    return customerService.book(id, request);
  }
}
