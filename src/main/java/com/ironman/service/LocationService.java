package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.JwtService;
import com.ironman.config.JwtService.PlaceKey;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.UnauthorizedException;
import com.ironman.dto.location.LocationResponse;
import com.ironman.dto.location.LocationUpdateRequest;
import com.ironman.dto.location.PlaceKeyResponse;
import com.ironman.dto.location.PlaceRequest;
import com.ironman.model.ContactWay;
import com.ironman.model.DeliveryLocation;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.model.UserSession;
import com.ironman.repository.DeliveryLocationRepository;
import com.ironman.repository.StopRepository;
import java.math.BigDecimal;
import java.time.Duration;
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
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Where a delivery man is while he is on the way to a customer. Only his newest place is kept, never the way that he took,
 * and in the night it is deleted.
 */
@Service
@RequiredArgsConstructor
public class LocationService {
  private static final Set<StopState> ON_THE_WAY = EnumSet.of(StopState.on_the_way);
  private static final Set<StopState> ON_THE_ROAD = EnumSet.of(StopState.on_the_way, StopState.arrived);
  /** The phone stops then at the latest, if nobody ever says that the visit is over. */
  private static final Duration LONGEST_WAY = Duration.ofHours(3);
  private static final double NEAR_IN_METRES = 500;
  /** A phone in a house guesses, and then nobody is told that he is near. */
  private static final BigDecimal GUESSED = BigDecimal.valueOf(200);
  /** Who starts around the corner: the customer has only just read that he is on the way. */
  private static final Duration JUST_LEFT = Duration.ofMinutes(2);

  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final SessionService sessionService;
  private final JwtService jwtService;
  private final NotificationService notificationService;
  private final DeliveryLocationRepository locationRepository;
  private final OrderAccess orderAccess;
  private final StopRepository stopRepository;
  private final TransactionTemplate transaction;

  private final Map<UUID, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();

  /** From a page that is open. */
  public LocationResponse updateMyLocation(LocationUpdateRequest request) {
    User me = principalService.currentUser();
    return show(transaction.execute(status -> save(me, mine(request.orderId(), me, ON_THE_ROAD), request.place())));
  }

  /** For the app, which goes on while the phone is in the pocket and no page is open. */
  @Transactional(readOnly = true)
  public PlaceKeyResponse keyForMyPhone(UUID orderId) {
    Stop stop = mine(orderId, principalService.currentUser(), ON_THE_WAY);
    Instant until = Instant.now().plus(LONGEST_WAY);
    return new PlaceKeyResponse(jwtService.generatePlaceKey(new PlaceKey(principalService.currentSessionId(), stop.getId()), until), until);
  }

  /** "Not allowed" tells the phone to stop: he has arrived, somebody else goes there now, or he has signed out. */
  public void updateWithKey(String text, PlaceRequest place) {
    show(transaction.execute(status -> {
      var key = jwtService.placeKey(text).orElseThrow(LocationService::over);
      User man = sessionService.stillSignedIn(key.sessionId()).map(UserSession::getUser)
          .filter(user -> rightsService.of(user).contains(Right.DELIVER)).orElseThrow(LocationService::over);
      Stop stop = stopRepository.findById(key.stopId())
          .filter(found -> ON_THE_WAY.contains(found.getState()) && found.getDeliveryMan().getId().equals(man.getId()))
          .orElseThrow(LocationService::over);
      return save(man, stop, place);
    }));
  }

  /** Everybody's newest place of today, for the map of the office. */
  @Transactional(readOnly = true)
  public List<LocationResponse> allLocations() {
    Set<UUID> onTheRoad = locationRepository.findIdsOnTheRoad();
    return locationRepository.findAllWithNames().stream()
        .map(place -> LocationResponse.from(place, onTheRoad.contains(place.getId()))).toList();
  }

  @Transactional(readOnly = true)
  public LocationResponse locationForOrder(UUID orderId) {
    orderAccess.load(orderId);
    return locationRepository.findOnTheRoad(orderId).map(place -> LocationResponse.from(place, true))
        .orElseThrow(() -> new NotFoundException("No live location available for this order yet"));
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
      var last = locationRepository.findOnTheRoad(orderId);
      if (last.isPresent()) {
        emitter.send(SseEmitter.event().name("location").data(LocationResponse.from(last.get(), true)));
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

  private Stop mine(UUID orderId, User man, Set<StopState> states) {
    return stopRepository.findFirstByOrderIdAndDeliveryManIdAndStateIn(orderId, man.getId(), states)
        .orElseThrow(() -> new BadRequestException("The place is only shared for a visit that you are on the way to."));
  }

  private static UnauthorizedException over() {
    return new UnauthorizedException("You are not on the way to this visit any more.");
  }

  private LocationResponse save(User man, Stop stop, PlaceRequest place) {
    DeliveryLocation row = locationRepository.findByDeliveryManId(man.getId()).orElseGet(DeliveryLocation::new);
    row.setDeliveryMan(man);
    row.setOrder(stop.getOrder());
    row.setLatitude(place.latitude());
    row.setLongitude(place.longitude());
    row.setAccuracy(place.accuracy());
    row.setUpdatedAt(Instant.now());
    if (isNear(stop, place)) {
      tellThatHeIsNear(stop);
    }
    return LocationResponse.from(locationRepository.save(row), true);
  }

  private static boolean isNear(Stop stop, PlaceRequest place) {
    return stop.getState() == StopState.on_the_way && stop.getLatitude() != null && stop.getLongitude() != null
        && (place.accuracy() == null || place.accuracy().compareTo(GUESSED) <= 0)
        && metres(stop.getLatitude(), stop.getLongitude(), place.latitude(), place.longitude()) <= NEAR_IN_METRES;
  }

  /** Once on every way. Who wants calls gets one from him. */
  private void tellThatHeIsNear(Stop stop) {
    LaundryOrder order = stop.getOrder();
    if (stop.getContactWay() == ContactWay.call || stop.getOnTheWayAt().isAfter(Instant.now().minus(JUST_LEFT))
        || notificationService.wasTold(order, MessageKind.near, stop.getOnTheWayAt())) {
      return;
    }
    notificationService.notifyUser(order.getCustomer(), MessageKind.near, order, null,
        stop.getDeliveryMan().getFullName() + " is almost at your door",
        (stop.getKind() == StopKind.pickup ? "To collect the clothes of " : "To bring back ") + order.getOrderNumber()
            + ". Less than 500 metres to go.");
  }

  /** As the crow flies. Within a city the earth is flat enough for this. */
  static double metres(BigDecimal latitude, BigDecimal longitude, BigDecimal otherLatitude, BigDecimal otherLongitude) {
    double oneDegree = 111_195;
    double north = otherLatitude.subtract(latitude).doubleValue() * oneDegree;
    double east = otherLongitude.subtract(longitude).doubleValue() * oneDegree * Math.cos(Math.toRadians(latitude.doubleValue()));
    return Math.hypot(north, east);
  }

  /** After it is saved: a slow page of a customer must not hold up the database. */
  private LocationResponse show(LocationResponse place) {
    var list = subscribers.get(place.orderId());
    if (list == null || list.isEmpty()) {
      return place;
    }
    var dead = new ArrayList<SseEmitter>();
    for (var emitter : list) {
      try {
        emitter.send(SseEmitter.event().name("location").data(place));
      } catch (Exception ex) {
        dead.add(emitter);
      }
    }
    list.removeAll(dead);
    return place;
  }
}
