package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.money.WageAnswerRequest;
import com.ironman.dto.money.WageResponse;
import com.ironman.dto.user.AddressRequest;
import com.ironman.dto.user.AddressResponse;
import com.ironman.dto.user.ChangePasswordRequest;
import com.ironman.dto.user.DeleteAccountRequest;
import com.ironman.dto.user.PushTokenRequest;
import com.ironman.dto.user.SessionResponse;
import com.ironman.dto.user.LanguageRequest;
import com.ironman.dto.user.UpdateProfileRequest;
import com.ironman.dto.user.UserSummary;
import com.ironman.service.ExpenseService;
import com.ironman.service.PayCutService;
import com.ironman.dto.claim.AnswerRequest;
import com.ironman.dto.claim.PayCutResponse;
import com.ironman.service.UserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Needs(Right.OWN_ACCOUNT)
public class UserController {
  private final UserService userService;
  private final ExpenseService expenseService;
  private final PayCutService payCutService;

  @GetMapping("/me")
  public UserSummary me() {
    return userService.me();
  }

  @PutMapping("/me")
  public UserSummary updateMe(@Valid @RequestBody UpdateProfileRequest request) {
    return userService.updateMe(request);
  }

  @GetMapping("/me/sessions")
  public List<SessionResponse> sessions() {
    return userService.mySessions();
  }

  /** All sign-ins but this one. */
  @DeleteMapping("/me/sessions")
  public ApiMessage endOtherSessions() {
    int ended = userService.endOtherSessions();
    return new ApiMessage(ended == 0 ? "You were not signed in anywhere else." : "Signed out everywhere else.");
  }

  /** Where messages for this phone go to. Only the app has such an address. */
  @PostMapping("/me/push-token")
  public ApiMessage pushToken(@Valid @RequestBody PushTokenRequest request) {
    userService.savePushToken(request.token());
    return new ApiMessage("Saved");
  }

  @GetMapping("/me/addresses")
  @Needs(Right.BOOK)
  public List<AddressResponse> addresses() {
    return userService.myAddresses();
  }

  @PostMapping("/me/addresses")
  @Needs(Right.BOOK)
  public AddressResponse addAddress(@Valid @RequestBody AddressRequest request) {
    return userService.addAddress(request);
  }

  @PutMapping("/me/addresses/{id}")
  @Needs(Right.BOOK)
  public AddressResponse updateAddress(@PathVariable UUID id, @Valid @RequestBody AddressRequest request) {
    return userService.updateAddress(id, request);
  }

  @DeleteMapping("/me/addresses/{id}")
  @Needs(Right.BOOK)
  public ApiMessage deleteAddress(@PathVariable UUID id) {
    userService.deleteAddress(id);
    return new ApiMessage("Address deleted");
  }

  @GetMapping("/me/wages")
  @Needs(Right.OWN_PAY)
  public List<WageResponse.Paid> wages() {
    return expenseService.myWages();
  }

  @PutMapping("/me/wages/{id}")
  @Needs(Right.OWN_PAY)
  public List<WageResponse.Paid> answerWage(@PathVariable UUID id, @Valid @RequestBody WageAnswerRequest request) {
    return expenseService.answerWage(id, request.received(), request.note());
  }

  /** The owner thinks about a cut from the pay, and asks first. */
  @GetMapping("/me/pay-cuts")
  @Needs(Right.OWN_PAY)
  public List<PayCutResponse> payCuts() {
    return payCutService.mine();
  }

  @PutMapping("/me/pay-cuts/{id}")
  @Needs(Right.OWN_PAY)
  public List<PayCutResponse> answerPayCut(@PathVariable UUID id, @Valid @RequestBody AnswerRequest request) {
    return payCutService.answer(id, request.text());
  }

  @Needs(Right.DELETE_ACCOUNT)
  @PostMapping("/me/delete")
  public ApiMessage deleteAccount(@Valid @RequestBody DeleteAccountRequest request) {
    userService.deleteMyAccount(request.password());
    return new ApiMessage("Your account is deleted.");
  }

  /** For the messages, the receipt and the pages on every phone of this person. */
  @PutMapping("/me/language")
  public ApiMessage chooseLanguage(@Valid @RequestBody LanguageRequest request) {
    userService.chooseLanguage(request.language());
    return new ApiMessage("Language saved.");
  }

  @PutMapping("/me/password")
  public ApiMessage changePassword(@Valid @RequestBody ChangePasswordRequest request) {
    userService.changePassword(request);
    return new ApiMessage("Password updated. All other phones and browsers are signed out.");
  }
}
