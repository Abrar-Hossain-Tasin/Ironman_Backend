package com.ironman.repository;

import com.ironman.model.PhoneAction;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface PhoneActionRepository extends Repository<PhoneAction, UUID> {
  Optional<PhoneAction> findById(UUID id);

  /** Waits if the same tap is being saved at this moment. Gives 0 if it is saved already. */
  @Modifying
  @Query(nativeQuery = true, value = """
      insert into client_actions (id, user_id, action, order_id, stop_id, done_at) values (?1, ?2, ?3, ?4, ?5, ?6)
      on conflict (id) do nothing""")
  int saveOnce(UUID id, UUID user, String action, UUID order, UUID stop, Instant doneAt);
}
