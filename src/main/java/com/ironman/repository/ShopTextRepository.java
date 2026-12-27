package com.ironman.repository;

import com.ironman.model.ShopText;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** The newest row of a key counts. Rows are only added. */
public interface ShopTextRepository extends Repository<ShopText, Long> {
  ShopText saveAndFlush(ShopText text);

  /** @param beginning of the key, for example "site." */
  @EntityGraph(attributePaths = "changedBy")
  @Query("select t from ShopText t where t.key like concat(?1, '%') and t.id = (select max(o.id) from ShopText o where o.key = t.key) order by t.key")
  List<ShopText> findNewest(String beginning);

  Optional<ShopText> findTopByKeyOrderByIdDesc(String key);

  @EntityGraph(attributePaths = "changedBy")
  List<ShopText> findByKeyStartingWithOrderByIdDesc(String beginning, Limit limit);
}
