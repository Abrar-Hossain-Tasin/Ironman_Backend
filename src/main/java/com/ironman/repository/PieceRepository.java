package com.ironman.repository;

import com.ironman.model.Piece;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;

public interface PieceRepository extends JpaRepository<Piece, UUID> {

  interface Place {
    String getPlace();

    UUID getPerson();
  }

  /** Where a piece is now, and who has it. The view knows it for all pieces. */
  @NativeQuery("select place, person_id as person from piece_places where piece_id = ?1")
  Place findPlace(UUID piece);

  /** So many pieces of one order are at one place, with one person. */
  interface AtAPlace {
    String getPlace();

    UUID getPerson();

    String getName();

    UUID getOrder();

    String getNumber();

    long getPieces();

    String getWhat();
  }

  /** All pieces that were collected and are not yet returned. */
  @NativeQuery("""
      select w.place, w.person_id as person, u.full_name as name, o.id as "order", o.order_number as number, count(*) as pieces,
        string_agg(distinct c.name, ', ') as what
      from piece_places w join orders o on o.id = w.order_id join order_items i on i.id = w.order_item_id join clothing_types c on c.id = i.clothing_type_id
      left join users u on u.id = w.person_id
      where w.place not in ('with_customer', 'not_handed_over') and o.status not in ('closed', 'cancelled')
      group by 1, 2, 3, 4, 5 order by o.order_number""")
  List<AtAPlace> findAllPlaces();

  /** The same for some orders. */
  @NativeQuery("""
      select w.place, w.person_id as person, u.full_name as name, o.id as "order", o.order_number as number, count(*) as pieces,
        string_agg(distinct c.name, ', ') as what
      from piece_places w join orders o on o.id = w.order_id join order_items i on i.id = w.order_item_id join clothing_types c on c.id = i.clothing_type_id
      left join users u on u.id = w.person_id
      where w.order_id in (?1) and w.place not in ('with_customer', 'not_handed_over') and o.status not in ('closed', 'cancelled')
      group by 1, 2, 3, 4, 5 order by w.place, name""")
  List<AtAPlace> findPlacesOf(Collection<UUID> orders);

  /** The next tag of the box that is on no piece. */
  @NativeQuery("select next_tag()")
  int nextTag();

  /** Empty: neither cleaned nor ironed yet. */
  @NativeQuery("select work_began_at(?1)")
  Instant findWorkBeganAt(UUID piece);

  /** Missing for so long that they count as lost, by the settings of their order. */
  @NativeQuery("""
      select p.id from pieces p join orders o on o.id = p.order_id join shop_settings s on s.version = o.settings_version
      where p.mark = 'missing' and p.missing_since + make_interval(hours => s.search_hours) <= ?1 order by p.missing_since""")
  List<UUID> findLost(Instant now);

  @NativeQuery("select id from pieces where tag_number = ?1 and accepted_at is null")
  Optional<UUID> findIdByTag(int tag);

  /** The tag is free again. Whose piece had it last? */
  @NativeQuery("select id from pieces where tag_number = ?1 and accepted_at is not null order by accepted_at desc limit 1")
  Optional<UUID> findLastWithTag(int tag);
}
