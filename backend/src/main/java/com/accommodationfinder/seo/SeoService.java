package com.accommodationfinder.seo;

import com.accommodationfinder.dto.NewcomerDtos.GuideDetail;
import com.accommodationfinder.dto.NewcomerDtos.GuideSummary;
import com.accommodationfinder.dto.RoomDtos.RoomResponse;
import com.accommodationfinder.exception.ResourceNotFoundException;
import com.accommodationfinder.model.RoomType;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.service.GuideService;
import com.accommodationfinder.service.RoomService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The React app fills the page in the browser, but link previews (WhatsApp, LinkedIn) and
 * most AI crawlers never run JavaScript: to them every page was an empty shell with the same
 * title. nginx inserts what this class produces into index.html before sending it, so
 * everybody gets the same page and nobody has to be recognised by their user agent.
 */
@Service
public class SeoService {

    private static final String SITE = "AccomFinder";
    private static final String TAGLINE = "Rooms, studios and flats for students and newcomers. "
            + "See what each one really costs after housing aid, and book in a few clicks.";
    private static final Pattern ROOM = Pattern.compile("/rooms/(\\d{1,18})");
    private static final Pattern GUIDE = Pattern.compile("/guides/([\\w-]{1,120})");
    private static final int MAX_SITEMAP_URLS = 50_000;

    private final RoomService roomService;
    private final RoomRepository roomRepository;
    private final GuideService guideService;
    private final ObjectMapper json;
    private final String siteUrl;
    private final boolean indexable;

    public SeoService(RoomService roomService, RoomRepository roomRepository, GuideService guideService,
                      ObjectMapper json, @Value("${app.frontend-url}") String siteUrl,
                      @Value("${app.seo.indexable:true}") boolean indexable) {
        this.roomService = roomService;
        this.roomRepository = roomRepository;
        this.guideService = guideService;
        this.json = json;
        this.siteUrl = siteUrl.replaceAll("/+$", "");
        this.indexable = indexable;
    }

    // ----------------------------------------------------------------- crawling

    public String robots() {
        if (!indexable) {
            return "User-agent: *\nDisallow: /\n";      // staging must never compete with the real site
        }
        return """
                User-agent: *
                Disallow: /admin
                Disallow: /dashboard
                Disallow: /profile
                Disallow: /messages
                Disallow: /bookings
                Disallow: /favorites

                Sitemap: %s/sitemap.xml
                """.formatted(siteUrl);
    }

