package com.ironman.service;

import com.ironman.dto.claim.DecisionsResponse;
import com.ironman.dto.claim.ProblemResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.ProblemRepository;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What needs somebody today, and what needs the owner. */
@Service
@RequiredArgsConstructor
public class ProblemService {
  private final ProblemRepository problemRepository;
  private final LaundryOrderRepository orderRepository;
  private final IssueService issueService;
  private final PayCutService payCutService;
  private final MoneyService moneyService;

  @Transactional(readOnly = true)
  public List<ProblemResponse> all() {
    return problemRepository.findAll().stream().map(ProblemResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public DecisionsResponse forTheOwner() {
    List<LaundryOrder> asked = orderRepository.findAskingToPayLater();
    var money = moneyService.of(asked);
    // Paid in the meantime: there is nothing to decide any more
    return new DecisionsResponse(asked.stream().filter(order -> money.get(order.getId()).due().signum() > 0).map(order -> new DecisionsResponse.PayLater(order.getId(), order.getOrderNumber(), order.getCustomer().getFullName(),
        order.getCustomer().getPhone(), money.get(order.getId()).due().max(BigDecimal.ZERO), order.getPayLaterQuestion(), order.getPayLaterAskedBy().getFullName(),
        order.getPayLaterAskedAt())).toList(), issueService.open(), payCutService.all().stream().filter(cut -> cut.cut() == null).toList());
  }
}
