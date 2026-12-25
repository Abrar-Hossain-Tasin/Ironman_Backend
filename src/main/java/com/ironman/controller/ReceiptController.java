package com.ironman.controller;

import com.ironman.config.BadRequestException;
import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.payment.Receipt;
import com.ironman.service.EmailService;
import com.ironman.service.ReceiptPdfService;
import com.ironman.service.ReceiptService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders/{id}")
@RequiredArgsConstructor
@Needs(Right.SEE_ORDER)
public class ReceiptController {
  private final ReceiptService receiptService;
  private final ReceiptPdfService pdfService;
  private final EmailService emailService;

  @GetMapping("/receipt")
  public ResponseEntity<byte[]> receipt(@PathVariable UUID id) {
    Receipt receipt = receiptService.of(id);
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName(receipt) + "\"")
        .body(pdfService.render(receipt));
  }

  /** To the customer, also when the office sends it. */
  @PostMapping("/send-receipt")
  public ApiMessage sendReceipt(@PathVariable UUID id) {
    Receipt receipt = receiptService.of(id);
    if (receipt.email() == null) {
      throw new BadRequestException("This account has no e-mail address. The receipt can be downloaded instead.");
    }
    if (!receipt.emailConfirmed()) {
      throw new BadRequestException("This e-mail address is not confirmed yet. The receipt can be downloaded instead.");
    }
    emailService.sendWithAttachment(receipt.email(), "Receipt for " + receipt.orderNumber(),
        "Dear " + receipt.customer() + ", here is the receipt " + receipt.number() + " for your order " + receipt.orderNumber() + ".",
        receipt.language(), fileName(receipt), pdfService.render(receipt));
    return new ApiMessage("The receipt is on its way to " + receipt.email());
  }

  private static String fileName(Receipt receipt) {
    return receipt.number() + ".pdf";
  }
}
