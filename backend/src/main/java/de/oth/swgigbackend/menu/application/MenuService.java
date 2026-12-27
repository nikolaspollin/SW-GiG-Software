package de.oth.swgigbackend.menu.application;

import de.oth.swgigbackend.menu.api.dto.MenuRequest;
import de.oth.swgigbackend.menu.api.dto.MenuResponse;
import de.oth.swgigbackend.menu.application.exception.ArchivedMenuException;
import de.oth.swgigbackend.menu.application.exception.InvalidServingDaysException;
import de.oth.swgigbackend.menu.application.exception.MenuNotFoundException;
import de.oth.swgigbackend.menu.application.exception.ServingWindowOverlapException;
import de.oth.swgigbackend.menu.domain.*;
import de.oth.swgigbackend.menu.persistence.MenuRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class MenuService {

    private final MenuRepository menuRepository;
    private final MenuCategoryService menuCategoryService;

    public MenuService(MenuRepository menuRepository, MenuCategoryService menuCategoryService) {
        this.menuRepository = menuRepository;
        this.menuCategoryService = menuCategoryService;
    }

    public List<MenuResponse> getMenus() {

        // Get all menus from database, map them to DTOs and return to the controller
        return menuRepository.findAll()
                .stream().map((MenuResponse::from))
                .toList();
    }

    public MenuResponse getMenu(UUID menuId) {

        return menuRepository.findById(menuId)
                .map(MenuResponse::from)
                .orElseThrow(MenuNotFoundException::new);
    }

    // Overlap validation allows at most one active menu per serving-day type at a given time.
    // When both types match, the fixed-date menu takes precedence.
    @Transactional(readOnly = true)
    Optional<ServingMenu> findActiveMenu(LocalDateTime time) {
        var today = time.toLocalDate();
        var yesterday = today.minusDays(1);
        // A window that crosses midnight can still be serving on the following day.
        var startDates = List.of(today, yesterday);
        var candidates = menuRepository.findAllByLifecycleStatus(LifecycleStatus.ACTIVE);

        ServingMenu regularMenu = null;
        for (var menu : candidates) {
            for (var startDate : startDates) {
                // Generic ServingDays include for both types
                if (!menu.getServingDays().includes(startDate) || !menu.getServingTimeWindow().contains(startDate, time))
                    continue;

                var servingMenu = new ServingMenu(menu, startDate);
                if (menu.getServingDays() instanceof FixedDateServingDays) return Optional.of(servingMenu);

                regularMenu = servingMenu;
                break;
            }
        }

        return Optional.ofNullable(regularMenu);
    }

    // Keep the actual start date so category windows can follow the menu over midnight.
    record ServingMenu(Menu menu, LocalDate startDate) {}

    @Transactional
    public MenuResponse createMenu(MenuRequest request) {
        if (request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedMenuException("Menu cannot be created or updated in archived state");

        validateServingWindow(request, null);

        Menu menu = new Menu(
                request.name(),
                request.lifecycleStatus(),
                request.servingDays(),
                request.servingTimeWindow()
        );

        return MenuResponse.from(menuRepository.save(menu));
    }

    // A null excludedMenuId means creation; updates exclude their own persisted menu.
    private void validateServingWindow(MenuRequest request, UUID excludedMenuId) {
        // Checks only consider active menus (no drafts / archived menus)
        if (request.lifecycleStatus() != LifecycleStatus.ACTIVE)
            return;

        // Check week day serving window overlapping with existing menus
        if (request.servingDays() instanceof RegularServingDays regular) {
            Set<DayOfWeek> overlapCandidates = EnumSet.copyOf(regular.getRegularDays());

            // Duplicates are negligible because of EnumSet
            for (DayOfWeek day : regular.getRegularDays()) {
                // Menu of previous day could last until after midnight
                overlapCandidates.add(day.minus(1));

                // New Menu could last until after midnight and create a conflict then
                if (!request.servingTimeWindow().endTime().isAfter(request.servingTimeWindow().startTime()))
                    overlapCandidates.add(day.plus(1));
            }

            List<Menu> candidates = menuRepository.findPossibleWeekdayOverlapMenus(overlapCandidates, excludedMenuId);

            // Actual time window check
            if (hasRegularTimeWindowOverlap(candidates, request.servingTimeWindow(), regular.getRegularDays()))
                throw new ServingWindowOverlapException();
        } // Check fixed date windows as well
        // Fixed Date Menus are allowed to overlap weekday menus, therefore, weekday menus can be ignored
        else if (request.servingDays() instanceof FixedDateServingDays fixed) {
            Set<LocalDate> overlapCandidates = new HashSet<>(fixed.getFixedDates());

            for (LocalDate date : fixed.getFixedDates()) {
                overlapCandidates.add(date.minusDays(1));

                if (!request.servingTimeWindow().endTime().isAfter(request.servingTimeWindow().startTime()))
                    overlapCandidates.add(date.plusDays(1));
            }

            List<Menu> candidates = menuRepository.findPossibleFixedDateOverlapMenus(overlapCandidates, excludedMenuId);

            if (hasFixedDateTimeWindowOverlap(candidates, request.servingTimeWindow(), fixed.getFixedDates()))
                throw new ServingWindowOverlapException();
        } else
            throw new InvalidServingDaysException();
    }

    // Compares regular menus using [start, end) windows and their relative start days.
    boolean hasRegularTimeWindowOverlap(List<Menu> existingMenus, ServingTimeWindow requestedWindow,
                                        Set<DayOfWeek> requestedDays) {
        long day = Duration.ofDays(1).toNanos();

        // Convert to number values for convenient comparison
        long start = requestedWindow.startTime().toNanoOfDay();
        long end = requestedWindow.endTime().toNanoOfDay();
        if (end <= start) end += day;

        // For each candidate menu every day of the new menu needs to be checked
        // Previous and following days have to be checked as well, since menus can overlap over multiple days
        for (Menu menu : existingMenus) {
            if (!(menu.getServingDays() instanceof RegularServingDays regular)) continue;

            long existingStart = menu.getServingTimeWindow().startTime().toNanoOfDay();
            long existingEnd = menu.getServingTimeWindow().endTime().toNanoOfDay();
            if (existingEnd <= existingStart) existingEnd += day;

            for (DayOfWeek requestedDay : requestedDays) {
                // Check every matching relation: one menu can apply on several of these days
                // Fixed loop for code convenience
                for (int dayOffset = -1; dayOffset <= 1; dayOffset++) {
                    if (!regular.getRegularDays().contains(requestedDay.plus(dayOffset))) continue;

                    long offset = dayOffset * day;
                    if (start < existingEnd + offset && existingStart + offset < end) return true;
                }
            }
        }

        return false;
    }

    // Compares fixed-date menus using [start, end) windows on their actual dates.
    boolean hasFixedDateTimeWindowOverlap(List<Menu> existingMenus, ServingTimeWindow requestedWindow,
                                          Set<LocalDate> requestedDates) {
        // For each candidate menu every date of the new menu needs to be checked
        for (Menu menu : existingMenus) {
            if (!(menu.getServingDays() instanceof FixedDateServingDays fixed)) continue;
            ServingTimeWindow existingWindow = menu.getServingTimeWindow();

            for (LocalDate requestedDate : requestedDates) {
                // Combine date and time so comparisons include the actual day
                LocalDateTime start = requestedDate.atTime(requestedWindow.startTime());
                LocalDateTime end = requestedDate.atTime(requestedWindow.endTime());
                // Earlier or equal end time means the window ends on the following day
                if (!end.isAfter(start)) end = end.plusDays(1);

                // Check the previous, same and following date: windows last at most 24 hours
                // Check every matching date, since one menu can apply on several of them
                for (int dayOffset = -1; dayOffset <= 1; dayOffset++) {
                    LocalDate existingDate = requestedDate.plusDays(dayOffset);
                    if (!fixed.getFixedDates().contains(existingDate)) continue;

                    // Build the candidate window on its actual start date, including a possible midnight crossing
                    LocalDateTime existingStart = existingDate.atTime(existingWindow.startTime());
                    LocalDateTime existingEnd = existingDate.atTime(existingWindow.endTime());
                    if (!existingEnd.isAfter(existingStart)) existingEnd = existingEnd.plusDays(1);

                    if (start.isBefore(existingEnd) && existingStart.isBefore(end)) return true;
                }
            }
        }

        return false;
    }

    @Transactional
    public MenuResponse updateMenu(UUID menuId, MenuRequest request) {
        Menu menu = requireMenuForUpdate(menuId);

        if (menu.getLifecycleStatus() == LifecycleStatus.ARCHIVED || request.lifecycleStatus() == LifecycleStatus.ARCHIVED)
            throw new ArchivedMenuException("Menu cannot be created or updated in archived state");

        // Validate before changing the managed entity, so queries see its previous state.
        validateServingWindow(request, menuId);

        // Review category time windows if menu time window changed in this update
        if (!request.servingTimeWindow().equals(menu.getServingTimeWindow()))
            menuCategoryService.validateWindowsForMenu(menuId, request.servingTimeWindow());

        menu.setName(request.name());
        menu.setLifecycleStatus(request.lifecycleStatus());
        menu.setServingDays(request.servingDays());
        menu.setServingTimeWindow(request.servingTimeWindow());

        // Hibernate persists the changes when the transaction commits.
        return MenuResponse.from(menu);
    }

    @Transactional
    public void deleteMenu(UUID menuId) {
        Menu menu = requireMenuForUpdate(menuId);
        menu.setLifecycleStatus(LifecycleStatus.ARCHIVED);
    }

    // In order to preserve the window and order constraints, menu changes can only be performed serially
    // Therefore menu needs to be locked for update
    private Menu requireMenuForUpdate(UUID menuId) {
        return menuRepository.findByIdForUpdate(menuId).orElseThrow(MenuNotFoundException::new);
    }
}
