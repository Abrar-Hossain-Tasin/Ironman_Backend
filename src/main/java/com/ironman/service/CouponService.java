package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.WholeTaka;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.order.CouponRequest;
import com.ironman.dto.order.CouponResponse;
import com.ironman.model.Coupon;
import com.ironman.model.CouponRedemption;
import com.ironman.model.DiscountType;
import com.ironman.model.LaundryOrder;
import com.ironman.model.User;
import com.ironman.repository.CouponRedemptionRepository;
import com.ironman.repository.CouponRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CouponService {
  private static final String HISTORY = "coupon";
  private static final String NO_LIMIT = "no limit";

  private final CouponRepository couponRepository;
  private final CouponRedemptionRepository redemptionRepository;
  private final PrincipalService principalService;
  private final HistoryService historyService;

  /** A coupon that may be used, and what it takes off. */
  public record Applied(Coupon coupon, BigDecimal discount) {}

  /**
   * For showing a price. Nothing without a code; a code that cannot be used is refused with a reason
   * that the customer understands.
   */
  @Transactional(readOnly = true)
  public Applied check(String code, BigDecimal services, User customer) {
    return isEmpty(code) ? null : checked(couponRepository.findByCodeIgnoreCase(plain(code)), services, customer);
  }

  /** For a booking: the coupon is locked until the order is saved, so two people cannot take the last use. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Applied take(String code, BigDecimal services, User customer) {
    if (isEmpty(code)) {
      return null;
    }
    Applied applied = checked(couponRepository.findForUpdate(code.trim()), services, customer);
    applied.coupon().setCurrentUses(applied.coupon().getCurrentUses() + 1);
    return applied;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void redeem(Applied applied, LaundryOrder order) {
    if (applied == null) {
      return;
    }
    var redemption = new CouponRedemption();
    redemption.setCoupon(applied.coupon());
    redemption.setOrder(order);
    redemption.setCustomer(order.getCustomer());
    redemption.setDiscountAmount(applied.discount());
    redemptionRepository.save(redemption);
  }

  /** What the coupon takes off after the count at the door: the same rule as at the booking. The same work gives the same discount. */
  @Transactional(propagation = Propagation.MANDATORY)
  public BigDecimal recount(LaundryOrder order, BigDecimal services) {
    BigDecimal discount = discountFor(order, services);
    redemptionRepository.findByOrderId(order.getId()).ifPresent(redemption -> redemption.setDiscountAmount(discount));
    return discount;
  }

  /** The shop does less than it promised, and the discount changes only if it would be above the bill. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void set(LaundryOrder order, BigDecimal discount) {
    redemptionRepository.findByOrderId(order.getId()).ifPresent(redemption -> redemption.setDiscountAmount(discount));
  }

  /** What the coupon of this order takes off, if the work costs this much. */
  public BigDecimal discountFor(LaundryOrder order, BigDecimal services) {
    if (services.compareTo(order.getServicesTotal()) == 0) {
      return order.getDiscountAmount();
    }
    return redemptionRepository.findByOrderId(order.getId()).map(redemption -> PriceRule.discount(services, redemption.getCoupon()))
        .orElse(BigDecimal.ZERO);
  }

  public Optional<Coupon> ofOrder(LaundryOrder order) {
    return order.getCouponCode() == null ? Optional.empty()
        : redemptionRepository.findByOrderId(order.getId()).map(CouponRedemption::getCoupon);
  }

  /** The order was cancelled before the pickup, so the coupon can be used again. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void giveBack(LaundryOrder order) {
    if (order.getCouponCode() != null) {
      couponRepository.findForUpdate(order.getCouponCode())
          .ifPresent(coupon -> coupon.setCurrentUses(Math.max(0, coupon.getCurrentUses() - 1)));
    }
  }

  private Applied checked(Optional<Coupon> found, BigDecimal services, User customer) {
    Coupon coupon = found.orElseThrow(() -> new BadRequestException("Invalid coupon code"));
    Instant now = Instant.now();
    if (!coupon.isActive()) {
      throw new BadRequestException("Coupon is not active");
    }
    if (coupon.getValidFrom() != null && now.isBefore(coupon.getValidFrom())) {
      throw new BadRequestException("Coupon is not yet valid");
    }
    if (coupon.getValidTo() != null && now.isAfter(coupon.getValidTo())) {
      throw new BadRequestException("Coupon has expired");
    }
    if (coupon.getMaxUses() != null && coupon.getCurrentUses() >= coupon.getMaxUses()) {
      throw new BadRequestException("Coupon usage limit reached");
    }
    if (services.compareTo(coupon.getMinOrderAmount()) < 0) {
      throw new BadRequestException("Minimum order amount for this coupon is " + MoneyService.text(coupon.getMinOrderAmount()) + ", and only the price of the work counts.");
    }
    if (redemptionRepository.countUses(coupon.getId(), customer.getId()) >= coupon.getMaxUsesPerUser()) {
      throw new BadRequestException("You have already used this coupon");
    }
    return new Applied(coupon, PriceRule.discount(services, coupon));
  }

  private static boolean isEmpty(String code) {
    return code == null || code.isBlank();
  }

  @Transactional
  public CouponResponse create(CouponRequest request) {
    if (couponRepository.findByCodeIgnoreCase(plain(request.code())).isPresent()) {
      throw new BadRequestException("Coupon code already exists");
    }
    Coupon coupon = new Coupon();
    apply(coupon, request);
    coupon.setCreatedBy(principalService.currentUser().getId());
    couponRepository.save(coupon);
    historyService.changed(HISTORY, coupon.getId(), "coupon_created", null, summary(coupon), isEmpty(request.reason()) ? "New coupon" : request.reason().trim());
    return CouponResponse.from(coupon);
  }

  @Transactional
  public CouponResponse update(UUID id, CouponRequest request) {
    Coupon coupon = couponRepository.findById(id)
        .orElseThrow(() -> new NotFoundException("Coupon not found"));
    if (isEmpty(request.reason())) {
      throw new BadRequestException("Please write down why this coupon is changed.");
    }
    var before = whatCanChange(coupon);
    var description = Arrays.asList(coupon.getDescription(), coupon.getDescriptionBn());
    apply(coupon, request);
    coupon.setUpdatedAt(Instant.now());
    whatCanChange(coupon).forEach((what, value) -> historyService.changedIfOther(HISTORY, id, what, before.get(what), value, request.reason()));
    if (!description.equals(Arrays.asList(coupon.getDescription(), coupon.getDescriptionBn()))) {
      // Somebody's name can stand in it, and the history keeps everything. So it says only that it changed
      historyService.changed(HISTORY, id, "description", null, null, request.reason().trim());
    }
    return CouponResponse.from(couponRepository.save(coupon));
  }

  @Transactional
  public void delete(UUID id) {
    Coupon coupon = couponRepository.findById(id)
        .orElseThrow(() -> new NotFoundException("Coupon not found"));
    historyService.changedIfOther(HISTORY, id, "active", coupon.isActive(), false, "Switched off");
    coupon.setActive(false);
    coupon.setUpdatedAt(Instant.now());
    couponRepository.save(coupon);
  }

  @Transactional(readOnly = true)
  public List<CouponResponse> list() {
    return couponRepository.findAllByOrderByCreatedAtDesc().stream()
        .map(CouponResponse::from).toList();
  }

  /**
   * Coupons a customer should be allowed to discover from the UI — active,
   * within their validity window, and with global capacity remaining. Filters
   * out coupons the customer has already maxed out (per-user limit) and any
   * coupon without a description (those tend to be internal / admin-only).
   */
  @Transactional(readOnly = true)
  public List<CouponResponse> activeForCustomer(User customer) {
    return usableNow().stream()
        .filter(c -> {
          long used = redemptionRepository.countUses(c.getId(), customer.getId());
          return used < c.getMaxUsesPerUser();
        })
        .map(CouponResponse::from)
        .toList();
  }

  /** The codes that this customer cannot use any more, so nobody advertises them to them. */
  @Transactional(readOnly = true)
  public List<String> usedUpBy(User customer) {
    return couponRepository.findAll().stream().filter(one -> redemptionRepository.countUses(one.getId(), customer.getId()) >= one.getMaxUsesPerUser()).map(Coupon::getCode).toList();
  }

  /** What everybody may know and can use at this moment. */
  @Transactional(readOnly = true)
  public List<Coupon> usableNow() {
    Instant now = Instant.now();
    return known().stream().filter(c -> c.getValidFrom() == null || !now.isBefore(c.getValidFrom())).toList();
  }

  /** What everybody may know, also what begins later. A coupon without a description is only for whoever gets its code from us. */
  @Transactional(readOnly = true)
  public List<Coupon> known() {
    Instant now = Instant.now();
    return couponRepository.findAllByOrderByCreatedAtDesc().stream()
        .filter(Coupon::isActive)
        .filter(c -> c.getDescription() != null && !c.getDescription().isBlank())
        .filter(c -> c.getValidTo() == null || !now.isAfter(c.getValidTo()))
        .filter(c -> c.getMaxUses() == null || c.getCurrentUses() < c.getMaxUses())
        .toList();
  }

  /** "10% off, up to BDT 50, any number of uses": what a new coupon can cost. */
  private static String summary(Coupon coupon) {
    return discount(coupon) + (coupon.getMaxDiscountAmount() == null ? "" : ", up to " + MoneyService.text(coupon.getMaxDiscountAmount()))
        + (coupon.getMinOrderAmount().signum() == 0 ? "" : ", from " + MoneyService.text(coupon.getMinOrderAmount()) + " on")
        + (coupon.getMaxUses() == null ? ", any number of uses" : ", at most " + coupon.getMaxUses() + " uses");
  }

  private static String discount(Coupon coupon) {
    return coupon.getDiscountType() == DiscountType.percent ? number(coupon.getDiscountValue()) + "% off" : MoneyService.text(coupon.getDiscountValue()) + " off";
  }

  /** As the history shows it. */
  private static Map<String, Object> whatCanChange(Coupon coupon) {
    var values = new LinkedHashMap<String, Object>();
    values.put("code", coupon.getCode());
    values.put("discount", discount(coupon));
    values.put("min_order", number(coupon.getMinOrderAmount()));
    values.put("max_discount", coupon.getMaxDiscountAmount() == null ? NO_LIMIT : number(coupon.getMaxDiscountAmount()));
    values.put("valid_from", coupon.getValidFrom() == null ? NO_LIMIT : ShopTime.textWithTime(coupon.getValidFrom()));
    values.put("valid_to", coupon.getValidTo() == null ? NO_LIMIT : ShopTime.textWithTime(coupon.getValidTo()));
    values.put("max_uses", coupon.getMaxUses() == null ? NO_LIMIT : coupon.getMaxUses());
    values.put("uses_per_customer", coupon.getMaxUsesPerUser());
    values.put("active", coupon.isActive());
    return values;
  }

  /** Typed with a Bangla keyboard, "NEW২০" is the same as "NEW20". */
  private static String plain(String code) {
    return code.trim().codePoints().map(sign -> sign >= '০' && sign <= '৯' ? sign - '০' + '0' : sign)
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
  }

  /** 10 and 10.00 are the same. */
  private static String number(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString();
  }

  private void apply(Coupon coupon, CouponRequest request) {
    if (request.discountType() == DiscountType.fixed && !WholeTaka.Check.isWhole(request.discountValue()) || !WholeTaka.Check.isWhole(request.maxDiscountAmount())) {
      throw new BadRequestException("Please enter a whole number, without a comma or point.");
    }
    if (request.validFrom() != null && request.validTo() != null && !request.validTo().isAfter(request.validFrom())) {
      throw new BadRequestException("The coupon has to end after it begins.");
    }
    coupon.setCode(plain(request.code()).toUpperCase());
    coupon.setDescription(request.description());
    coupon.setDescriptionBn(isEmpty(request.descriptionBn()) ? null : request.descriptionBn().trim());
    coupon.setDiscountType(request.discountType());
    coupon.setDiscountValue(request.discountValue());
    coupon.setMinOrderAmount(request.minOrderAmount() == null
        ? BigDecimal.ZERO : request.minOrderAmount());
    coupon.setMaxDiscountAmount(request.maxDiscountAmount());
    coupon.setValidFrom(request.validFrom());
    coupon.setValidTo(request.validTo());
    coupon.setMaxUses(request.maxUses());
    coupon.setMaxUsesPerUser(request.maxUsesPerUser() == null
        ? 1 : request.maxUsesPerUser());
    if (request.active() != null) {
      coupon.setActive(request.active());
    }
  }
}
