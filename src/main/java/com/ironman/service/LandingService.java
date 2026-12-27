package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.landing.AnnouncementRequest;
import com.ironman.dto.landing.HeroRequest;
import com.ironman.dto.landing.LandingOfficeResponse;
import com.ironman.dto.landing.LandingResponse;
import com.ironman.dto.landing.PictureResponse;
import com.ironman.dto.landing.SlideRequest;
import com.ironman.model.Announcement;
import com.ironman.model.Coupon;
import com.ironman.model.HeroSlide;
import com.ironman.model.LandingPage;
import com.ironman.model.LandingPicture;
import com.ironman.model.User;
import com.ironman.repository.AnnouncementRepository;
import com.ironman.repository.HeroSlideRepository;
import com.ironman.repository.LandingPageRepository;
import com.ironman.repository.LandingPictureRepository;
import com.ironman.repository.LandingPictureRepository.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What stands at the top of the landing page, and what opens as soon as somebody comes in. */
@Service
@RequiredArgsConstructor
public class LandingService {
  /** Nobody waits for a seventh one. */
  private static final int MOST_SLIDES = 6;
  private static final int LIST = 60;
  private static final UUID NONE = new UUID(0, 0);

  private final LandingPageRepository pageRepository;
  private final HeroSlideRepository slideRepository;
  private final AnnouncementRepository announcementRepository;
  private final LandingPictureRepository pictureRepository;
  private final CouponService couponService;
  private final PrincipalService principalService;

