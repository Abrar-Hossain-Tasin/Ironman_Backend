package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.location.LaterPlacesRequest;
import com.ironman.dto.location.PlaceRequest;
import com.ironman.dto.location.WayResponse;
import com.ironman.dto.location.WayResponse.Gap;
import com.ironman.dto.location.WayResponse.Point;
import com.ironman.dto.location.WayResponse.Stay;
import com.ironman.dto.location.WayResponse.Visit;
import com.ironman.dto.location.WayRuleRequest;
import com.ironman.dto.location.WaysResponse;
import com.ironman.model.GapReason;
import com.ironman.model.MessageKind;
import com.ironman.model.ShopSettings;
import com.ironman.model.Stop;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.model.WayGap;
import com.ironman.model.WayPoint;
import com.ironman.repository.StopRepository;
import com.ironman.repository.UserRepository;
import com.ironman.repository.WayGapRepository;
import com.ironman.repository.WayPointRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where the delivery men were during the working hours, for how long they stood in one place, and when nobody knows it. Only
 * if the owner wants it, never outside the hours that the owner has set, and for 30 days.
 */
@Service
@RequiredArgsConstructor
public class WayService {
  private static final int KEPT_DAYS = 30;

  /** Who stands still needs only one point a minute. */
  private static final Duration ONE_A_MINUTE = Duration.ofSeconds(60);
  private static final double MOVED_IN_METRES = 40;
  /** A worse one says that the phone is alive, and not where it is. */
  private static final BigDecimal GUESSED = BigDecimal.valueOf(200);

  /** Satellites are not exact, and he walks around a little. */
  private static final double SAME_PLACE_IN_METRES = 80;
  private static final double AT_THE_CUSTOMER_IN_METRES = 200;

  private static final Duration HEARD = Duration.ofMinutes(2);

  /** So long nothing may come before the day has a hole. */
  private static final Duration HOLE = Duration.ofMinutes(10);
  /** A tunnel or a lift is no reason for a message. */
  private static final Duration SILENCE = Duration.ofMinutes(20);
  /** Who switches it off and on all the time gives only one message in this time. */
  private static final Duration BETWEEN_MESSAGES = Duration.ofMinutes(15);

  private final WayPointRepository points;
  private final WayGapRepository gaps;
  private final StopRepository stops;
  private final UserRepository users;
  private final SettingsService settingsService;
  private final RightsService rightsService;
  private final NotificationService notificationService;

  /** An owner who drives too has nobody who would ask. */
  static boolean canBeFollowed(User man) {
    return man.getRole() != UserRole.owner;
  }

  // ── What comes from the phones ───────────────────────────────────────────────

  /** Outside the working hours nothing is written down. */
  void record(User man, PlaceRequest place, Instant now) {
    if (!settingsService.numbers().isFollowedAt(now) || !canBeFollowed(man)) {
      return;
    }
    gaps.findByDeliveryManIdAndEndedAtIsNull(man.getId()).ifPresent(gap -> gap.setEndedAt(now));
    var last = points.findFirstByDeliveryManIdOrderByFoundAtDesc(man.getId()).orElse(null);
    var next = new WayPoint(man, place.latitude(), place.longitude(), place.accuracy(), now);
    if (isWorthKeeping(last, next)) {
      points.save(next);
    }
  }

  /** Without internet he is not to blame: what the phone has kept fills the hole. */
  void recordLater(User man, List<LaterPlacesRequest.Place> places) {
    Instant now = Instant.now();
    var numbers = settingsService.numbers();
    if (!canBeFollowed(man) || !numbers.isFollowingDeliveryMen()) {
      return;
    }
    WayPoint last = null;
    for (var place : places.stream().sorted(Comparator.comparingInt(LaterPlacesRequest.Place::secondsAgo).reversed()).toList()) {
      Instant foundAt = now.minusSeconds(place.secondsAgo());
      var next = new WayPoint(man, place.latitude(), place.longitude(), place.accuracy(), foundAt);
      if (numbers.isFollowedAt(foundAt) && !foundAt.isBefore(numbers.getFollowingSince()) && isWorthKeeping(last, next)) {
        last = points.save(next);
      }
    }
  }

  private static boolean isWorthKeeping(WayPoint last, WayPoint next) {
    return last == null || !next.getFoundAt().isBefore(last.getFoundAt().plus(ONE_A_MINUTE))
        || isExact(next) && metres(last, next.getLatitude(), next.getLongitude()) >= MOVED_IN_METRES;
  }

