package com.jake.api.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/stats")
public class StatsController {

  // Query parameter bounds. Out-of-range values return 400 via Spring MVC's built-in
  // method validation instead of reaching SQL (a negative LIMIT used to cause a 500).
  static final int MAX_DAYS = 365;
  static final int MAX_LIMIT = 100;

  private final JdbcTemplate jdbc;

  public StatsController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/summary")
  public Map<String, Object> summary(@RequestParam(defaultValue = "14") @Min(1) @Max(MAX_DAYS) int days) {
    Integer total = jdbc.queryForObject(
        "select count(*) from page_views where created_at >= now() - make_interval(days => ?)",
        Integer.class, days);

    Integer uniques = jdbc.queryForObject(
        "select count(distinct ip) from page_views where created_at >= now() - make_interval(days => ?)",
        Integer.class, days);

    Integer countries = jdbc.queryForObject(
        "select count(distinct country) from page_views where created_at >= now() - make_interval(days => ?)",
        Integer.class, days);

    return Map.of(
        "totalVisits", total,
        "uniqueVisitors", uniques,
        "countries", countries,
        "sinceDays", days
    );
  }

  @GetMapping("/traffic-by-day")
  public List<Map<String, Object>> byDay(@RequestParam(defaultValue = "14") @Min(1) @Max(MAX_DAYS) int days) {
    // Days are UTC calendar days, stated explicitly so the result does not depend on the
    // JVM/session timezone (see docs/date-time-conventions.md).
    return jdbc.query(
        "select to_char(created_at at time zone 'UTC', 'YYYY-MM-DD') as date, " +
        "       count(*) as visits " +
        "from page_views " +
        "where created_at >= now() - make_interval(days => ?) " +
        "group by 1 order by 1",
        (rs, i) -> Map.of("date", rs.getString("date"), "visits", rs.getInt("visits")),
        days
    );
    }
  
  @GetMapping("/top-pages")
  public List<Map<String, Object>> topPages(@RequestParam(defaultValue = "10") @Min(1) @Max(MAX_LIMIT) int limit) {
    return jdbc.query(
        "select " + VisitUrls.PATH_SQL + " as path, count(*) as hits " +
        "from page_views group by 1 order by hits desc, 1 limit ?",
        (rs, i) -> Map.of("path", rs.getString("path"), "hits", rs.getInt("hits")),
        limit
    );
  }

  @GetMapping("/top-referrers")
  public List<Map<String, Object>> topReferrers(@RequestParam(defaultValue = "10") @Min(1) @Max(MAX_LIMIT) int limit) {
    // The host only: never user information, a port, a path, a query or a fragment (VisitUrls).
    return jdbc.query(
        "select coalesce(" + VisitUrls.REFERRER_HOST_SQL + ", '(direct / none)') as domain, " +
        "       count(*) as hits " +
        "from page_views " +
        "group by 1 order by hits desc, 1 limit ?",
        (rs, i) -> Map.of("domain", rs.getString("domain"), "hits", rs.getInt("hits")),
        limit
    );
  }

  @GetMapping("/top-countries")
  public List<Map<String, Object>> topCountries(@RequestParam(defaultValue = "10") @Min(1) @Max(MAX_LIMIT) int limit) {
      return jdbc.query(
          "select country, count(*) as hits " +
          "from page_views " +
          "where country is not null " +
          "group by country " +
          "order by hits desc " +
          "limit ?",
          (rs, i) -> Map.of(
              "country", rs.getString("country"),
              "hits", rs.getInt("hits")
          ),
          limit
      );
  }

  @GetMapping("/recent")
  public List<Map<String, Object>> recent(@RequestParam(defaultValue = "20") @Min(1) @Max(MAX_LIMIT) int limit) {
    return jdbc.query(
        "select created_at as ts, country, path, referrer " +
        "from page_views order by created_at desc limit ?",
        (rs, i) -> {
          java.util.Map<String, Object> m = new java.util.HashMap<>();
          java.sql.Timestamp t = rs.getTimestamp("ts");
          m.put("ts", t != null ? t.toInstant().toString() : null);
          m.put("country", rs.getString("country"));
          // Stored rows keep the full values; the public response gets the reduced forms.
          m.put("path", VisitUrls.pathOnly(rs.getString("path")));
          m.put("referrer", VisitUrls.referrerOrigin(rs.getString("referrer")));
          return m;
        },
        limit
    );
  }
}
