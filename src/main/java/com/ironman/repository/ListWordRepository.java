package com.ironman.repository;

import com.ironman.model.ListWord;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ListWordRepository extends JpaRepository<ListWord, ListWord.Key> {
  List<ListWord> findAllByOrderByListAscDisplayOrderAscNameAsc();

  @Query("select count(w) > 0 from ListWord w where w.list = ?1 and w.code <> ?2 and (lower(w.name) = lower(?3) or w.nameBn = ?4)")
  boolean existsWithName(String list, String besides, String name, String nameBn);
}
