package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.claim.PayCutDecisionRequest;
import com.ironman.dto.claim.PayCutRequest;
import com.ironman.dto.claim.PayCutResponse;
import com.ironman.model.CashEnvelope;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderIssue;
import com.ironman.model.PayCut;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.CashEnvelopeRepository;
import com.ironman.repository.OrderIssueRepository;
import com.ironman.repository.PayCutRepository;
import com.ironman.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Nothing is cut from a pay by itself. The person sees the record and answers, and then the owner decides in writing. */
@Service
@RequiredArgsConstructor
public class PayCutService {
  private static final int DAYS_SHOWN = 92;

  private final PrincipalService principalService;
  private final PayCutRepository payCutRepository;
  private final OrderIssueRepository issueRepository;
  private final CashEnvelopeRepository envelopeRepository;
  private final UserRepository userRepository;
  private final NotificationService notificationService;
  private final SettingsService settingsService;

  @Transactional
  public PayCutResponse open(PayCutRequest request) {
    if ((request.issueId() == null) == (request.envelopeId() == null)) {
      throw new BadRequestException("Is it about a piece, or about an envelope?");
    }
    mustBeAllowed();
    User worker = userRepository.findById(request.workerId()).filter(user -> user.isActive() && user.getRole() != UserRole.customer && user.getRole() != UserRole.owner)
        .orElseThrow(() -> new NotFoundException("Nobody here has this name."));
    var cut = new PayCut();
    cut.setWorker(worker);
    if (request.issueId() != null) {
      OrderIssue issue = issueRepository.findById(request.issueId()).filter(one -> one.getPiece() != null).orElseThrow(() -> new NotFoundException("Report not found"));
      cut.setPiece(issue.getPiece());
    } else {
      CashEnvelope envelope = envelopeRepository.findById(request.envelopeId()).orElseThrow(() -> new NotFoundException("Envelope not found"));
      if (!envelope.getDeliveryMan().getId().equals(worker.getId())) {
        throw new BadRequestException("This envelope is not from " + worker.getFullName() + ".");
      }
      cut.setEnvelope(envelope);
    }
    if (payCutRepository.isOpenFor(worker.getId(), id(cut.getPiece() == null ? null : cut.getPiece().getId()), id(cut.getEnvelope() == null ? null : cut.getEnvelope().getId()))) {
      throw new BadRequestException(worker.getFullName() + " is asked about this already.");
    }
    cut.setLossAmount(request.loss());
    cut.setRecord(request.record().trim());
    cut.setOpenedBy(principalService.currentUser());
    payCutRepository.saveAndFlush(cut);
    notificationService.notifyUser(worker, MessageKind.wage, null, cut.getId(), "Please answer: " + PayCutResponse.from(cut).about(),
        cut.getRecord() + ". Nothing is cut yet. Please write under “My pay” what happened. The owner decides after your answer.");
    return PayCutResponse.from(cut);
  }

  private void mustBeAllowed() {
    if (!settingsService.numbers().isPayCutsAllowed()) {
      throw new BadRequestException("Cuts from a pay are switched off. The owner can switch them on under “Prices”.");
    }
  }

  private static UUID id(UUID one) {
    return one == null ? new UUID(0, 0) : one;
  }

  @Transactional(readOnly = true)
  public List<PayCutResponse> mine() {
    return payCutRepository.findByWorkerIdOrderByShownAtDesc(principalService.currentUser().getId()).stream().map(PayCutResponse::from).toList();
  }

  /** The open ones, and what was decided in the last three months. The accounts admin needs it for the wages. */
  @Transactional(readOnly = true)
  public List<PayCutResponse> all() {
    return payCutRepository.findOpenOrDecidedSince(ShopTime.startOf(ShopTime.today().minusDays(DAYS_SHOWN))).stream().map(PayCutResponse::from).toList();
  }

  @Transactional
  public List<PayCutResponse> answer(UUID id, String answer) {
    User me = principalService.currentUser();
    PayCut cut = payCutRepository.findForUpdate(id).filter(one -> one.getWorker().getId().equals(me.getId())).orElseThrow(PayCutService::notFound);
    if (cut.getDecision() != null) {
      throw new BadRequestException("This is decided already.");
    }
    cut.setWorkerAnswer(answer.trim());
    cut.setAnsweredAt(Instant.now());
    payCutRepository.flush();
    notificationService.notifyOwner(MessageKind.decide, null, null, me.getFullName() + " has answered", PayCutResponse.from(cut).about() + ": " + Bangla.typed(cut.getWorkerAnswer()));
    return mine();
  }

  @Transactional
  public PayCutResponse decide(UUID id, PayCutDecisionRequest request) {
    PayCut cut = payCutRepository.findForUpdate(id).orElseThrow(PayCutService::notFound);
    if (cut.getDecision() != null) {
      throw new BadRequestException("This is decided already.");
    }
    if (cut.getAnsweredAt() == null) {
      throw new BadRequestException(cut.getWorker().getFullName() + " has not answered yet. Please talk to each other first.");
    }
    if (request.amount().compareTo(cut.getLossAmount()) > 0) {
      throw new BadRequestException("The shop has lost " + MoneyService.text(cut.getLossAmount()) + ". A cut cannot be more.");
    }
    if (request.amount().signum() > 0) {
      mustBeAllowed();
    }
    cut.setDecision(request.amount().signum() > 0 ? PayCut.Decision.cut : PayCut.Decision.no_cut);
    cut.setCutAmount(request.amount());
    cut.setDecisionText(request.text().trim());
    cut.setDecidedBy(principalService.currentUser());
    cut.setDecidedAt(Instant.now());
    payCutRepository.flush();
    String about = PayCutResponse.from(cut).about();
    notificationService.notifyUser(cut.getWorker(), MessageKind.wage, null, null, request.amount().signum() > 0 ? MoneyService.text(request.amount()) + " less at the next pay" : "Nothing is cut",
        about + ": " + Bangla.typed(cut.getDecisionText()));
    if (request.amount().signum() > 0) {
      notificationService.notifyAccounts(MessageKind.staff_pay, null, null, "Less pay for " + cut.getWorker().getFullName() + ": " + MoneyService.text(request.amount()), about + ": " + Bangla.typed(cut.getDecisionText()));
    }
    return PayCutResponse.from(cut);
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Not found");
  }
}