  /** A place came only a moment ago. */
  boolean isHeard(User man) {
    return points.findFirstByDeliveryManIdOrderByFoundAtDesc(man.getId()).filter(last -> last.getFoundAt().isAfter(Instant.now().minus(HEARD))).isPresent();
  }

  /** The phone says itself that it gives no place any more. */
  void blocked(User man, GapReason reason) {
    Instant now = Instant.now();
    if (!settingsService.numbers().isFollowedAt(now) || !canBeFollowed(man)) {
      return;
    }
    var open = gaps.findByDeliveryManIdAndEndedAtIsNull(man.getId()).orElse(null);
    if (open == null) {
      open(man, reason, now, now);
    } else if (open.getReason() != reason && reason != GapReason.silent) {
      open.setReason(reason); // the office knows about the hole already, and the page now says why
    }
  }

  // ── Silence ──────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<UUID> whoIsFollowedNow() {
    return settingsService.numbers().isFollowedAt(Instant.now())
        ? rightsService.whoDo(Right.DELIVER).stream().filter(WayService::canBeFollowed).map(User::getId).toList() : List.of();
  }

  /** Who has no visits today and has not sent anything has a day off. */
  @Transactional
  public void lookForSilence(UUID id) {
    Instant now = Instant.now();
    if (gaps.findByDeliveryManIdAndEndedAtIsNull(id).isPresent()) {
      return;
    }
    LocalDate today = ShopTime.today();
    var last = points.findFirstByDeliveryManIdOrderByFoundAtDesc(id).map(WayPoint::getFoundAt).filter(moment -> !moment.isBefore(ShopTime.startOf(today))).orElse(null);
    Instant since = last == null ? firstVisit(visits(id, today), today, settingsService.numbers()) : last;
    if (since != null && since.plus(SILENCE).isBefore(now)) {
      open(users.getReferenceById(id), GapReason.silent, since, now);
    }
  }

  private void open(User man, GapReason reason, Instant since, Instant now) {
    var gap = new WayGap();
    gap.setDeliveryMan(man);
    gap.setReason(reason);
    gap.setBeganAt(since);
    boolean isTold = gaps.existsByDeliveryManIdAndToldAtAfter(man.getId(), now.minus(BETWEEN_MESSAGES));
    gap.setToldAt(isTold ? null : now);
    gaps.saveAndFlush(gap);
    if (!isTold) {
      String why = switch (reason) {
        case switched_off -> "The location of the phone is switched off.";
        case not_allowed -> "The app may not read the location any more.";
        case fake -> "Another app on the phone makes up the location.";
        case silent -> "Nothing comes from the phone. It has no internet, it is off, or the app is closed.";
      };
      notificationService.notifyAdmins(MessageKind.no_place, null, man.getId(), "No location from " + man.getFullName(),
          why + "\nSince " + ShopTime.textWithTime(since) + ".");
    }
  }

  // ── What the owner sees ──────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public WaysResponse day(LocalDate wanted) {
    LocalDate day = mayBeSeen(wanted);
    var numbers = settingsService.numbers();
    Set<UUID> delivers = rightsService.whoDo(Right.DELIVER).stream().filter(WayService::canBeFollowed).map(User::getId).collect(Collectors.toSet());
    var men = users.findAllById(Stream.concat(delivers.stream(), points.findWhoWasFollowed(ShopTime.startOf(day), ShopTime.startOf(day.plusDays(1))).stream()).distinct().toList());
    return new WaysResponse(
        new WaysResponse.Rule(numbers.isCustomersSeeDeliveryMan(), numbers.isFollowingDeliveryMen(), numbers.getFollowFrom().toString(), numbers.getFollowUntil().toString(), numbers.getStandingMinutes()),
        day, firstDay(),
        // Who does not deliver any more is in the list only for the days on which he did, and at its end
        men.stream().sorted(Comparator.comparing((User man) -> !delivers.contains(man.getId())).thenComparing(User::getFullName)).map(man -> {
          var way = way(man, day, numbers);
          return new WaysResponse.Man(man.getId(), man.getFullName(), way.points().isEmpty() ? null : way.points().get(way.points().size() - 1).at(),
              way.stays().stream().filter(stay -> stay.visit() == null).mapToLong(Stay::minutes).sum(), way.gaps().stream().mapToLong(Gap::minutes).sum());
        }).toList(),
        settingsService.changes(Set.of("customers_see", "following", "follow_hours", "standing_minutes")));
  }

  @Transactional(readOnly = true)
  public WayResponse way(UUID deliveryMan, LocalDate wanted) {
    User man = users.findById(deliveryMan).filter(user -> user.getRole() != UserRole.customer).orElseThrow(() -> new NotFoundException("Delivery man not found"));
    return way(man, mayBeSeen(wanted), settingsService.numbers());
  }

  @Transactional
  public WaysResponse changeRule(WayRuleRequest request) {
    if (!request.from().isBefore(request.until())) {
      throw new BadRequestException("The working hours have to end later than they begin, on the same day.");
    }
    settingsService.change(request.reason(), next -> {
      next.setCustomersSeeDeliveryMan(request.customersSee());
      if (next.isFollowingDeliveryMen() != request.following()) {
        next.setFollowingSince(request.following() ? Instant.now() : null);
      }
      next.setFollowingDeliveryMen(request.following());
      next.setFollowFrom(request.from());
      next.setFollowUntil(request.until());
      next.setStandingMinutes(request.standingMinutes());
    });
    return day(null);
  }

  /** In the night. */
  void deleteOld() {
    points.deleteOld(ShopTime.startOf(firstDay()));
    gaps.endAll(Instant.now());
    gaps.deleteOld(ShopTime.startOf(firstDay()));
  }

  private static LocalDate firstDay() {
    return ShopTime.today().minusDays(KEPT_DAYS);
  }

  private static LocalDate mayBeSeen(LocalDate wanted) {
    LocalDate day = wanted == null ? ShopTime.today() : wanted;
    if (day.isAfter(ShopTime.today())) {
      throw new BadRequestException("This day has not come yet. Please choose today or an earlier day.");
    }
    if (day.isBefore(firstDay())) {
      throw new BadRequestException("Only the last 30 days are kept.");
    }
    return day;
  }

  private WayResponse way(User man, LocalDate day, ShopSettings numbers) {
    Instant morning = ShopTime.startOf(day);
    Instant night = ShopTime.startOf(day.plusDays(1));
    var all = points.findWay(man.getId(), morning, night);
    var told = gaps.findOfDay(man.getId(), morning, night);
    if (all.isEmpty() && told.isEmpty()) {
      return new WayResponse(man.getId(), man.getFullName(), List.of(), List.of(), List.of());
    }
    var visits = visits(man.getId(), day);
    Instant now = Instant.now();
    Instant end = Stream.of(ShopTime.at(day, numbers.getFollowUntil()), now).min(Comparator.naturalOrder()).get();
    Instant expected = firstVisit(visits, day, numbers);
    var moments = new ArrayList<>(all.stream().map(WayPoint::getFoundAt).toList());
    if (expected != null && (moments.isEmpty() || expected.isBefore(moments.get(0)))) {
      moments.add(0, expected);
    }
    if (!rightsService.does(man, Right.DELIVER)) {
      end = moments.isEmpty() ? morning : moments.get(moments.size() - 1); // nothing is missing from somebody who has left
    } else if (!moments.isEmpty() && numbers.isFollowingDeliveryMen() && end.isAfter(moments.get(moments.size() - 1))) {
      moments.add(end);
    }
    var exact = all.stream().filter(WayService::isExact).toList();
    return new WayResponse(man.getId(), man.getFullName(),
        exact.stream().map(point -> new Point(point.getLatitude(), point.getLongitude(), point.getFoundAt())).toList(),
        stays(exact, visits, numbers.getStandingMinutes(), now), holes(moments, told, morning, end));
  }

  /** From when on something should come. Null: he had no visits. */
  private static Instant firstVisit(List<Stop> visits, LocalDate day, ShopSettings numbers) {
    return visits.stream().filter(stop -> stop.getDay().equals(day)).map(stop -> ShopTime.at(day, stop.getWindow().getStartsAt())).min(Comparator.naturalOrder())
        .map(first -> Stream.of(first, ShopTime.at(day, numbers.getFollowFrom()), numbers.getFollowingSince()).filter(Objects::nonNull).max(Comparator.naturalOrder()).get())
        .orElse(null);
  }

  private List<Stop> visits(UUID man, LocalDate day) {
    return stops.findDayOf(man, day, ShopTime.startOf(day), ShopTime.startOf(day.plusDays(1)));
  }

  /** Where nothing came for a while. A reason that the phone gave itself counts also for a short one. */
  private static List<Gap> holes(List<Instant> moments, List<WayGap> told, Instant morning, Instant end) {
    var known = told.stream().filter(gap -> gap.getReason() != GapReason.silent).toList();
    var holes = new ArrayList<Gap>();
    for (int i = 0; i + 1 < moments.size(); i++) {
      Instant from = moments.get(i);
      Instant until = moments.get(i + 1);
      if (from.plus(HOLE).isBefore(until)) {
        holes.add(gap(from, until, known.stream().filter(gap -> overlap(gap.getBeganAt(), endOf(gap, end), from, until)).map(WayGap::getReason).findFirst().orElse(GapReason.silent)));
      }
    }
    for (var gap : known) {
      Instant from = gap.getBeganAt().isBefore(morning) ? morning : gap.getBeganAt();
      Instant until = endOf(gap, end);
      if (from.isBefore(until) && holes.stream().noneMatch(hole -> overlap(from, until, hole.from(), hole.until()))) {
        holes.add(gap(from, until, gap.getReason()));
      }
    }
    holes.sort(Comparator.comparing(Gap::from));
    return holes;
  }

  private static Instant endOf(WayGap gap, Instant end) {
    return gap.getEndedAt() == null || gap.getEndedAt().isAfter(end) ? end : gap.getEndedAt();
  }

  private static Gap gap(Instant from, Instant until, GapReason reason) {
    return new Gap(from, until, Duration.between(from, until).toMinutes(), reason);
  }

  /** One wrong point in between does not end it, and a hole does: nobody knows whether he stayed. */
  static List<Stay> stays(List<WayPoint> way, List<Stop> visits, int minutes, Instant now) {
    var stays = new ArrayList<Stay>();
    int first = 0;
    while (first < way.size()) {
      double north = way.get(first).getLatitude().doubleValue();
      double east = way.get(first).getLongitude().doubleValue();
      int count = 1;
      int last = first;
      for (int i = first + 1; i < way.size() && !way.get(i).getFoundAt().isAfter(way.get(i - 1).getFoundAt().plus(HOLE)); i++) {
        if (metres(way.get(i), BigDecimal.valueOf(north), BigDecimal.valueOf(east)) <= SAME_PLACE_IN_METRES) {
          north += (way.get(i).getLatitude().doubleValue() - north) / (count + 1);
          east += (way.get(i).getLongitude().doubleValue() - east) / (count + 1);
          count++;
          last = i;
        } else if (i > last + 1) {
          break;
        }
      }
      Instant from = way.get(first).getFoundAt();
      Instant until = way.get(last).getFoundAt();
      long stood = Duration.between(from, until).toMinutes();
      if (stood >= minutes) {
        var latitude = BigDecimal.valueOf(north).setScale(7, RoundingMode.HALF_UP);
        var longitude = BigDecimal.valueOf(east).setScale(7, RoundingMode.HALF_UP);
        stays.add(new Stay(latitude, longitude, from, until, stood, visitAt(visits, latitude, longitude, from, until, now)));
        first = last + 1;
      } else {
        first++;
      }
    }
    return stays;
  }

  /** The visit that he was at. Where the customer lives counts more than what he has tapped. */
  private static Visit visitAt(List<Stop> visits, BigDecimal latitude, BigDecimal longitude, Instant from, Instant until, Instant now) {
    return visits.stream().filter(stop -> stop.getLatitude() == null || stop.getLongitude() == null
            ? stop.getArrivedAt() != null && overlap(stop.getArrivedAt(), stop.getFinishedAt() == null ? now : stop.getFinishedAt(), from, until)
            : LocationService.metres(stop.getLatitude(), stop.getLongitude(), latitude, longitude) <= AT_THE_CUSTOMER_IN_METRES)
        .findFirst().map(stop -> new Visit(stop.getOrder().getId(), stop.getOrder().getOrderNumber(), stop.getKind(), stop.getArea().getName())).orElse(null);
  }

  private static boolean overlap(Instant from, Instant until, Instant otherFrom, Instant otherUntil) {
    return from.isBefore(otherUntil) && until.isAfter(otherFrom);
  }

  private static boolean isExact(WayPoint point) {
    return point.getAccuracy() == null || point.getAccuracy().compareTo(GUESSED) <= 0;
  }

  private static double metres(WayPoint point, BigDecimal latitude, BigDecimal longitude) {
    return LocationService.metres(point.getLatitude(), point.getLongitude(), latitude, longitude);
  }
}
