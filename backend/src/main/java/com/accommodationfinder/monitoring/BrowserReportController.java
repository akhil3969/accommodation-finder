package com.accommodationfinder.monitoring;

import com.accommodationfinder.exception.TooManyRequestsException;
import com.accommodationfinder.security.RateLimiter;
import com.accommodationfinder.service.PageViewService;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

/**
 * What the browser reports back: crashes the server would never hear about, and how fast
 * pages really load for visitors. Anonymous: no user, no IP address and no cookie is stored.
 */
@RestController
@RequestMapping("/api/public")
@Tag(name = "Monitoring", description = "Browser crashes, page speed and visit counts")
public class BrowserReportController {

    private static final Logger log = LoggerFactory.getLogger(BrowserReportController.class);

    public record BrowserError(@NotBlank @Size(max = 500) String message,
                               @Size(max = 4000) String stack,
                               @Size(max = 200) String page) {
    }

    /** One Core Web Vital, see https://web.dev/articles/vitals. Milliseconds, except CLS. */
    public record WebVital(@NotNull @Pattern(regexp = "LCP|INP|CLS|FCP|TTFB") String name,
                           @NotNull @PositiveOrZero Double value) {
    }

    public record PageViewed(@NotBlank @Size(max = 200) String path) {
    }

    private final PageViewService pageViews;
    private final AlertService alerts;
    private final RateLimiter rateLimiter;
    private final MeterRegistry metrics;

    public BrowserReportController(PageViewService pageViews, AlertService alerts, RateLimiter rateLimiter, MeterRegistry metrics) {
        this.pageViews = pageViews;
        this.alerts = alerts;
        this.rateLimiter = rateLimiter;
        this.metrics = metrics;
    }

    @PostMapping("/errors")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Report a crash in the browser")
    public void error(@Valid @RequestBody BrowserError error, HttpServletRequest request) {
        var limit = rateLimiter.tryAcquire("browser-errors|" + request.getRemoteAddr(), 10, Duration.ofMinutes(1));
        if (!limit.allowed()) {
            throw new TooManyRequestsException("Too many reports", limit.retryAfterSeconds());
        }
        metrics.counter("browser.errors").increment();
        log.error("Browser error on {}: {}\n{}", oneLine(error.page()), oneLine(error.message()),
                error.stack() == null ? "" : error.stack().replaceAll("[\\p{Cntrl}&&[^\n]]", " "));
        // One key for all of them: anyone can call this, so it must not be able to flood the channel.
        alerts.send("browser-error", "Something crashed in a visitor's browser. Search the log for \"Browser error\".");
    }

    @PostMapping("/vitals")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Report one page speed measurement")
    public void vital(@Valid @RequestBody WebVital vital) {
        DistributionSummary.builder("web.vitals").tag("name", vital.name())
                .publishPercentiles(0.5, 0.75, 0.95).register(metrics).record(vital.value());
    }

    @PostMapping("/page-views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Count one page view")
    public void pageView(@Valid @RequestBody PageViewed view) {
        pageViews.record(view.path());
    }

    /** Keeps a visitor from forging extra log lines. */
    private static String oneLine(String text) {
        return text == null ? "-" : text.replaceAll("\\p{Cntrl}", " ");
    }
}
