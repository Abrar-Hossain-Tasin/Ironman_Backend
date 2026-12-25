package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.landing.AnnouncementRequest;
import com.ironman.dto.landing.HeroRequest;
import com.ironman.dto.landing.LandingOfficeResponse;
import com.ironman.dto.landing.PictureResponse;
import com.ironman.dto.landing.SlideRequest;
import com.ironman.service.LandingService;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The office decides what the landing page shows. Nothing is deleted, only switched off. */
@RestController
@RequestMapping("/api/v1/admin/landing")
@RequiredArgsConstructor
@Needs(Right.NEWS)
public class AdminLandingController {
  private final LandingService landingService;

  @GetMapping
  public LandingOfficeResponse landing() {
    return landingService.forTheOffice();
  }

  @PutMapping("/hero")
  public LandingOfficeResponse saveHero(@Valid @RequestBody HeroRequest request) {
    return landingService.saveHero(request);
  }

  @PostMapping("/slides")
  public LandingOfficeResponse addSlide(@Valid @RequestBody SlideRequest request) {
    return landingService.saveSlide(null, request);
  }

  @PutMapping("/slides/{id}")
  public LandingOfficeResponse changeSlide(@PathVariable UUID id, @Valid @RequestBody SlideRequest request) {
    return landingService.saveSlide(id, request);
  }

  @PostMapping("/announcements")
  public LandingOfficeResponse addAnnouncement(@Valid @RequestBody AnnouncementRequest request) {
    return landingService.saveAnnouncement(null, request);
  }

  @PutMapping("/announcements/{id}")
  public LandingOfficeResponse changeAnnouncement(@PathVariable UUID id, @Valid @RequestBody AnnouncementRequest request) {
    return landingService.saveAnnouncement(id, request);
  }

  @PostMapping("/pictures")
  public PictureResponse addPicture(@RequestPart MultipartFile file) throws IOException {
    return landingService.addPicture(file.getBytes());
  }
}
