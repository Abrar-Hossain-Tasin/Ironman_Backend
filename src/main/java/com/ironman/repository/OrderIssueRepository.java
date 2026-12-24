package com.ironman.repository;

import com.ironman.model.IssueStatus;
import com.ironman.model.OrderIssue;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderIssueRepository extends JpaRepository<OrderIssue, UUID> {
  List<OrderIssue> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

  List<OrderIssue> findAllByOrderByCreatedAtDesc();

  List<OrderIssue> findByStatusOrderByCreatedAtDesc(IssueStatus status);

  List<OrderIssue> findByReportedByIdOrderByCreatedAtDesc(UUID reportedById);

  /** Bulk: how many open/in_review issues does each of these customers have? */
  default List<Object[]> openIssueCountsByReporters(Collection<UUID> reporterIds) {
    return countsByReporters(reporterIds, List.of(IssueStatus.open, IssueStatus.in_review));
  }

  @Query(
      "select i.reportedBy.id, count(i) from OrderIssue i "
          + "where i.reportedBy.id in ?1 and i.status in ?2 group by i.reportedBy.id")
  List<Object[]> countsByReporters(Collection<UUID> reporterIds, Collection<IssueStatus> statuses);
}
