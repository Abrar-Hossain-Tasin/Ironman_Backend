package com.ironman.repository;

import com.ironman.model.LandingPicture;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface LandingPictureRepository extends JpaRepository<LandingPicture, UUID> {
  interface Size {
    UUID getId();

    Integer getWidth();

    Integer getHeight();
  }

  /** Without the pictures themselves. */
  @Query("select p.id as id, p.width as width, p.height as height from LandingPicture p where p.id in ?1 and p.width is not null")
  List<Size> findSizes(Collection<UUID> ids);

  /** One that was added today may belong to a form that is still open. */
  @Modifying
  @Query("""
      delete from LandingPicture p where p.addedAt < ?1
        and not exists (select 1 from HeroSlide s where s.pictureId = p.id)
        and not exists (select 1 from Announcement a where a.pictureId = p.id)""")
  void deleteUnused(Instant addedBefore);
}
