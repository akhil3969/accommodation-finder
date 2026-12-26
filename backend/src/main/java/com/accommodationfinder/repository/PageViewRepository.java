package com.accommodationfinder.repository;

import com.accommodationfinder.model.PageView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface PageViewRepository extends JpaRepository<PageView, Long> {

    /** One statement, so two visitors at the same moment cannot lose each other's view. */
    @Modifying
    @Query(value = "insert into page_views (view_day, page, views) values (:day, :page, 1) "
            + "on duplicate key update views = views + 1", nativeQuery = true)
    void addView(@Param("day") LocalDate day, @Param("page") String page);

    @Query("select v.day, sum(v.views) from PageView v where v.day >= :since group by v.day order by v.day")
    List<Object[]> countPerDaySince(@Param("since") LocalDate since);

    @Query("select v.page, sum(v.views) from PageView v where v.day >= :since "
            + "group by v.page order by sum(v.views) desc")
    List<Object[]> countByPageSince(@Param("since") LocalDate since);
}
