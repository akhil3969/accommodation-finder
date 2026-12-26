-- Visit counter: one row per page and day, nothing about who visited.
CREATE TABLE page_views (
    id       BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    view_day DATE         NOT NULL,
    page     VARCHAR(60)  NOT NULL,
    views    BIGINT       NOT NULL,
    CONSTRAINT uk_page_views_day_page UNIQUE (view_day, page)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
