package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.order.ReviewRequest;
import com.ironman.dto.order.ReviewResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderReview;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.repository.OrderReviewRepository;
import com.ironman.repository.StopRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReviewService {

  private final PrincipalService principalService;
  private final OrderReviewRepository reviewRepository;
  private final OrderAccess orderAccess;
  private final StopRepository stopRepository;

  @Transactional
  public ReviewResponse submit(UUID orderId, ReviewRequest request) {
    User customer = principalService.currentUser();
    LaundryOrder order = orderAccess.load(orderId);
    if (order.getDeliveredAt() == null) {
      throw new BadRequestException(
          "Only delivered orders can be reviewed");
    }
    if (reviewRepository.findByOrderId(orderId).isPresent()) {
      throw new BadRequestException("Order already reviewed");
    }

    User deliveryMan = stopRepository
        .findFirstByOrderIdAndKindAndStateOrderByTripNumberDesc(order.getId(), StopKind.delivery, StopState.done)
        .map(Stop::getDeliveryMan)
        .orElse(null);
    var review = new OrderReview();
    review.setOrder(order);
    review.setCustomer(customer);
    review.setDeliveryMan(deliveryMan);
    review.setOverallRating(request.overallRating());
    review.setServiceRating(request.serviceRating());
    review.setDeliveryRating(request.deliveryRating());
    review.setComment(request.comment());
    return ReviewResponse.from(reviewRepository.save(review));
  }

  @Transactional(readOnly = true)
  public ReviewResponse forOrder(UUID orderId) {
    LaundryOrder order = orderAccess.load(orderId);
    OrderReview review = reviewRepository.findByOrderId(order.getId())
        .orElseThrow(() -> new NotFoundException("Review not found"));
    return ReviewResponse.from(review);
  }

  @Transactional(readOnly = true)
  public List<ReviewResponse> forStaff(UUID staffId) {
    return reviewRepository.findByDeliveryManIdOrderByCreatedAtDesc(staffId).stream()
        .map(ReviewResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public Double averageForStaff(UUID staffId) {
    Double avg = reviewRepository.averageRatingForStaff(staffId);
    return avg == null ? 0.0 : Math.round(avg * 10.0) / 10.0;
  }
}
