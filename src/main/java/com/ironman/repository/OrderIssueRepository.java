package com.ironman.repository;

import com.ironman.model.IssueStatus;
import com.ironman.model.OrderIssue;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderIssueRepository extends JpaRepository<OrderIssue, UUID> {
  List<OrderIssue> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

  /** The open ones first, by the time of the answer that was promised. */
  @Query("""
      select i from OrderIssue i where i.status in ?1 or i.resolvedAt >= ?2
      order by case when i.status in ?1 then 0 else 1 end, case when i.status in ?1 then i.answerDueAt end, i.resolvedAt desc""")
  List<OrderIssue> findOpenOrSince(Collection<IssueStatus> open, Instant since);

  @Query("select i from OrderIssue i where i.order.customer.id = ?1 order by i.createdAt desc")
  List<OrderIssue> findOfCustomer(UUID customer);

  Optional<OrderIssue> findFirstByPieceIdOrderByCreatedAtDesc(UUID piece);

  @Query("select i.order.id from OrderIssue i where i.id = ?1")
  Optional<UUID> findOrderOf(UUID issue);

  @Query("select coalesce(sum(r.amount), 0) from Refund r where r.issueId = ?1 and r.status <> com.ironman.model.RefundStatus.failed")
  BigDecimal sumPaid(UUID issue);

  /** The owner has promised money, and it is not paid yet. */
  @Query("""
      select i from OrderIssue i join fetch i.order o join fetch o.customer where i.status = com.ironman.model.IssueStatus.resolved
      and i.solution = com.ironman.model.ClaimSolution.money and i.withdrawnAt is null
      and i.decidedAmount > (select coalesce(sum(r.amount), 0) from Refund r where r.issueId = i.id and r.status <> com.ironman.model.RefundStatus.failed)
      order by i.resolvedAt""")
  List<OrderIssue> findToPay();

  /** Bulk: how many reports are open for each of these customers? */
  @Query("select i.order.customer.id, count(i) from OrderIssue i where i.order.customer.id in ?1 and i.status in ?2 group by i.order.customer.id")
  List<Object[]> countsByCustomers(Collection<UUID> customers, Collection<IssueStatus> statuses);
}
