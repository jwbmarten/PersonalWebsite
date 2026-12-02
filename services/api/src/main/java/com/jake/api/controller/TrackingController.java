package com.jake.api.controller;

import com.jake.api.service.TrackingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

@RestController
public class TrackingController {
  // Cloudflare sends ISO 3166-1 alpha-2 codes (plus XX/T1); page_views.country is CHAR(2).
  private static final Pattern COUNTRY_CODE = Pattern.compile("[A-Za-z0-9]{2}");

  private final TrackingService tracking;
  public TrackingController(TrackingService tracking) { this.tracking = tracking; }

  @PostMapping("/track")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public void track(
      HttpServletRequest req,
      @RequestParam(value = "path", required = false) String path,
      @RequestHeader(value = "Referer", required = false) String referer,
      @RequestHeader(value = "CF-IPCountry", required = false) String country,
      @RequestHeader(value = "CF-Connecting-IP", required = false) String ip,
      @RequestHeader(value = "CF-Ray", required = false) String ray,
      @RequestHeader(value = "User-Agent", required = false) String ua
  ) {
    if (path == null && referer != null) {
      try {
        var u = URI.create(referer);
        if (u.getHost() != null && u.getHost().equalsIgnoreCase(req.getServerName())) {
          path = u.getRawPath() + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
        }
      } catch (IllegalArgumentException ignored) {}
    }
    // page_views.path is NOT NULL: reject instead of failing with a 500 at insert time.
    if (path == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "path is required");
    }
    tracking.logVisit(path, normalizeCountry(country), ip, referer, ua, ray);
  }

  /** Returns an upper-case two-character code, or null (unknown) for anything else. */
  static String normalizeCountry(String country) {
    if (country == null) return null;
    String c = country.trim();
    return COUNTRY_CODE.matcher(c).matches() ? c.toUpperCase(Locale.ROOT) : null;
  }
}
