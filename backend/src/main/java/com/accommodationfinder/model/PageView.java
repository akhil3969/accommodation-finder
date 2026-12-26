package com.accommodationfinder.model;

import jakarta.persistence.*;
import java.time.LocalDate;

/** How often one kind of page was opened on one day. Holds nothing about the visitors. */
@Entity
@Table(name = "page_views", uniqueConstraints =
        @UniqueConstraint(name = "uk_page_views_day_page", columnNames = {"view_day", "page"}))
public class PageView {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "view_day", nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 60)
    private String page;

    @Column(nullable = false)
    private long views;

    public Long getId() { return id; }
    public LocalDate getDay() { return day; }
    public String getPage() { return page; }
    public long getViews() { return views; }
}
