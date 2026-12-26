package com.accommodationfinder.service;

import com.accommodationfinder.repository.PageViewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Set;

/**
 * Counts page views without cookies, ids or IP addresses, so no consent banner is needed.
 *
 * Only known pages are counted, and all listings count as one page. That keeps the table
 * small and stops a visitor from writing whatever they like into the admin dashboard.
 */
@Service
public class PageViewService {

    private static final Set<String> PAGES = Set.of("/", "/guides", "/cost", "/login", "/register", "/start",
            "/checklist", "/favorites", "/bookings", "/messages", "/profile", "/dashboard", "/privacy", "/terms");

    private final PageViewRepository repository;

    public PageViewService(PageViewRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void record(String path) {
        String page = pageFor(path);
        if (page != null) {
            repository.addView(LocalDate.now(), page);
        }
    }

    static String pageFor(String path) {
        if (PAGES.contains(path)) return path;
        if (path.matches("/rooms/\\d+")) return "/rooms/:id";
        if (path.matches("/guides/[\\w-]+")) return "/guides/:slug";
        return null;
    }
}
