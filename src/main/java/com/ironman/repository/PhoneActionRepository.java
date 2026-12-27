package com.ironman.repository;

import com.ironman.model.PhoneAction;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PhoneActionRepository extends JpaRepository<PhoneAction, UUID> {

  /** Waits if the same tap is being saved at this moment. Gives 0 if it is saved already. */
  @Modifying
  @Query(nativeQuery = true, value = """
      insert into client_actions (id, user_id, action, order_id, stop_id, done_at) values (?1, ?2, ?3, ?4, ?5, ?6)
      on conflict (id) do nothing""")
  int saveOnce(UUID id, UUID user, String action, UUID order, UUID stop, Instant doneAt);

  @EntityGraph(attributePaths = {"user", "order", "stop"})
  @Query("select a from PhoneAction a where a.toCheck is not null and a.settledAt is null order by a.receivedAt")
  List<PhoneAction> findToCheck();

  @Query("select a from PhoneAction a where a.stop.id = ?1 and a.user.id = ?2 and a.action = ?3 and a.wasDone = false and a.toCheck is not null and a.settledAt is null")
  List<PhoneAction> findRefused(UUID stop, UUID user, String action);

  /** Clothes that he collected, and the order does not know it. They are his until the office has looked at it. */
  @EntityGraph(attributePaths = "order")
  @Query("select a from PhoneAction a where a.user.id = ?1 and a.action = 'door_count' and a.stop is not null and a.wasDone = false and a.settledAt is null order by a.doneAt")
  List<PhoneAction> findBagsWithoutAnOrder(UUID user);

  interface Waiting {
    UUID getPerson();

    long getCount();
  }

  @Query("select a.user.id as person, count(a) as count from PhoneAction a where a.toCheck is not null and a.settledAt is null group by a.user.id")
  List<Waiting> countToCheck();

  /** Taps that did their work are only needed as long as a phone could send them again. */
  @Modifying
  @Query("delete from PhoneAction a where a.toCheck is null and a.receivedAt < ?1 or a.settledAt < ?2")
  int deleteOld(Instant doneBefore, Instant settledBefore);
}
