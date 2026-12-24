package com.ironman.repository;

import com.ironman.model.MessageState;
import com.ironman.model.OutboxMessage;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, UUID> {

  /** What can be sent now. Messages that somebody else is sending at this moment are left out ("skip locked"). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
  @Query("""
      select m from OutboxMessage m where m.state = com.ironman.model.MessageState.waiting
      and m.way <> com.ironman.model.MessageWay.call and m.nextTryAt <= ?1 order by m.nextTryAt, m.createdAt""")
  List<OutboxMessage> findReady(Instant now, Limit limit);

  @Modifying
  @Query("""
      update OutboxMessage m set m.state = com.ironman.model.MessageState.dropped
      where m.state = com.ironman.model.MessageState.waiting and m.dropAfter < ?1""")
  void dropWhatIsTooLate(Instant now);

  @EntityGraph(attributePaths = {"user", "order", "doneBy"})
  List<OutboxMessage> findByOrderIdOrderByCreatedAtDesc(UUID order);

  @EntityGraph(attributePaths = {"user", "order", "doneBy"})
  List<OutboxMessage> findByCreatedAtBetweenOrderByCreatedAtDesc(Instant from, Instant to, Limit limit);

  /** What did not arrive, and the customers who want a call. */
  @EntityGraph(attributePaths = {"user", "order", "doneBy"})
  @Query("""
      select m from OutboxMessage m where m.state = com.ironman.model.MessageState.failed
      or m.state = com.ironman.model.MessageState.waiting and m.way = com.ironman.model.MessageWay.call order by m.createdAt""")
  List<OutboxMessage> findForTheOffice();

  @Modifying
  @Query("delete from OutboxMessage m where m.createdAt < ?1 and m.state not in ?2")
  void deleteOld(Instant before, List<MessageState> stillNeeded);
}
