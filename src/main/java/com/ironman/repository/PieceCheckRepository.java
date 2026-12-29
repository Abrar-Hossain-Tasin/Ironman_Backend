package com.ironman.repository;

import com.ironman.model.CheckResult;
import com.ironman.model.PieceCheck;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface PieceCheckRepository extends JpaRepository<PieceCheck, Long> {

  Optional<PieceCheck> findByPieceIdAndRoundAndResultAndStruckAtIsNull(UUID piece, int round, CheckResult result);

  /** What this packer has sent back since then, the last one first. */
  @Query("""
      select c from PieceCheck c join fetch c.piece where c.checkedBy.id = ?1 and c.result = com.ironman.model.CheckResult.sent_back
      and c.struckAt is null and c.checkedAt > ?2 order by c.id desc""")
  List<PieceCheck> findSentBack(UUID packer, Instant since);

  @Query("""
      select c from PieceCheck c join fetch c.piece p join fetch p.order join fetch p.item i join fetch i.clothingType join fetch i.serviceCategory
      join fetch c.checkedBy where c.ironer.id = ?1 and c.businessDay = ?2 order by c.checkedAt desc, c.id desc""")
  List<PieceCheck> findOfDay(UUID ironer, LocalDate day);

  /** What one ironer has done on one day. */
  interface IronedOnADay {
    UUID getIroner();

    String getName();

    LocalDate getDay();

    /** Accepted, or sent back without the ironer's fault. */
    long getCounted();

    long getSentBack();

    BigDecimal getAmount();

    /** Counted, but the owner has not set a rate for this cloth type yet. */
    long getWithoutRate();
  }

  @NativeQuery("""
      select k.ironer_id as ironer, u.full_name as name, k.business_day as day, count(y.check_id) as counted,
        count(*) filter (where k.result = 'sent_back' and k.ironer_at_fault) as "sentBack", coalesce(sum(y.rate), 0) as amount,
        count(y.check_id) - count(y.rate) as "withoutRate"
      from piece_checks k join users u on u.id = k.ironer_id left join ironing_pay y on y.check_id = k.id
      where k.struck_at is null and k.business_day between ?1 and ?2 and (cast(?3 as uuid) is null or k.ironer_id = cast(?3 as uuid))
      group by 1, 2, 3 order by k.business_day desc, u.full_name""")
  List<IronedOnADay> count(LocalDate from, LocalDate until, UUID ironer);

  /** What is paid for one cloth type at one rate. */
  interface PaidForAType {
    UUID getIroner();

    String getClothing();

    long getPieces();

    BigDecimal getRate();
  }

  @NativeQuery("""
      select y.ironer_id as ironer, t.name as clothing, count(*) as pieces, y.rate as rate
      from ironing_pay y join clothing_types t on t.id = y.clothing_type_id
      where y.business_day between ?1 and ?2 and (cast(?3 as uuid) is null or y.ironer_id = cast(?3 as uuid))
      group by y.ironer_id, t.id, t.name, t.display_order, y.rate order by t.display_order, t.name, y.rate""")
  List<PaidForAType> countByType(LocalDate from, LocalDate until, UUID ironer);
}
