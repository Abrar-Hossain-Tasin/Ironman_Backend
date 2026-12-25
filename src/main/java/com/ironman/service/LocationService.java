package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.location.LocationResponse;
import com.ironman.dto.location.LocationUpdateRequest;
import com.ironman.model.DeliveryLocation;
import com.ironman.model.LaundryOrder;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.repository.DeliveryLocationRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.StopRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Slf4j
@Service
@RequiredArgsConstructor
public class LocationService {

    private static final Set<StopState> ON_THE_ROAD = EnumSet.of(StopState.on_the_way, StopState.arrived);

    private final PrincipalService principalService;
    private final DeliveryLocationRepository locationRepository;
    private final LaundryOrderRepository orderRepository;
    private final OrderAccess orderAccess;
    private final StopRepository stopRepository;

    private final Map<UUID, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    @Transactional
    public LocationResponse updateMyLocation(LocationUpdateRequest req) {
        User me = principalService.currentUser();

        DeliveryLocation loc = locationRepository.findByDeliveryManId(me.getId())
                .orElseGet(() -> {
                    var next = new DeliveryLocation();
                    next.setDeliveryMan(me);
                    return next;
                });

        LaundryOrder order = null;
        if (req.orderId() != null) {
            order = orderRepository.findById(req.orderId())
                    .orElseThrow(() -> new NotFoundException("Order not found"));
            if (!stopRepository.existsByOrderIdAndDeliveryManIdAndStateIn(order.getId(), me.getId(), ON_THE_ROAD)) {
                throw new BadRequestException("The place is only shared for a visit that you are on the way to.");
            }
        }

        loc.setLatitude(req.latitude());
        loc.setLongitude(req.longitude());
        loc.setAccuracy(req.accuracy());
        loc.setUpdatedAt(Instant.now());
        loc.setOrder(order);

        loc = locationRepository.save(loc);
        LocationResponse response = LocationResponse.from(loc);

        if (order != null) {
            pushToSubscribers(order.getId(), response);
        }

        return response;
    }

    @Transactional(readOnly = true)
    public List<LocationResponse> allLocations() {
        return locationRepository.findAll().stream()
                .map(LocationResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public LocationResponse locationForOrder(UUID orderId) {
        orderAccess.load(orderId);
        return locationRepository.findByOrderId(orderId)
                .map(LocationResponse::from)
                .orElseThrow(() -> new NotFoundException(
                        "No live location available for this order yet"));
    }

    @Transactional(readOnly = true)
    public SseEmitter subscribeToOrder(UUID orderId) {
        orderAccess.load(orderId);

        var emitter = new SseEmitter(30 * 60 * 1000L);
        subscribers.computeIfAbsent(orderId, key -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable remove = () -> {
            var list = subscribers.get(orderId);
            if (list != null) {
                list.remove(emitter);
            }
        };
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());

        try {
            // The answer begins at once, not only with the first place
            emitter.send(SseEmitter.event().comment("open"));
            var last = locationRepository.findByOrderId(orderId);
            if (last.isPresent()) {
                emitter.send(SseEmitter.event().name("location").data(LocationResponse.from(last.get())));
            }
        } catch (Exception gone) {
            remove.run();
        }

        return emitter;
    }

    /** When the backend stops. Otherwise every page that shows a delivery man would hold it up for 30 seconds. */
    @EventListener(ContextClosedEvent.class)
    public void endStreams() {
        subscribers.values().forEach(list -> list.forEach(SseEmitter::complete));
    }

    private void pushToSubscribers(UUID orderId, LocationResponse payload) {
        var list = subscribers.get(orderId);
        if (list == null || list.isEmpty()) {
            return;
        }

        var dead = new ArrayList<SseEmitter>();
        for (var emitter : list) {
            try {
                emitter.send(SseEmitter.event().name("location").data(payload));
            } catch (Exception ex) {
                dead.add(emitter);
            }
        }
        list.removeAll(dead);
    }
}
