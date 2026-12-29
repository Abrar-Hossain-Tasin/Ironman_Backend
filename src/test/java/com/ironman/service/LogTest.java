package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.MessageKind;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The log is read by more people than the messages are for. */
@ExtendWith(OutputCaptureExtension.class)
class LogTest {

  @Test
  void messagesThatAreNotSentLeaveNoNumbersOrTextsInTheLog(CapturedOutput log) {
    new NoOpSmsService().send("01712345678", "Your code is 482913");
    new NoOpPushService().send(UUID.randomUUID(), new PushService.Message("Your order", "House 7, Road 3", UUID.randomUUID(), MessageKind.count, UUID.randomUUID(), null));
    assertThat(log.toString()).doesNotContain("01712345678", "482913", "House 7");
  }

  @Test
  void addressesAndCodesAreTakenOutOfALine() {
    assertThat(EmailService.forLog("Verify your email — code 482913")).isEqualTo("Verify your email — code (code)");
    assertThat(EmailService.forLog("rejected: nila.r+1@example.com unknown")).isEqualTo("rejected: (address) unknown");
    assertThat(EmailService.forLog("Order placed — IRM-20261224-0014")).contains("IRM-20261224-0014");
  }
}
