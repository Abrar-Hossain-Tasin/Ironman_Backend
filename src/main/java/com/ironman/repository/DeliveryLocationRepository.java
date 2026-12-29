package com.ironman.repository;

import com.ironman.model.DeliveryLocation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeliveryLocationRepository
        extends JpaRepository<DeliveryLocation, UUID> {

    /** He is still on the way to this customer, or at the door. Afterwards his place is nobody's business. */
    String ON_THE_ROAD = """
            exists (select 1 from Stop s where s.order = l.order and s.deliveryMan = l.deliveryMan
            and s.state in (com.ironman.model.StopState.on_the_way, com.ironman.model.StopState.arrived))""";

    Optional<DeliveryLocation> findByDeliveryManId(UUID deliveryManId);

    @Query("select l from DeliveryLocation l where l.order.id = ?1 and " + ON_THE_ROAD)
    Optional<DeliveryLocation> findOnTheRoad(UUID orderId);

    /** What the customer sees: only until he has arrived. */
    @Query("""
            select l from DeliveryLocation l where l.order.id = ?1 and exists (select 1 from Stop s where s.order = l.order
            and s.deliveryMan = l.deliveryMan and s.state = com.ironman.model.StopState.on_the_way)""")
    Optional<DeliveryLocation> findOnTheWay(UUID orderId);

    @Query("select l.id from DeliveryLocation l where " + ON_THE_ROAD)
    Set<UUID> findIdsOnTheRoad();

    @EntityGraph(attributePaths = {"deliveryMan", "order"})
    @Query("select l from DeliveryLocation l order by l.deliveryMan.fullName")
    List<DeliveryLocation> findAllWithNames();

    @Modifying
    @Query("delete from DeliveryLocation l where l.updatedAt < ?1")
    int deleteOld(Instant before);
}