  // ── For everybody ────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public LandingResponse landing() {
    LandingPage page = page();
    var slides = page.isHeroShown() ? slideRepository.findByActiveTrueOrderByDisplayOrderAscCreatedAtAsc() : List.<HeroSlide>of();
    var running = announcementRepository.findRunning(ShopTime.today());
    boolean withCoupon = running.stream().anyMatch(news -> news.getCouponId() != null);
    Map<UUID, String> codes = withCoupon ? couponService.usableNow().stream().collect(Collectors.toMap(Coupon::getId, Coupon::getCode)) : Map.of();
    var pictures = running.stream().map(Announcement::getPictureId).filter(Objects::nonNull).toList();
    Map<UUID, Size> sizes = pictures.isEmpty() ? Map.of() : pictureRepository.findSizes(pictures).stream().collect(Collectors.toMap(Size::getId, Function.identity()));
    return new LandingResponse(page.isHeroShown(),
        slides.stream().limit(page.isHeroMoves() ? MOST_SLIDES : 1).map(slide -> new LandingResponse.Slide(slide.getId(), slide.getTitle(), slide.getTitleBn(),
            slide.getTitleEnd(), slide.getTitleEndBn(), slide.getText(), slide.getTextBn(), slide.getDrawing(), slide.getPictureId(), slide.isWholePicture())).toList(),
        running.stream().map(news -> {
          Size size = news.getPictureId() == null ? null : sizes.get(news.getPictureId());
          return new LandingResponse.News(news.getId(), news.getKind(), news.getTitle(), news.getTitleBn(), news.getText(), news.getTextBn(),
              news.getPictureId(), size == null ? null : size.getWidth(), size == null ? null : size.getHeight(), news.isWholePicture(),
              news.getCouponId() == null ? null : codes.get(news.getCouponId()), news.getLastDay(), news.isOpens(), news.isOnPage(), news.getUpdatedAt());
        }).toList());
  }

  @Transactional(readOnly = true)
  public byte[] picture(UUID id) {
    return pictureRepository.findById(id).orElseThrow(() -> new NotFoundException("This picture is not there any more.")).getJpeg();
  }

  // ── For the office ───────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public LandingOfficeResponse forTheOffice() {
    LocalDate today = ShopTime.today();
    LandingPage page = page();
    return new LandingOfficeResponse(page.isHeroShown(), page.isHeroMoves(),
        slideRepository.findAllByOrderByDisplayOrderAscCreatedAtAsc().stream().map(slide -> new LandingOfficeResponse.Slide(slide.getId(), slide.getTitle(),
            slide.getTitleBn(), slide.getTitleEnd(), slide.getTitleEndBn(), slide.getText(), slide.getTextBn(), slide.getDrawing(), slide.getPictureId(),
            slide.isWholePicture(), slide.isActive(), nameOf(slide.getChangedBy()), slide.getUpdatedAt())).toList(),
        announcementRepository.findForTheOffice(today, PageRequest.of(0, LIST)).stream().map(news -> new LandingOfficeResponse.News(news.getId(), news.getKind(),
            news.getTitle(), news.getTitleBn(), news.getText(), news.getTextBn(), news.getPictureId(), news.isWholePicture(), news.getCouponId(), news.isOpens(), news.isOnPage(), news.getFirstDay(),
            news.getLastDay(), news.isActive(), stateOf(news, today), nameOf(news.getChangedBy()), news.getUpdatedAt()))
            .sorted(Comparator.comparing(LandingOfficeResponse.News::state)).toList(),
        couponService.known().stream().map(coupon -> new LandingOfficeResponse.CouponName(coupon.getId(), coupon.getCode(), coupon.getDescription())).toList());
  }

  /** Whether the page has its top, whether that moves, and in which order. A slide that is not in the list goes to the end. */
  @Transactional
  public LandingOfficeResponse saveHero(HeroRequest request) {
    User actor = principalService.currentUser();
    LandingPage page = page();
    page.setHeroShown(request.shown() == null ? page.isHeroShown() : request.shown());
    page.setHeroMoves(request.moves());
    page.setChangedBy(actor.getId());
    for (HeroSlide slide : slideRepository.findAll()) {
      int place = request.slides().indexOf(slide.getId());
      int order = place < 0 ? request.slides().size() + 1 : place + 1;
      if (slide.getDisplayOrder() != order) {
        slide.setDisplayOrder(order);
        slide.setChangedBy(actor);
        slide.setUpdatedAt(Instant.now());
      }
    }
    slideRepository.flush();
    return forTheOffice();
  }

  @Transactional
  public LandingOfficeResponse saveSlide(UUID id, SlideRequest request) {
    HeroSlide slide = id == null ? new HeroSlide() : slideRepository.findById(id).orElseThrow(() -> new NotFoundException("Slide not found"));
    if (request.active() && slideRepository.countByActiveTrueAndIdNot(id == null ? NONE : id) >= MOST_SLIDES) {
      throw new BadRequestException("Six slides are on already. Please switch one off first.");
    }
    saysSomething(request.wholePicture(), request.pictureId(), request.titleBn());
    if (id == null) {
      slide.setDisplayOrder((int) slideRepository.count() + 1);
    }
    slide.setTitle(text(request.title()));
    slide.setTitleBn(text(request.titleBn()));
    slide.setTitleEnd(text(request.titleEnd()));
    slide.setTitleEndBn(text(request.titleEndBn()));
    slide.setText(text(request.text()));
    slide.setTextBn(text(request.textBn()));
    slide.setDrawing(request.drawing());
    slide.setPictureId(picture(slide.getPictureId(), request.pictureId()));
    slide.setWholePicture(request.wholePicture());
    slide.setActive(request.active());
    slide.setChangedBy(principalService.currentUser());
    slide.setUpdatedAt(Instant.now());
    slideRepository.saveAndFlush(slide);
    return forTheOffice();
  }

  @Transactional
  public LandingOfficeResponse saveAnnouncement(UUID id, AnnouncementRequest request) {
    Announcement news = id == null ? new Announcement() : announcementRepository.findById(id).orElseThrow(() -> new NotFoundException("Announcement not found"));
    if (request.lastDay() != null && request.lastDay().isBefore(request.firstDay())) {
      throw new BadRequestException("The last day comes before the first one.");
    }
    if (request.active() && request.lastDay() != null && request.lastDay().isBefore(ShopTime.today())) {
      throw new BadRequestException("The last day is over already. Please choose a later one.");
    }
    if (request.couponId() != null && !request.couponId().equals(news.getCouponId())
        && couponService.known().stream().noneMatch(coupon -> coupon.getId().equals(request.couponId()))) {
      throw new BadRequestException("Customers cannot use this coupon now. Please choose another one.");
    }
    saysSomething(request.wholePicture(), request.pictureId(), request.titleBn());
    if (request.onPage() && request.pictureId() == null) {
      throw new BadRequestException("Only a picture can stand on the landing page. Please choose one first.");
    }
    news.setKind(request.kind());
    news.setTitle(text(request.title()));
    news.setTitleBn(text(request.titleBn()));
    news.setText(text(request.text()));
    news.setTextBn(text(request.textBn()));
    news.setPictureId(picture(news.getPictureId(), request.pictureId()));
    news.setWholePicture(request.wholePicture());
    news.setCouponId(request.couponId());
    news.setOpens(request.opens());
    news.setOnPage(request.onPage());
    news.setFirstDay(request.firstDay());
    news.setLastDay(request.lastDay());
    news.setActive(request.active());
    news.setChangedBy(principalService.currentUser());
    news.setUpdatedAt(Instant.now());
    announcementRepository.saveAndFlush(news);
    return forTheOffice();
  }

  /** It waits for its slide or its announcement. If none of them is saved, it is deleted a night later, see {@link NightlyCleanup}. */
  @Transactional
  public PictureResponse addPicture(byte[] file) {
    var picture = PhotoFile.cleanedWithSize(file);
    return new PictureResponse(pictureRepository.save(new LandingPicture(picture.jpeg(), picture.width(), picture.height(), principalService.currentUser().getId())).getId());
  }

  /** A design of the shop needs its picture, and everything else a title. */
  private static void saysSomething(boolean wholePicture, UUID pictureId, String titleBn) {
    if (wholePicture && pictureId == null) {
      throw new BadRequestException("Please choose the picture of your design first.");
    }
    if (!wholePicture && text(titleBn) == null) {
      throw new BadRequestException("Please write a title in Bangla.");
    }
  }

  private LandingPage page() {
    return pageRepository.findById(LandingPage.ONLY).orElseThrow(() -> new IllegalStateException("landing_page is empty"));
  }

  private UUID picture(UUID before, UUID wanted) {
    if (wanted != null && !Objects.equals(before, wanted) && !pictureRepository.existsById(wanted)) {
      throw new BadRequestException("This picture is not there any more. Please choose it again.");
    }
    return wanted;
  }

  private static LandingOfficeResponse.State stateOf(Announcement news, LocalDate today) {
    if (news.isOver(today)) {
      return LandingOfficeResponse.State.over;
    }
    if (!news.isActive()) {
      return LandingOfficeResponse.State.off;
    }
    return news.getFirstDay().isAfter(today) ? LandingOfficeResponse.State.coming : LandingOfficeResponse.State.running;
  }

  private static String text(String typed) {
    return typed == null || typed.isBlank() ? null : typed.trim();
  }

  private static String nameOf(User user) {
    return user == null ? null : user.getFullName();
  }
}
