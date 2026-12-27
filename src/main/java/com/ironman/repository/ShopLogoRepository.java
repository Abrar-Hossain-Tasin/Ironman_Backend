package com.ironman.repository;

import com.ironman.model.ShopLogo;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ShopLogoRepository extends JpaRepository<ShopLogo, UUID> {
  interface Size {
    int getWidth();

    int getHeight();

    boolean getClear();
  }

  /** Without the picture itself. */
  @Query("select l.width as width, l.height as height, l.clear as clear from ShopLogo l where l.id = ?1")
  Size findSize(UUID id);
}
