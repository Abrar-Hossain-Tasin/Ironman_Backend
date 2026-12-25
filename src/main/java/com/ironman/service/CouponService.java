package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.order.CouponRequest;
import com.ironman.dto.order.CouponResponse;
import com.ironman.model.Coupon;
import com.ironman.model.CouponRedemption;
import com.ironman.model.LaundryOrder;
import com.ironman.model.User;
import com.ironman.repository.CouponRedemptionRepository;
import com.ironman.repository.CouponRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CouponService {

  private final CouponRepository couponRepository;
  private final CouponRedemptionRepository redemptionRepository;

  /** A coupon that may be used, and what it takes off. */
  public record Applied(Coupon coupon, BigDecimal discount) {}

  /**
   * For showing a price. Nothing without a code; a code that cannot be used is refused with a reason
   * that the customer understands.
   */
  @Transactional(readOnly = true)
  public Applied check(String code, BigDecimal services, User customer) {
    return isEmpty(code) ? null : checked(couponRepository.findByCodeIgnoreCase(code.trim()), services, customer);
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
      throw new BadRequestException("Minimum order amount for this coupon is BDT " + coupon.getMinOrderAmount());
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
    if (couponRepository.findByCodeIgnoreCase(request.code()).isPresent()) {
      throw new BadRequestException("Coupon code already exists");
    }
    Coupon coupon = new Coupon();
    apply(coupon, request);
    return CouponResponse.from(couponRepository.save(coupon));
  }

  @Transactional
  public CouponResponse update(UUID id, CouponRequest request) {
    Coupon coupon = couponRepository.findById(id)
        .orElseThrow(() -> new NotFoundException("Coupon not found"));
    apply(coupon, request);
    coupon.setUpdatedAt(Instant.now());
    return CouponResponse.from(couponRepository.save(coupon));
  }

  @Transactional
  public void delete(UUID id) {
    Coupon coupon = couponRepository.findById(id)
        .orElseThrow(() -> new NotFoundException("Coupon not found"));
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

  private void apply(Coupon coupon, CouponRequest request) {
    coupon.setCode(request.code().trim().toUpperCase());
    coupon.setDescription(request.description());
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
