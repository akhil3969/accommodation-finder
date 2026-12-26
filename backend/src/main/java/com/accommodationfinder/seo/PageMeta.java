package com.accommodationfinder.seo;

import java.util.Map;

/**
 * What search engines, answer engines and link previews need to know about one page.
 *
 * @param path       canonical path, without the query string
 * @param image      absolute URL of the preview picture
 * @param indexable  false adds "noindex"
 * @param jsonLd     schema.org data, or null
 * @param bodyHtml   the page's text as simple, already escaped HTML
 */
record PageMeta(String title, String description, String path, String image, boolean indexable,
                Map<String, Object> jsonLd, String bodyHtml) {
}
