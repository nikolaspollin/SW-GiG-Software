package de.oth.swgigbackend.menu.persistence;

import de.oth.swgigbackend.menu.domain.LifecycleStatus;
import de.oth.swgigbackend.menu.domain.Menu;
import jakarta.persistence.LockModeType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MenuRepository extends JpaRepository<Menu, UUID> {

    List<Menu> findAllByLifecycleStatus(LifecycleStatus lifecycleStatus);

    // Required to prevent concurrent updates
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Menu m where m.id = :menuId")
    Optional<Menu> findByIdForUpdate(@Param("menuId") UUID menuId);

    // Exclude the menu being edited before loading candidates. TREAT selects the serving-day subtype.
    @Query("""
            select distinct m from Menu m join treat(m.servingDays as RegularServingDays).regularDays d
            where m.lifecycleStatus = ACTIVE and d in :weekdays
            and (:excludedMenuId is null or m.id <> :excludedMenuId)
            """)
    List<Menu> findPossibleWeekdayOverlapMenus(@Param("weekdays") Collection<DayOfWeek> weekdays,
                                              @Param("excludedMenuId") UUID excludedMenuId);

    @Query("""
            select distinct m from Menu m join treat(m.servingDays as FixedDateServingDays).fixedDates d
            where m.lifecycleStatus = ACTIVE and d in :dates
            and (:excludedMenuId is null or m.id <> :excludedMenuId)
            """)
    List<Menu> findPossibleFixedDateOverlapMenus(@Param("dates") Collection<LocalDate> dates,
                                                @Param("excludedMenuId") UUID excludedMenuId);

}
