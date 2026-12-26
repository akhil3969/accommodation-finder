package com.accommodationfinder.seo;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Public files for crawlers, and the fragments nginx inserts into index.html (see frontend/nginx/default.conf). */
@Hidden
@RestController
public class SeoController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final SeoService seo;

    public SeoController(SeoService seo) {
        this.seo = seo;
    }

    @GetMapping("/robots.txt")
    public ResponseEntity<String> robots() {
        return cached(MediaType.TEXT_PLAIN).body(seo.robots());
    }

    @GetMapping("/sitemap.xml")
    public ResponseEntity<String> sitemap() {
        return cached(MediaType.APPLICATION_XML).body(seo.sitemap());
    }

    @GetMapping("/seo/head")
    public ResponseEntity<String> head(@RequestHeader(name = "X-Page-Path", defaultValue = "/") String path) {
        return ResponseEntity.ok().contentType(HTML).body(seo.head(path));
    }

    @GetMapping("/seo/body")
    public ResponseEntity<String> body(@RequestHeader(name = "X-Page-Path", defaultValue = "/") String path) {
        return ResponseEntity.ok().contentType(HTML).body(seo.body(path));
    }

    private static ResponseEntity.BodyBuilder cached(MediaType type) {
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic());
    }
}
