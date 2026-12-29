package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.JwtService;
import com.ironman.config.JwtService.PlaceKey;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.UnauthorizedException;
import com.ironman.config.ShopTime;
import com.ironman.dto.location.DayKeyResponse;
import com.ironman.dto.location.LaterPlacesRequest;
import com.ironman.dto.location.LocationResponse;
import com.ironman.model.GapReason;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Where the delivery men are now: on the way to a customer, and during the working hours always, if the owner wants that.
 * The owner also decides whether customers see it. The way of a whole day is in {@link WayService}.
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
  /** The app sends every 20 seconds at the latest, an open page every 30. */
  static final Duration FRESH = Duration.ofMinutes(5);

  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final SessionService sessionService;
  private final JwtService jwtService;
  private final NotificationService notificationService;
  private final DeliveryLocationRepository locationRepository;
  private final OrderAccess orderAccess;
  private final StopRepository stopRepository;
  private final TransactionTemplate transaction;
  private final SettingsService settingsService;
  private final WayService wayService;

  /** @param isOffice sees him also when customers do not */
  private record Watcher(SseEmitter page, boolean isOffice) {}

  /** @param place empty: it was made up */
  private record Seen(LocationResponse place, boolean byCustomers) {}

  private final Map<UUID, List<Watcher>> subscribers = new ConcurrentHashMap<>();

  /** From a page that is open. Without an order: the shop follows him now. */
  public LocationResponse updateMyLocation(LocationUpdateRequest request) {
    User me = principalService.currentUser();
    return show(transaction.execute(status -> {
      if (request.orderId() == null && !settingsService.numbers().isFollowedAt(Instant.now())) {
        throw new BadRequestException("Nobody is followed at this time.");
      }
      return save(me, request.orderId() == null ? whereHeGoes(me) : mine(request.orderId(), me, ON_THE_ROAD), request.place());
    }));
  }

  /** For the app, which goes on while the phone is in the pocket and no page is open. */
  @Transactional(readOnly = true)
  public PlaceKeyResponse keyForMyPhone(UUID orderId) {
    Stop stop = mine(orderId, principalService.currentUser(), ON_THE_WAY);
    Instant until = Instant.now().plus(LONGEST_WAY);
    return new PlaceKeyResponse(jwtService.generatePlaceKey(new PlaceKey(principalService.currentSessionId(), stop.getId()), until), until);
  }

  /** What the owner has decided. The key works a little longer than the working hours, for a visit that takes longer. */
  @Transactional(readOnly = true)
  public DayKeyResponse dayKeyForMyPhone() {
    var numbers = settingsService.numbers();
    boolean followed = numbers.isFollowingDeliveryMen() && WayService.canBeFollowed(principalService.currentUser());
    if (!followed || !numbers.isFollowedAt(Instant.now())) {
      return new DayKeyResponse(followed, numbers.getFollowFrom().toString(), numbers.getFollowUntil().toString(), numbers.isCustomersSeeDeliveryMan(), null, null);
    }
    Instant stopAt = ShopTime.at(ShopTime.today(), numbers.getFollowUntil()).plus(LONGEST_WAY);
    return new DayKeyResponse(true, numbers.getFollowFrom().toString(), numbers.getFollowUntil().toString(), numbers.isCustomersSeeDeliveryMan(),
        jwtService.generatePlaceKey(new PlaceKey(principalService.currentSessionId(), null), stopAt), stopAt);
  }

  /** A page says so. If places come from him anyway, he has only opened the website somewhere else. */
  @Transactional
  public void blocked(GapReason reason) {
    User me = principalService.currentUser();
    if (!wayService.isHeard(me)) {
      wayService.blocked(me, reason);
    }
  }

  @Transactional
  public void blockedWithKey(String text, GapReason reason) {
    wayService.blocked(manOf(keyIn(text)), reason);
  }

  @Transactional
  public void laterWithKey(String text, List<LaterPlacesRequest.Place> places) {
    wayService.recordLater(manOf(keyIn(text)), places);
  }

  /** "Not allowed" tells the phone to stop: he has arrived, the working hours are over, somebody else goes there now, or he has signed out. */
  public void updateWithKey(String text, PlaceRequest place) {
    show(transaction.execute(status -> {
      var key = keyIn(text);
      User man = manOf(key);
      if (key.stopId() == null) {
        Stop goesTo = whereHeGoes(man);
        boolean isOnTheWay = goesTo != null && ON_THE_WAY.contains(goesTo.getState());
        if (!isOnTheWay && !settingsService.numbers().isFollowedAt(Instant.now())) {
          throw over();
        }
        return save(man, goesTo, place);
      }
      Stop stop = stopRepository.findById(key.stopId())
          .filter(found -> ON_THE_WAY.contains(found.getState()) && found.getDeliveryMan().getId().equals(man.getId()))
          .orElseThrow(LocationService::over);
      return save(man, stop, place);
    }));
  }

  /**
   * Who is out there now, for the map of the office: only delivery men who still work here, and only a place that is fresh.
   * An older place says nothing about where he is now; his way of the day is on the page of the owner.
   */
  @Transactional(readOnly = true)
  public List<LocationResponse> allLocations() {
    Set<UUID> onTheRoad = locationRepository.findIdsOnTheRoad();
    Set<UUID> delivering = rightsService.whoDo(Right.DELIVER).stream().map(User::getId).collect(Collectors.toSet());
    Instant freshSince = Instant.now().minus(FRESH);
    return locationRepository.findAllWithNames().stream()
        .filter(place -> delivering.contains(place.getDeliveryMan().getId()) && place.getUpdatedAt().isAfter(freshSince))
        .map(place -> LocationResponse.from(place, onTheRoad.contains(place.getId()))).toList();
  }

  @Transactional(readOnly = true)
  public LocationResponse locationForOrder(UUID orderId) {
    orderAccess.load(orderId);
    return placeFor(orderId, isOffice()).map(place -> LocationResponse.from(place, true))
        .orElseThrow(() -> new NotFoundException("No live location available for this order yet"));
  }

  @Transactional(readOnly = true)
  public SseEmitter subscribeToOrder(UUID orderId) {
    orderAccess.load(orderId);

    var emitter = new SseEmitter(30 * 60 * 1000L);
    var watcher = new Watcher(emitter, isOffice());
    subscribers.computeIfAbsent(orderId, key -> new CopyOnWriteArrayList<>()).add(watcher);

    Runnable remove = () -> {
      var list = subscribers.get(orderId);
      if (list != null) {
        list.remove(watcher);
      }
    };
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError(error -> remove.run());

    try {
      // The answer begins at once, not only with the first place
      emitter.send(SseEmitter.event().comment("open"));
      var last = placeFor(orderId, watcher.isOffice());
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
    subscribers.values().forEach(list -> list.forEach(watcher -> watcher.page().complete()));
  }

  /** The office sees him also at the door. A customer sees him only on the way, and only if the owner wants it. */
  private Optional<DeliveryLocation> placeFor(UUID orderId, boolean isOffice) {
    if (isOffice) {
      return locationRepository.findOnTheRoad(orderId);
    }
    return settingsService.numbers().isCustomersSeeDeliveryMan() ? locationRepository.findOnTheWay(orderId) : Optional.empty();
  }

  private boolean isOffice() {
    return principalService.may(Right.PLAN_WORK);
  }

  private PlaceKey keyIn(String text) {
    return jwtService.placeKey(text).orElseThrow(LocationService::over);
  }

  private User manOf(PlaceKey key) {
    return sessionService.stillSignedIn(key.sessionId()).map(UserSession::getUser)
        .filter(user -> rightsService.of(user).contains(Right.DELIVER)).orElseThrow(LocationService::over);
  }

  /** Null: to nobody now. */
  private Stop whereHeGoes(User man) {
    return stopRepository.findFirstByDeliveryManIdAndStateInOrderByOnTheWayAtDesc(man.getId(), ON_THE_ROAD).orElse(null);
  }

  private Stop mine(UUID orderId, User man, Set<StopState> states) {
    return stopRepository.findFirstByOrderIdAndDeliveryManIdAndStateIn(orderId, man.getId(), states)
        .orElseThrow(() -> new BadRequestException("The place is only shared for a visit that you are on the way to."));
  }

  private static UnauthorizedException over() {
    return new UnauthorizedException("Your place is not needed any more.");
  }

  /** @param stop null: he is not on the way to anybody */
  private Seen save(User man, Stop stop, PlaceRequest place) {
    var numbers = settingsService.numbers();
    if (place.isFake()) {
      wayService.blocked(man, GapReason.fake);
      return new Seen(null, false);
    }
    wayService.record(man, place, Instant.now());
    DeliveryLocation row = locationRepository.findByDeliveryManId(man.getId()).orElseGet(DeliveryLocation::new);
    row.setDeliveryMan(man);
    row.setOrder(stop == null ? null : stop.getOrder());
    row.setLatitude(place.latitude());
    row.setLongitude(place.longitude());
    row.setAccuracy(place.accuracy());
    row.setUpdatedAt(Instant.now());
    if (stop != null && numbers.isCustomersSeeDeliveryMan() && isNear(stop, place)) {
      tellThatHeIsNear(stop);
    }
    boolean byCustomers = numbers.isCustomersSeeDeliveryMan() && stop != null && stop.getState() == StopState.on_the_way;
    return new Seen(LocationResponse.from(locationRepository.save(row), stop != null), byCustomers);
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
  private LocationResponse show(Seen seen) {
    var place = seen.place();
    var list = place == null || place.orderId() == null ? null : subscribers.get(place.orderId());
    if (list == null || list.isEmpty()) {
      return place;
    }
    var dead = new ArrayList<Watcher>();
    for (var watcher : list) {
      if (!watcher.isOffice() && !seen.byCustomers()) {
        continue;
      }
      try {
        watcher.page().send(SseEmitter.event().name("location").data(place));
      } catch (Exception ex) {
        dead.add(watcher);
      }
    }
    list.removeAll(dead);
    return place;
  }
}
