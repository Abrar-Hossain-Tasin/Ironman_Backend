package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.identity.IdentityRequest;
import com.ironman.dto.identity.IdentityResponse;
import com.ironman.dto.identity.ListWordRequest;
import com.ironman.dto.identity.ListsResponse;
import com.ironman.dto.identity.MessagesResponse;
import com.ironman.dto.identity.ShopResponse;
import com.ironman.dto.identity.TextRequest;
import com.ironman.dto.identity.TextsResponse;
import com.ironman.service.ListService;
import com.ironman.service.ShopFaceService;
import jakarta.validation.Valid;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The name and the look of the shop, its texts and its lists. Nothing is ever deleted. */
@RestController
@RequestMapping("/api/v1/admin/shop")
@RequiredArgsConstructor
@Needs(Right.SHOP_FACE)
public class AdminShopController {
  private final ShopFaceService shopFaceService;
  private final ListService listService;

  @GetMapping
  public IdentityResponse identity() {
    return shopFaceService.forTheOffice();
  }

  @PutMapping
  public IdentityResponse saveIdentity(@Valid @RequestBody IdentityRequest request) {
    return shopFaceService.saveIdentity(request);
  }

  @PostMapping("/logo")
  public ShopResponse.Logo addLogo(@RequestPart MultipartFile file) throws IOException {
    return shopFaceService.addLogo(file.getBytes());
  }

  /** @param of "site." or "policy." */
  @GetMapping("/texts")
  public TextsResponse texts(@RequestParam String of) {
    return shopFaceService.texts(of);
  }

  @PutMapping("/texts")
  public TextsResponse saveText(@Valid @RequestBody TextRequest request) {
    shopFaceService.saveText(request);
    return shopFaceService.texts(request.key().trim().startsWith("policy.") ? "policy." : "site.");
  }

  @GetMapping("/messages")
  public MessagesResponse messages() {
    return shopFaceService.messages();
  }

  @PutMapping("/messages")
  public MessagesResponse saveMessage(@Valid @RequestBody TextRequest request) {
    shopFaceService.saveText(request);
    return shopFaceService.messages();
  }

  @GetMapping("/lists")
  public ListsResponse lists() {
    return listService.forTheOffice();
  }

  /** @param list expense or mark */
  @PostMapping("/lists/{list}")
  public ListsResponse addWord(@PathVariable String list, @Valid @RequestBody ListWordRequest request) {
    return listService.save(list, null, request);
  }

  @PutMapping("/lists/{list}/{code}")
  public ListsResponse changeWord(@PathVariable String list, @PathVariable String code, @Valid @RequestBody ListWordRequest request) {
    return listService.save(list, code, request);
  }
}