    @Transactional(readOnly = true)
    public String sitemap() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8"?>
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                """);
        for (String path : List.of("/", "/guides", "/cost", "/privacy", "/terms")) {
            addUrl(xml, path, null);
        }
        guideService.published().forEach(guide -> addUrl(xml, "/guides/" + guide.slug(), null));
        roomRepository.findSitemapEntries(Limit.of(MAX_SITEMAP_URLS - 200))
                .forEach(room -> addUrl(xml, "/rooms/" + room.getId(),
                        room.getUpdatedAt() == null ? null : room.getUpdatedAt().toLocalDate().toString()));
        return xml.append("</urlset>\n").toString();
    }

    private void addUrl(StringBuilder xml, String path, String lastModified) {
        xml.append("  <url><loc>").append(HtmlUtils.htmlEscape(siteUrl + path)).append("</loc>");
        if (lastModified != null) {
            xml.append("<lastmod>").append(lastModified).append("</lastmod>");
        }
        xml.append("</url>\n");
    }

    // -------------------------------------------------------------------- pages

    // Not @Transactional: a missing listing would mark a surrounding transaction as failed,
    // and turn the "not found" page into a 500.

    /** Tags for the document's head. */
    public String head(String path) {
        PageMeta page = describe(path);
        String title = escape(page.title());
        String description = escape(shorten(page.description(), 160));
        String url = escape(siteUrl + page.path());
        String image = escape(page.image());

        StringBuilder html = new StringBuilder();
        html.append("<title>").append(title).append("</title>\n");
        html.append(meta("name", "description", description));
        html.append(meta("name", "robots", page.indexable() && indexable ? "index, follow" : "noindex"));
        html.append("<link rel=\"canonical\" href=\"").append(url).append("\" />\n");
        html.append(meta("property", "og:site_name", SITE));
        html.append(meta("property", "og:type", "website"));
        html.append(meta("property", "og:title", title));
        html.append(meta("property", "og:description", description));
        html.append(meta("property", "og:url", url));
        html.append(meta("property", "og:image", image));
        html.append(meta("name", "twitter:card", "summary_large_image"));
        if (page.jsonLd() != null) {
            html.append("<script type=\"application/ld+json\">").append(toJson(page.jsonLd())).append("</script>\n");
        }
        return html.toString();
    }

    /** The page's text, for readers that do not run JavaScript. */
    public String body(String path) {
        return describe(path).bodyHtml();
    }

    private PageMeta describe(String path) {
        try {
            Matcher room = ROOM.matcher(path);
            if (room.matches()) {
                return room(roomService.findById(Long.valueOf(room.group(1))));
            }
            Matcher guide = GUIDE.matcher(path);
            if (guide.matches()) {
                return guide(guideService.bySlug(guide.group(1)));
            }
        } catch (ResourceNotFoundException gone) {
            return hiddenFromSearch(path, "Page not found");
        }
        return switch (path) {
            case "/", "" -> home();
            case "/guides" -> guides();
            case "/cost" -> page("/cost", "What will rent really cost me?",
                    "Free calculator: estimate French housing benefit (APL) and check whether Visale can be your guarantor. "
                            + "No account needed.");
            case "/privacy" -> page("/privacy", "Privacy policy", "What AccomFinder stores about you, why, and for how long.");
            case "/terms" -> page("/terms", "Terms of use", "The rules for using AccomFinder.");
            default -> hiddenFromSearch(path, SITE);
        };
    }

    private PageMeta home() {
        StringBuilder list = new StringBuilder(heading("Find a place to live in Paris", TAGLINE)).append("<ul>");
        roomRepository.findSitemapEntries(Limit.of(30)).forEach(room ->
                list.append(link("/rooms/" + room.getId(), room.getTitle() + ", " + room.getCity())));
        list.append("</ul>").append(guideLinks());

        Map<String, Object> site = schema("WebSite");
        site.put("name", SITE);
        site.put("url", siteUrl + "/");
        site.put("description", TAGLINE);
        return new PageMeta("Find a place to live in Paris - " + SITE, TAGLINE, "/", defaultImage(), true, site,
                list.toString());
    }

    private PageMeta guides() {
        PageMeta page = page("/guides", "Guides to renting in France",
                "Housing benefit, guarantors, paperwork and rental scams, explained for people new to France.");
        return new PageMeta(page.title(), page.description(), page.path(), page.image(), true, null,
                page.bodyHtml() + guideLinks());
    }

    private PageMeta guide(GuideDetail guide) {
        Map<String, Object> article = schema("Article");
        article.put("headline", guide.title());
        article.put("description", guide.summary());
        article.put("url", siteUrl + "/guides/" + guide.slug());
        article.put("inLanguage", "en");
        if (guide.lastVerified() != null) {
            article.put("dateModified", guide.lastVerified());
        }
        article.put("publisher", Map.of("@type", "Organization", "name", SITE, "url", siteUrl + "/"));

        StringBuilder text = new StringBuilder(heading(guide.title(), guide.summary()));
        for (String block : (guide.body() == null ? "" : guide.body()).split("\\n\\s*\\n")) {
            String plain = escape(block.trim().replace("**", ""));
            if (plain.startsWith("## ")) {
                text.append("<h2>").append(plain.substring(3)).append("</h2>");
            } else if (!plain.isEmpty()) {
                text.append("<p>").append(plain).append("</p>");
            }
        }
        return new PageMeta(guide.title() + " - " + SITE, guide.summary(), "/guides/" + guide.slug(), defaultImage(),
                true, article, text.toString());
    }

    private PageMeta room(RoomResponse room) {
        String path = "/rooms/" + room.id();
        String facts = "%s in %s, €%s per month%s.".formatted(label(room.roomType()), room.city(),
                room.price().stripTrailingZeros().toPlainString(),
                room.sizeSqm() == null ? "" : ", " + room.sizeSqm() + " m²");
        String details = room.description() == null || room.description().isBlank() ? "" : " " + room.description();
        boolean available = Boolean.TRUE.equals(room.available());

        Map<String, Object> address = new LinkedHashMap<>();
        address.put("@type", "PostalAddress");
        address.put("addressLocality", room.city());
        if (room.postalCode() != null) address.put("postalCode", room.postalCode());
        if (room.address() != null) address.put("streetAddress", room.address());
        address.put("addressCountry", room.country() == null ? "France" : room.country());

        Map<String, Object> home = new LinkedHashMap<>();
        home.put("@type", room.roomType() == RoomType.HOUSE ? "House"
                : room.roomType() == RoomType.SHARED ? "Room" : "Apartment");
        home.put("name", room.title());
        home.put("address", address);
        if (room.sizeSqm() != null) {
            home.put("floorSize", Map.of("@type", "QuantitativeValue", "value", room.sizeSqm(), "unitCode", "MTK"));
        }
        if (room.latitude() != null && room.longitude() != null) {
            home.put("geo", Map.of("@type", "GeoCoordinates",
                    "latitude", room.latitude(), "longitude", room.longitude()));
        }

        Map<String, Object> listing = schema("RealEstateListing");
        listing.put("name", room.title());
        listing.put("description", facts + details);
        listing.put("url", siteUrl + path);
        List<String> images = new ArrayList<>();
        if (room.images() != null) room.images().forEach(image -> images.add(absolute(image)));
        if (!images.isEmpty()) listing.put("image", images);
        listing.put("mainEntity", home);
        listing.put("offers", Map.of("@type", "Offer",
                "businessFunction", "http://purl.org/goodrelations/v1#LeaseOut",
                "availability", "https://schema.org/" + (available ? "InStock" : "OutOfStock"),
                "priceSpecification", Map.of("@type", "UnitPriceSpecification",
                        "price", room.price(), "priceCurrency", "EUR", "unitText", "MONTH")));

        // A listing the scam check flags is still shown, with its warning, but we do not advertise it.
        boolean trusted = !"high".equals(room.riskLevel());
        String text = heading(room.title(), facts) + "<p>" + (available ? "Available now" : "Currently taken") + "</p>"
                + "<p>" + escape(details.trim()) + "</p>";
        return new PageMeta(room.title() + ", " + room.city() + " - " + SITE, facts + details, path,
                images.isEmpty() ? defaultImage() : images.get(0), trusted, listing, text);
    }

    private PageMeta page(String path, String title, String description) {
        return new PageMeta(title + " - " + SITE, description, path, defaultImage(), true, null,
                heading(title, description));
    }

    private PageMeta hiddenFromSearch(String path, String title) {
        return new PageMeta(title, TAGLINE, path, defaultImage(), false, null, heading(title, TAGLINE));
    }

    // ------------------------------------------------------------------ helpers

    private String guideLinks() {
        StringBuilder html = new StringBuilder("<h2>Guides</h2><ul>");
        for (GuideSummary guide : guideService.published()) {
            html.append(link("/guides/" + guide.slug(), guide.title()));
        }
        return html.append("</ul>").toString();
    }

    private static String link(String path, String text) {
        return "<li><a href=\"" + escape(path) + "\">" + escape(text) + "</a></li>";
    }

    private static String heading(String title, String intro) {
        return "<h1>" + escape(title) + "</h1><p>" + escape(intro) + "</p>";
    }

    private static String meta(String key, String name, String escapedContent) {
        return "<meta " + key + "=\"" + name + "\" content=\"" + escapedContent + "\" />\n";
    }

    private String defaultImage() {
        return siteUrl + "/og.png";
    }

    private String absolute(String image) {
        return image.startsWith("/") ? siteUrl + image : image;
    }

    private static String label(RoomType type) {
        return switch (type) {
            case STUDIO -> "Studio";
            case SHARED -> "Shared room";
            case APARTMENT -> "Apartment";
            case HOUSE -> "House";
        };
    }

    private static String shorten(String text, int max) {
        String oneLine = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max - 1).trim() + "…";
    }

    private static String escape(String text) {
        return text == null ? "" : HtmlUtils.htmlEscape(text, "UTF-8");
    }

    /** "<" is escaped so a listing titled "</script>..." cannot break out of the script tag. */
    private String toJson(Map<String, Object> data) {
        try {
            return json.writeValueAsString(data).replace("<", "\\u003c");
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Map<String, Object> schema(String type) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("@context", "https://schema.org");
        data.put("@type", type);
        return data;
    }
}
