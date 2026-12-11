import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, it } from "node:test";

import { bestPlacing, headlineSize, longestWord, personalBest, resultUnit, winnerContext } from "../src/lib/memorycard/achievements.ts";
import { ARCADE_ART, ARCADE_VARIANTS, arcadeLayout, screenNames, WIDE_SCREEN, WIDE_SCREEN_SCALE, wideScreenLayout, wideScreenMinHeight, wideScreenRows } from "../src/lib/memorycard/arcade.ts";
import { describeEligibility, eligibilityCount, formatAttempts, formatOrdinal, formatLongDate, formatRange, formatResult } from "../src/lib/memorycard/format.ts";
import { GAME_SLUGS } from "../src/lib/memorycard/games.ts";
import { paths } from "../src/lib/memorycard/paths.ts";
import { medalLabel, medalRequirement, playerChest } from "../src/lib/memorycard/medals.ts";
import { parsePreviewParam } from "../src/lib/memorycard/preview/mode.ts";
import {
  appliedRanking,
  DEFAULT_RANKING,
  describeRanking,
  explainRanking,
  parseRanking,
  RANKING_METHODS,
  RANKING_STORAGE_KEY,
  rankingColumn,
  readRanking,
  writeRanking,
} from "../src/lib/memorycard/ranking.ts";
import { shouldPlaySplash, SPLASH_SESSION_KEY, SPLASH_TIMING } from "../src/lib/memorycard/splash.ts";
import {
  addDays,
  ALL_TIME,
  customRangeProblem,
  daysBetween,
  isCalendarDate,
  gamesAheadOf,
  latestListedDate,
  latestResultsDate,
  maxSelectableDate,
  overviewDate,
  OVERVIEW_WINDOW_DAYS,
  PERFORMANCE_WINDOWS,
  PLAYER_WINDOW_DAYS,
  presetRange,
  todayIn,
  windowEnding,
} from "../src/lib/memorycard/ranges.ts";
import {
  calendarMonths,
  calendarWeeks,
  collectionStart,
  combinedPerformance,
  countTicks,
  geoHistoryDayHeatmap,
  mapTapDayHeatmap,
  geoRoundMix,
  geoRoundTiers,
  geoTiersShown,
  guessMix,
  unrecognisedGeoSymbols,
  performanceByDay,
  performanceLevel,
  scoreAxis,
  scoreboardRows,
  shares,
  defaultDirection,
  sortEntries,
  splitLeaderboard,
  winnerSummary,
  boardsByGame,
} from "../src/lib/memorycard/transform.ts";
import type { Board, Breakdown, Catalog, Daily, HistoryPoint, Leaderboard, LeaderboardEntry, MedalTable, PlayerDirectory, PuzzleList, Records } from "../src/lib/memorycard/types.ts";
import { gameSortParam, parseDate, parseGame, parseGameSort, parseRange, parseSort, periodLabel, withParams } from "../src/lib/memorycard/urlState.ts";

// The synthetic preview fixtures, recorded from the real API (MemorycardPreviewFixturesTest).
const FIXTURES = JSON.parse(
  readFileSync(new URL("../src/lib/memorycard/preview/fixtures.json", import.meta.url), "utf8"),
) as Record<string, unknown> & { _meta: { today: string } };
const TODAY = FIXTURES._meta.today;
const fixture = <T>(path: string): T => {
  assert.ok(path in FIXTURES, `fixture recorded for ${path}`);
  return FIXTURES[path] as T;
};

function inZone<T>(tz: string, fn: () => T): T {
  const previous = process.env.TZ;
  process.env.TZ = tz;
  try {
    return fn();
  } finally {
    if (previous === undefined) delete process.env.TZ;
    else process.env.TZ = previous;
  }
}

const ZONES = ["America/New_York", "America/Los_Angeles", "UTC", "Asia/Tokyo", "Pacific/Kiritimati", "Pacific/Pago_Pago"];

describe("Memorycard dates and ranges", () => {
  it("accepts only real calendar dates", () => {
    assert.ok(isCalendarDate("2028-02-29"));
    for (const bad of ["2026-02-29", "2026-13-01", "2026-3-01", "tomorrow", "", null, 20261203]) {
      assert.equal(isCalendarDate(bad), false, String(bad));
    }
  });

  it("does date arithmetic on calendar days in every timezone", () => {
    for (const tz of ZONES) {
      inZone(tz, () => {
        assert.equal(addDays("2026-12-31", 1), "2027-01-01");
        assert.equal(addDays("2028-03-01", -1), "2028-02-29");
        assert.equal(addDays("2026-03-08", 1), "2026-03-09"); // a US DST change
        assert.equal(daysBetween("2026-11-04", "2026-12-03"), 29);
      });
    }
  });

  it("takes today from the reporting zone, not the viewer's", () => {
    // 03:30Z on Dec 4 is still Dec 3 in New York, wherever the viewer is.
    const instant = new Date("2026-12-04T03:30:00Z");
    for (const tz of ZONES) {
      inZone(tz, () => assert.equal(todayIn("America/New_York", instant), "2026-12-03"));
    }
    assert.equal(todayIn("America/New_York", new Date("2026-12-04T05:00:00Z")), "2026-12-04");
    // Around the spring-forward gap and the year end.
    assert.equal(todayIn("America/New_York", new Date("2026-03-08T06:59:00Z")), "2026-03-08");
    assert.equal(todayIn("America/New_York", new Date("2027-01-01T04:59:59Z")), "2026-12-31");
  });

  it("rolls the reporting day over at midnight New York time, wherever the viewer is", () => {
    // EST (UTC−5) in winter, EDT (UTC−4) in summer; the viewer's own zone never matters.
    for (const tz of [...ZONES, "Etc/GMT+11", "Etc/GMT-14"]) {
      inZone(tz, () => {
        assert.equal(todayIn("America/New_York", new Date("2026-12-04T04:59:59.999Z")), "2026-12-03");
        assert.equal(todayIn("America/New_York", new Date("2026-12-04T05:00:00Z")), "2026-12-04");
        assert.equal(todayIn("America/New_York", new Date("2026-07-04T03:59:59Z")), "2026-07-03");
        assert.equal(todayIn("America/New_York", new Date("2026-07-04T04:00:00Z")), "2026-07-04");
        // Fall back (Nov 1, 2026): midnight is still 04:00Z on the day of the change.
        assert.equal(todayIn("America/New_York", new Date("2026-11-01T03:59:59Z")), "2026-10-31");
        assert.equal(todayIn("America/New_York", new Date("2026-11-01T04:00:00Z")), "2026-11-01");
        // Leap day.
        assert.equal(todayIn("America/New_York", new Date("2028-03-01T04:59:59Z")), "2028-02-29");
      });
    }
  });

  it("builds presets ending today and bounds custom ranges at 366 days", () => {
    assert.deepEqual(presetRange("7d", "2026-12-03"), { from: "2026-11-27", to: "2026-12-03" });
    assert.deepEqual(presetRange("30d", "2026-12-03"), { from: "2026-11-04", to: "2026-12-03" });
    assert.deepEqual(presetRange("all", "2026-12-03"), ALL_TIME);
    assert.equal(presetRange("custom", "2026-12-03"), null);
    assert.equal(customRangeProblem("2025-03-01", "2026-03-01"), null); // 366 days
    assert.match(customRangeProblem("2025-02-28", "2026-03-01") ?? "", /366/);
    assert.match(customRangeProblem("2026-03-02", "2026-03-01") ?? "", /before/);
    assert.ok(customRangeProblem(undefined, "2026-03-01"));
    assert.deepEqual(windowEnding("2026-03-01", OVERVIEW_WINDOW_DAYS), { from: "2026-01-31", to: "2026-03-01" });
  });

  it("follows the latest results unless a selectable date is chosen, and keeps a chosen date pinned", () => {
    const catalog = (latest: Array<string | null>): Catalog => ({
      reportingZone: "America/New_York",
      games: latest.map((date, i) => ({
        slug: `g${i}`, name: `G${i}`, puzzleKind: "date", metric: "score", higherIsBetter: true,
        latestPuzzle: date === null ? undefined : { puzzleKey: date, puzzleDate: date },
      })),
    });
    const today = "2026-12-03";
    // The latest day with results (D143): today once any game has one, else the newest earlier day.
    assert.equal(latestResultsDate(catalog(["2026-12-03", "2026-12-01"]), today), today);
    assert.equal(latestResultsDate(catalog(["2026-12-01", "2026-12-02", null]), today), "2026-12-02");
    // A game already on tomorrow's puzzle (D144): its own latest result on or before today
    // decides, read from its puzzle list; tomorrow's results never make today the default.
    const tomorrow = catalog(["2026-12-04", "2026-12-01"]);
    assert.deepEqual(gamesAheadOf(tomorrow, today), ["g0"]);
    assert.equal(latestResultsDate(tomorrow, today, { g0: "2026-12-02" }), "2026-12-02");
    assert.equal(latestResultsDate(tomorrow, today, { g0: null }), "2026-12-01");
    assert.equal(latestResultsDate(tomorrow, today, { g0: today }), today);
    assert.equal(latestResultsDate(catalog(["2026-12-04"]), today, { g0: null }), today); // nothing earlier: today's empty state
    const list = (days: Array<[string, number]>): PuzzleList => ({
      game: "g0", puzzles: days.map(([puzzleDate, participants]) => ({ puzzleKey: puzzleDate, puzzleDate, participants, competitive: participants > 1 })),
      hardest: [], easiest: [],
    });
    assert.equal(latestListedDate(list([["2026-12-04", 3], ["2026-12-03", 0], ["2026-12-02", 2], ["2026-11-30", 1]]), today), "2026-12-02");
    assert.equal(latestListedDate(list([["2026-12-04", 3]]), today), null);
    // No results at all: today and its empty state.
    assert.equal(latestResultsDate(catalog([null, null]), today), today);

    // No ?date=: the latest results, here two days ago.
    const stale = catalog(["2026-12-01", "2026-11-30"]);
    const max = maxSelectableDate(stale, today);
    assert.deepEqual(overviewDate(undefined, latestResultsDate(stale, today), max), { date: "2026-12-01", following: true });
    // A recap link or a stepped-to date is kept, including today with no results yet.
    assert.deepEqual(overviewDate("2026-11-28", latestResultsDate(stale, today), max), { date: "2026-11-28", following: false });
    assert.deepEqual(overviewDate(today, latestResultsDate(stale, today), max), { date: today, following: false });
    // Today's first result arrives: the followed day moves to today; a pinned one stays.
    const fresh = catalog(["2026-12-01", today]);
    assert.deepEqual(overviewDate(undefined, latestResultsDate(fresh, today), max), { date: today, following: true });
    assert.deepEqual(overviewDate("2026-12-01", latestResultsDate(fresh, today), max), { date: "2026-12-01", following: false });
    // Past midnight with nothing yet: still yesterday's results.
    assert.deepEqual(overviewDate(undefined, latestResultsDate(fresh, "2026-12-04"), "2026-12-04"), { date: today, following: true });
    // A puzzle already dated tomorrow is reachable but never the default; a date past it is ignored.
    const ahead = catalog(["2026-12-04"]);
    const aheadMax = maxSelectableDate(ahead, today);
    assert.deepEqual(overviewDate(undefined, latestResultsDate(ahead, today), aheadMax), { date: today, following: true });
    assert.deepEqual(overviewDate("2026-12-04", latestResultsDate(ahead, today), aheadMax), { date: "2026-12-04", following: false });
    assert.deepEqual(overviewDate("2026-12-05", latestResultsDate(ahead, today), aheadMax), { date: today, following: true });
    assert.equal(maxSelectableDate(ahead, today), "2026-12-04");
    assert.equal(maxSelectableDate(catalog(["2026-12-01"]), today), today);
  });
});

describe("Memorycard URL state", () => {
  it("ignores invalid values", () => {
    const q = (s: string) => new URLSearchParams(s);
    assert.equal(parseDate(q("date=2026-12-02")), "2026-12-02");
    assert.equal(parseDate(q("date=2026-02-30")), undefined);
    assert.equal(parseGame(q("game=worldle")), "maptap");
    assert.equal(parseGame(q("game=tradle")), "tradle");
    assert.deepEqual(parseRange(q("range=bogus"), "2026-12-03").range, { from: "2026-11-04", to: "2026-12-03" });
    assert.deepEqual(parseRange(q("range=all"), "2026-12-03").range, {});
    const custom = parseRange(q("range=custom&from=2026-10-01&to=2026-10-31"), "2026-12-03");
    assert.deepEqual(custom.range, { from: "2026-10-01", to: "2026-10-31" });
    const broken = parseRange(q("range=custom&from=2026-10-31&to=nope"), "2026-12-03");
    assert.equal(broken.range, null);
    assert.equal(broken.from, "2026-10-31");
    assert.ok(broken.problem);
    // Panel footers name the timeframe in words.
    assert.equal(periodLabel(parseRange(q("range=all"), "2026-12-03")), "All time");
    assert.equal(periodLabel(broken), "Custom range");
    assert.equal(periodLabel(parseRange(q("range=7d"), "2026-12-03")), `Past 7 days · ${formatRange("2026-11-27", "2026-12-03")}`);
    assert.equal(periodLabel(parseRange(q("range=30d"), "2026-12-03")), `Past 30 days · ${formatRange("2026-11-04", "2026-12-03")}`);
    assert.equal(periodLabel(custom), formatRange("2026-10-01", "2026-10-31"));
    assert.deepEqual(parseSort(q("sort=drop%20table&dir=sideways")), { key: "rank", dir: "asc" });
    assert.deepEqual(parseSort(q("sort=winPercent&dir=desc")), { key: "winPercent", dir: "desc" });
    // Each leaderboard keeps its own sort.
    const both = q("maptapSort=average-desc&tradleSort=drop-up");
    assert.deepEqual(parseGameSort(both, "maptap"), { key: "average", dir: "desc" });
    assert.deepEqual(parseGameSort(both, "geohistory"), { key: "rank", dir: "asc" });
    assert.deepEqual(parseGameSort(both, "tradle"), { key: "rank", dir: "asc" });
    assert.equal(gameSortParam({ key: "rank", dir: "asc" }), null);
    assert.equal(gameSortParam({ key: "form", dir: "asc" }), "form-asc");
    assert.equal(withParams(q("a=1&b=2"), { a: null, c: "3" }).toString(), "b=2&c=3");
  });

  it("reads preview modes only from known values", () => {
    assert.equal(parsePreviewParam("1"), "on");
    assert.equal(parsePreviewParam("partial"), "partial");
    assert.equal(parsePreviewParam("medals-full"), "medals-full");
    assert.equal(parsePreviewParam("medals-error"), "medals-error");
    assert.equal(parsePreviewParam("medals-loading"), "medals-loading");
    assert.equal(parsePreviewParam("0"), "off");
    assert.equal(parsePreviewParam("<script>"), null);
    assert.equal(parsePreviewParam(null), null);
  });
});

describe("Memorycard formatting", () => {
  it("formats results by game", () => {
    assert.equal(formatAttempts(true, 3, 6), "3/6");
    assert.equal(formatAttempts(false, 6, 6), "X/6");
    assert.equal(formatResult({ score: 1000 }), "1,000");
    assert.equal(formatResult({ solved: false, attempts: 6, maxAttempts: 6 }), "X/6");
    assert.equal(formatLongDate("2026-12-03"), "Thu, Dec 3, 2026");
    assert.equal(formatRange("2026-11-04", "2026-12-03"), "Nov 4 – Dec 3, 2026");
    assert.equal(formatRange(undefined, undefined), "All time");
  });

  it("writes places as ordinals for record context", () => {
    assert.deepEqual([1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101, 111, 112].map(formatOrdinal),
      ["1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "101st", "111th", "112th"]);
  });

  it("describes the eligibility rule from the response, not constants", () => {
    assert.equal(describeEligibility({ fraction: 0.35 }), "Minimum 35% participation required to qualify.");
    assert.equal(describeEligibility({ fraction: 0.125 }), "Minimum 12.5% participation required to qualify.");
    assert.equal(eligibilityCount(44, 16), "16 of 44 puzzles");
    assert.equal(eligibilityCount(1, 1), "1 of 1 puzzle");
  });
});

describe("Memorycard transforms", () => {
  it("lays out the day's GeoHistory rounds as recorded symbols and tiers, never numbers", () => {
    const board: Board = {
      game: "geohistory", puzzleKey: "1", puzzleDate: "2026-11-20", participants: 3, competitive: true, winningMargin: 0,
      group: {},
      entries: [
        { rank: 1, player: { slug: "a", name: "A" }, winner: true, score: 900, maxScore: 1000,
          details: { rounds: [{ symbol: "📜", tier: "perfect" }, { symbol: "🟢", tier: "great" }, { symbol: "🟡", tier: "ballpark" },
            { symbol: "🔴", tier: "off" }, { symbol: "◆", tier: null }] } },
        { rank: 1, player: { slug: "b", name: "B" }, winner: true, score: 900, maxScore: 1000, details: { rounds: [] } },
        { rank: 3, player: { slug: "c", name: "C" }, winner: false, score: 400, maxScore: 1000, details: { rounds: [] } },
      ],
    };
    const rows = geoHistoryDayHeatmap(board);
    assert.deepEqual(rows.map((r) => [r.player.slug, r.total, r.highlight]), [["a", "900", true], ["b", "900", true], ["c", "400", false]]);
    assert.deepEqual(rows[0].symbols!.map((c) => c.tier), ["perfect", "great", "ballpark", "off", "unknown"]);
    assert.equal(rows[0].symbols![4].symbol, "◆");
    assert.deepEqual(rows[0].values, []);
    assert.deepEqual(geoHistoryDayHeatmap(undefined), []);
  });

  it("joins a day's boards into one row per player with no total", () => {
    const daily = fixture<Daily>(paths.daily("2026-11-20"));
    const rows = scoreboardRows(daily);
    // Ordered by average daily rank (D85): each row's average is no worse than the next one's.
    const average = (r: (typeof rows)[number]) => {
      const ranks = Object.values(r.cells).map((c) => c!.entry.rank);
      return ranks.reduce((s, x) => s + x, 0) / ranks.length;
    };
    for (let i = 1; i < rows.length; i++) assert.ok(average(rows[i - 1]) <= average(rows[i]));
    for (const row of rows) {
      assert.deepEqual(Object.keys(row).sort(), ["cells", "player"]);
      for (const cell of Object.values(row.cells)) assert.ok(cell);
    }
    // The synthetic tie: Falcon and Otter share first place at MapTap.
    const tied = rows.filter((r) => r.cells.maptap?.tied).map((r) => r.player.name);
    assert.deepEqual(tied, ["Falcon", "Otter"]);
    assert.equal(boardsByGame(daily).maptap?.winningMargin, 0);
  });

  it("orders the daily scoreboard by average daily rank, then games played, then name", () => {
    const entry = (slug: string, rank: number) => ({ rank, player: { slug, name: slug[0].toUpperCase() + slug.slice(1) },
      winner: rank === 1, score: 1000 - rank, maxScore: 1000, details: {} });
    const board = (game: string, entries: ReturnType<typeof entry>[]) => ({
      game, puzzleKey: "2026-12-05", puzzleDate: "2026-12-05", participants: entries.length, competitive: true,
      group: {}, entries,
    }) as unknown as Board;
    const day = (boards: Board[]) => ({ date: "2026-12-05", boards }) as unknown as Daily;
    const order = (d: Daily) => scoreboardRows(d).map((r) => r.player.slug);

    // Only the games played count, so a missing game is not penalized.
    assert.deepEqual(order(day([
      board("maptap", [entry("ann", 1), entry("bea", 2), entry("cal", 3)]),
      board("tradle", [entry("bea", 1), entry("ann", 3)]),
    ])), ["bea", "ann", "cal"]); // bea 1.5, ann 2.0, cal 3.0
    // Tied ranks are the API's: two shared firsts both count as 1.
    assert.deepEqual(order(day([
      board("maptap", [entry("zed", 1), entry("amy", 1), entry("kim", 3)]),
    ])), ["amy", "zed", "kim"]);
    // An equal average goes to whoever played more games that day, then alphabetically.
    assert.deepEqual(order(day([
      board("maptap", [entry("solo", 2), entry("duo", 1), entry("abe", 2)]),
      board("geohistory", [entry("duo", 3)]),
    ])), ["duo", "abe", "solo"]); // duo (1+3)/2 = 2 with two games; abe and solo 2 with one, by name
    // Averages are compared exactly (rank sum × games), not rounded: 5/3 before 2.
    assert.deepEqual(order(day([
      board("maptap", [entry("p", 1), entry("q", 2)]),
      board("geohistory", [entry("q", 2), entry("p", 2)]),
      board("tradle", [entry("p", 2)]),
    ])), ["p", "q"]);
  });

  it("draws the day's MapTap heatmap as figures only, without emoji", () => {
    const rows = mapTapDayHeatmap(boardsByGame(fixture<Daily>(paths.daily("2026-11-20"))).maptap);
    assert.ok(rows.length > 0);
    for (const row of rows) {
      assert.deepEqual(Object.keys(row).sort(), ["highlight", "player", "total", "values"]);
      for (const v of row.values) assert.ok(v === null || typeof v === "number");
    }
  });

  it("gives count axes whole-number ticks from zero that reach the largest count", () => {
    assert.deepEqual(countTicks(0), [0, 1]);
    assert.deepEqual(countTicks(1), [0, 1]);
    assert.deepEqual(countTicks(5), [0, 1, 2, 3, 4, 5]);
    assert.deepEqual(countTicks(6), [0, 2, 4, 6]);
    assert.deepEqual(countTicks(7), [0, 2, 4, 6, 8]);
    assert.deepEqual(countTicks(12), [0, 5, 10, 15]);
    assert.deepEqual(countTicks(49), [0, 10, 20, 30, 40, 50]);
    for (let max = 0; max <= 300; max++) {
      const ticks = countTicks(max);
      assert.ok(ticks.every(Number.isInteger) && ticks[0] === 0 && ticks.length <= 6);
      assert.ok(ticks[ticks.length - 1] >= max);
    }
  });

  it("explains days without a winner", () => {
    const failed = boardsByGame(fixture<Daily>(paths.daily("2026-11-14"))).tradle;
    assert.deepEqual(winnerSummary(failed), { kind: "no-winner", reason: "Nobody solved it" });
    const solo = boardsByGame(fixture<Daily>(paths.daily("2026-10-05"))).geohistory;
    const soloSummary = winnerSummary(solo);
    assert.equal(soloSummary.kind, "solo");
    if (soloSummary.kind === "solo") assert.equal(soloSummary.result, solo!.entries[0]);
    // Winners carry the winning entry, so the Overview can show the winning result; tied winners
    // share its value.
    const tied = boardsByGame(fixture<Daily>(paths.daily("2026-11-29"))).tradle!;
    const tiedSummary = winnerSummary(tied);
    assert.equal(tiedSummary.kind, "winners");
    if (tiedSummary.kind === "winners") {
      assert.ok(tiedSummary.players.length > 1);
      const winners = tied.entries.filter((e) => e.winner);
      assert.equal(tiedSummary.result, winners[0]);
      assert.ok(winners.every((e) => e.attempts === tiedSummary.result.attempts && e.solved === tiedSummary.result.solved));
    }
    assert.deepEqual(winnerSummary(undefined), { kind: "no-results" });
    assert.deepEqual(fixture<Daily>(paths.daily("2026-10-12")).boards, []);
    assert.equal(boardsByGame(fixture<Daily>(paths.daily("2026-11-28"))).tradle, undefined);
  });

  it("sorts leaderboard columns without touching the API's ranks", () => {
    const board = fixture<Leaderboard>(paths.leaderboard("tradle", ALL_TIME, "win-rate"));
    const { ranked, ineligible } = splitLeaderboard(board);
    assert.ok(ranked.length > 0 && ineligible.length > 0, "the league has ranked and ineligible players");
    assert.ok(ineligible.every((e) => e.rank === undefined));
    const byPlayed = sortEntries(ranked, "played", "desc");
    assert.deepEqual(byPlayed.map((e) => e.played), [...ranked.map((e) => e.played)].sort((a, b) => b - a));
    assert.deepEqual(new Set(byPlayed.map((e) => e.rank)), new Set(ranked.map((e) => e.rank)));
    const entries = [
      { rank: 1, winPercent: 50 },
      { rank: 2 },
      { rank: 3, winPercent: 50 },
    ] as unknown as LeaderboardEntry[];
    assert.deepEqual(sortEntries(entries, "winPercent", "desc").map((e) => e.rank), [1, 3, 2]); // stable, missing last
  });

  it("lays calendars out in Sunday-first weeks", () => {
    const points = [{ puzzleKey: "2028-02-29", puzzleDate: "2028-02-29", score: 900, maxScore: 1000 }] as HistoryPoint[];
    const weeks = calendarWeeks(points, "2028-02-27", "2028-03-04");
    assert.equal(weeks.length, 1);
    assert.equal(weeks[0][0].date, "2028-02-27"); // a Sunday
    assert.equal(weeks[0][2].point?.score, 900);
    const year = calendarWeeks([], addDays(TODAY, -(PLAYER_WINDOW_DAYS - 1)), TODAY);
    assert.ok(year.length === 53 || year.length === 54);
    assert.ok(year[0].some((c) => c.outside));
    assert.equal(performanceLevel({ score: 1000, maxScore: 1000 } as HistoryPoint), 4);
    assert.equal(performanceLevel({ solved: false, attempts: 6, maxAttempts: 6 } as HistoryPoint), 0);
  });

  it("labels calendar months and marks days before the collection period", () => {
    const points = [{ puzzleKey: "2026-09-21", puzzleDate: "2026-09-21", score: 900, maxScore: 1000 }] as HistoryPoint[];
    const weeks = calendarWeeks(points, "2026-08-05", "2026-11-05", "2026-09-20");
    const cells = weeks.flat();
    const cell = (date: string) => cells.find((c) => c.date === date)!;
    assert.equal(cell("2026-09-19").uncollected, true); // in the window, before collection: no data
    assert.equal(cell("2026-09-20").uncollected, false); // collected, not played
    assert.equal(cell("2026-09-21").point?.score, 900);
    assert.equal(cell("2026-08-02").outside, true); // padding before the window
    assert.equal(cell("2026-08-02").uncollected, false);
    // Without a known start nothing is marked uncollected.
    assert.ok(calendarWeeks([], "2026-08-05", "2026-11-05").flat().every((c) => !c.uncollected));
    // Aug 5 starts in week 0; the 1sts of Sep, Oct and Nov start their weeks.
    const months = calendarMonths(weeks);
    assert.deepEqual(months.map((m) => m.month), ["2026-08", "2026-09", "2026-10", "2026-11"]);
    assert.equal(weeks[months[1].week].some((c) => c.date === "2026-09-01"), true);
    // A sliver of a month at the start is dropped rather than overlapping the next label.
    const sliver = calendarMonths(calendarWeeks([], "2026-08-30", "2026-10-31"));
    assert.deepEqual(sliver.map((m) => m.month), ["2026-09", "2026-10"]);
    // A full year has twelve or thirteen labels, in order, at least three weeks apart.
    const year = calendarMonths(calendarWeeks([], addDays(TODAY, -(PLAYER_WINDOW_DAYS - 1)), TODAY));
    assert.ok(year.length >= 12 && year.length <= 13);
    for (let i = 1; i < year.length; i++) assert.ok(year[i].week - year[i - 1].week >= 3 && year[i].month > year[i - 1].month);
  });

  it("takes the collection start from the public directory", () => {
    const directory = fixture<PlayerDirectory>("/games/players");
    const firsts = directory.players.flatMap((p) => p.games.filter((g) => g.game === "maptap").map((g) => g.firstPuzzleDate!));
    assert.equal(collectionStart(directory, "maptap"), firsts.sort()[0]);
    assert.equal(collectionStart({ players: [] }, "maptap"), undefined);
  });

  it("draws missing performance days as gaps, never zero", () => {
    const list = {
      game: "maptap",
      puzzles: [
        { puzzleKey: "a", puzzleDate: "2026-03-07", participants: 3, average: 800 },
        { puzzleKey: "b", puzzleDate: "2026-03-09", participants: 2, average: 0 },
        { puzzleKey: "c", participants: 2, average: 700 }, // undated: not placed on the day axis
      ],
      hardest: [],
      easiest: [],
    } as unknown as PuzzleList;
    // Across the US DST change (2026-03-08): still one point per calendar day.
    const days = performanceByDay(list, "2026-03-07", "2026-03-10");
    assert.deepEqual(days.map((d) => d.date), ["2026-03-07", "2026-03-08", "2026-03-09", "2026-03-10"]);
    assert.deepEqual(days.map((d) => d.value), [800, null, 0, null]);
    assert.deepEqual(performanceByDay(undefined, "2026-03-07", "2026-03-08").map((d) => d.value), [null, null]);
  });

  it("fit the score axis to the values shown, ending at 1,000 (D111)", () => {
    assert.deepEqual(scoreAxis([]), { domain: [0, 1000], ticks: [0, 200, 400, 600, 800, 1000] });
    assert.deepEqual(scoreAxis([null, undefined]), { domain: [0, 1000], ticks: [0, 200, 400, 600, 800, 1000] });
    assert.deepEqual(scoreAxis([676, 958.4, null]), { domain: [600, 1000], ticks: [600, 700, 800, 900, 1000] });
    assert.deepEqual(scoreAxis([520, 900]), { domain: [400, 1000], ticks: [400, 600, 800, 1000] });
    assert.deepEqual(scoreAxis([10, 990]), { domain: [0, 1000], ticks: [0, 200, 400, 600, 800, 1000] });
    assert.deepEqual(scoreAxis([1000]), { domain: [900, 1000], ticks: [900, 1000] });
    assert.deepEqual(scoreAxis([450]), { domain: [400, 1000], ticks: [400, 600, 800, 1000] });
    for (const v of [0, 1, 99, 100, 401, 777, 1000]) {
      const { domain } = scoreAxis([v]);
      assert.ok(domain[0] <= v && v <= domain[1], `${v} is inside ${domain}`);
    }
  });

  it("joins the games' daily values by date without combining them", () => {
    const span = windowEnding("2026-12-03", OVERVIEW_WINDOW_DAYS);
    const lists = {
      maptap: fixture<PuzzleList>(paths.puzzles("maptap", span)),
      tradle: fixture<PuzzleList>(paths.puzzles("tradle", span)),
    };
    const rows = combinedPerformance(lists, span.from!, span.to!);
    assert.equal(rows.length, OVERVIEW_WINDOW_DAYS);
    assert.deepEqual(Object.keys(rows[0]).sort(), ["date", "geohistory", "maptap", "tradle"]);
    assert.ok(rows.every((r) => r.geohistory === null), "a game without data is all gaps");
    const tradleDay = lists.tradle.puzzles.find((p) => p.puzzleDate)!;
    assert.equal(rows.find((r) => r.date === tradleDay.puzzleDate)!.tradle, tradleDay.adjustedAverage);
    assert.ok(rows.every((r) => r.tradle === null || (r.tradle >= 1 && r.tradle <= 7)), "Tradle stays in guesses");
  });

  it("lays out a player's GeoHistory tiers by round from the API's counts", () => {
    const rows = geoRoundTiers([
      { round: 2, symbols: [], tiers: [{ key: "great", count: 1 }, { key: "ballpark", count: 3 }, { key: "unknown", count: 0 }] },
      { round: 1, symbols: [], tiers: [{ key: "perfect", count: 2 }, { key: "off", count: 2 }, { key: "unknown", count: 0 }] },
    ]);
    assert.deepEqual(rows.map((r) => r.tier), ["perfect", "great", "ballpark", "off", "zero"], "unknown only when present");
    assert.deepEqual(rows[0].cells, [{ count: 2, total: 4, share: 50 }, { count: 0, total: 4, share: 0 }], "rounds in order");
    assert.deepEqual(rows[2].cells.map((c) => c.share), [0, 75]);
    const withUnknown = geoRoundTiers([{ round: 1, symbols: [], tiers: [{ key: "unknown", count: 1 }] }]);
    assert.equal(withUnknown.at(-1)!.tier, "unknown");
    assert.deepEqual(geoRoundTiers([{ round: 1, symbols: [], tiers: [] }])[0].cells, [{ count: 0, total: 0, share: null }]);

    // The preview's per-player response: five rounds, every round's shares total 100%.
    const b = fixture<Breakdown>(paths.rounds("geohistory", ALL_TIME, "falcon"));
    const fromFixture = geoRoundTiers(b.geohistory!.rounds);
    assert.equal(fromFixture[0].cells.length, 5);
    for (let i = 0; i < 5; i++) {
      assert.equal(fromFixture[0].cells[i].total, b.results);
      assert.ok(Math.abs(fromFixture.reduce((sum, r) => sum + (r.cells[i].share ?? 0), 0) - 100) < 1e-9);
    }
  });

  it("mixes each player's GeoHistory rounds from counts, matching the period's per-player breakdown", () => {
    const round = { round: 3, symbols: [{ key: "🟡", count: 3 }, { key: "🟣", count: 1 }],
      tiers: [{ key: "ballpark", count: 3 }, { key: "unknown", count: 1 }] };
    assert.deepEqual(geoTiersShown([round]), ["perfect", "great", "ballpark", "off", "zero", "unknown"]);
    assert.deepEqual(geoTiersShown([{ round: 1, symbols: [], tiers: [{ key: "unknown", count: 0 }] }]),
      ["perfect", "great", "ballpark", "off", "zero"]);
    const mix = geoRoundMix(round, geoTiersShown([round]));
    assert.equal(mix.total, 4);
    assert.deepEqual(mix.cells.filter((c) => c.count > 0).map((c) => [c.tier, c.share]), [["ballpark", 75], ["unknown", 25]]);
    assert.deepEqual(mix.odd, [{ key: "🟣", count: 1 }]);
    assert.deepEqual(geoRoundMix({ round: 1, symbols: [], tiers: [] }, ["great"]).cells, [{ tier: "great", count: 0, share: 0 }]);

    // Every public player's rounds over 30 days: shares total 100% and counts total their results.
    const b = fixture<Breakdown>(paths.rounds("geohistory", { from: "2026-11-04", to: "2026-12-03" }));
    const players = b.geohistory!.players;
    assert.ok(players.length > 1);
    assert.equal(players.reduce((sum, p) => sum + p.results, 0), b.results);
    for (const p of players) {
      assert.equal(p.rounds.length, 5);
      for (const r of p.rounds) {
        const m = geoRoundMix(r, geoTiersShown(p.rounds));
        assert.equal(m.total, p.results);
        assert.ok(Math.abs(m.cells.reduce((sum, c) => sum + c.share, 0) - 100) < 1e-9);
      }
    }
  });

  it("lays out Tradle guesses by player on shared keys, failures included and misses excluded", () => {
    const entry = (name: string, distribution: Array<[string, number]>, played: number) => ({
      player: { slug: name.toLowerCase(), name }, eligible: false, played, average: 0, wins: 0, competitivePlayed: 0,
      form: { results: 0 }, streak: { longest: 0 },
      attempts: { solved: 0, failed: 0, firstGuessSolves: 0, distribution: distribution.map(([key, count]) => ({ key, count })) },
    }) as unknown as LeaderboardEntry;
    // Bo once played an eight-guess puzzle; Al never did. Cy has no results.
    const mix = guessMix([
      entry("bo", [["1", 0], ["2", 1], ["3", 0], ["4", 0], ["5", 0], ["6", 0], ["7", 0], ["8", 1], ["X", 2]], 4),
      entry("Al", [["1", 1], ["2", 0], ["3", 2], ["4", 0], ["5", 0], ["6", 0], ["X", 1]], 4),
      entry("Cy", [["1", 0], ["X", 0]], 0),
    ]);
    assert.deepEqual(mix.keys, ["1", "2", "3", "4", "5", "6", "7", "8", "X"]);
    assert.deepEqual(mix.rows.map((r) => [r.player.name, r.results]), [["Al", 4], ["bo", 4]], "name order, empty rows dropped");
    assert.deepEqual(mix.rows[0].cells.filter((c) => c.count > 0).map((c) => [c.key, c.share]), [["1", 25], ["3", 50], ["X", 25]]);
    assert.equal(mix.rows[0].cells.find((c) => c.key === "8")!.count, 0, "a key beyond the player's limit is zero");
    assert.deepEqual(guessMix([]), { keys: ["X"], rows: [] });

    // The preview's 30-day leaderboard: every public player with a result (eligible or not), each
    // row totalling their results (solved + failed, below the puzzles available: missed ones are
    // left out), shares totalling 100%.
    const board = fixture<Leaderboard>(paths.leaderboard("tradle", { from: "2026-11-04", to: "2026-12-03" }, "win-rate"));
    const fromFixture = guessMix(board.players);
    assert.equal(fromFixture.rows.length, board.players.length);
    assert.ok(board.players.some((p) => !p.eligible), "includes players not yet eligible");
    assert.equal(fromFixture.keys.at(-1), "X");
    for (const row of fromFixture.rows) {
      const p = board.players.find((e) => e.player.slug === row.player.slug)!;
      assert.equal(row.results, p.played);
      assert.equal(row.results, p.attempts!.solved + p.attempts!.failed);
      assert.equal(row.cells.find((c) => c.key === "X")!.count, p.attempts!.failed);
      assert.ok(row.results <= board.available);
      assert.ok(Math.abs(row.cells.reduce((sum, c) => sum + c.share, 0) - 100) < 1e-9);
    }
    assert.ok(fromFixture.rows.some((r) => r.results < board.available), "someone missed a puzzle");
  });

  it("keeps unrecognised GeoHistory symbols apart from the tier symbols", () => {
    const symbols = [{ key: "🟡", count: 9 }, { key: "📜", count: 2 }, { key: "⚫️", count: 1 }, { key: "🟣", count: 3 }, { key: "❓", count: 0 }];
    assert.deepEqual(unrecognisedGeoSymbols(symbols), [{ key: "🟣", count: 3 }]);
    assert.deepEqual(unrecognisedGeoSymbols([]), []);
  });

  it("computes shares for drawing only", () => {
    assert.deepEqual(shares([{ key: "a", count: 1 }, { key: "b", count: 3 }]).map((s) => s.share), [25, 75]);
    assert.deepEqual(shares([{ key: "a", count: 0 }]).map((s) => s.share), [0]);
  });
});

describe("Memorycard Medal Chest", () => {
  const table = fixture<MedalTable>(paths.medals());
  const chest = (slug: string) => playerChest(table, slug);
  const counts = (slug: string) => [...chest(slug).streaks, ...chest(slug).multikills].map((m) => m.count);

  it("shows the eight achievable medals in their fixed order, without Overkill", () => {
    const falcon = chest("falcon");
    assert.deepEqual(falcon.streaks.map((m) => m.name),
      ["Killing Spree", "Killing Frenzy", "Running Riot", "Rampage", "Untouchable", "Invincible"]);
    assert.deepEqual(falcon.multikills.map((m) => m.name), ["Double Kill", "Triple Kill"]);
    assert.equal(falcon.total, 8);
    assert.equal(table.medals.find((m) => m.key === "overkill")?.achievable, false);
  });

  it("counts distinct medals earned, not the sum of the counts", () => {
    // The synthetic league (streaks at 3, 5, 7, 10, 15 and 20 days, D123): Falcon and Comet have
    // partial collections, Pixel none; ?preview=medals-full shows a full one.
    assert.deepEqual(counts("falcon"), [11, 4, 0, 0, 0, 0, 26, 3]);
    assert.equal(chest("falcon").earned, 4);
    assert.deepEqual(counts("comet"), [5, 0, 0, 0, 0, 0, 3, 0]);
    assert.equal(chest("comet").earned, 2);
    assert.deepEqual(counts("pixel"), [0, 0, 0, 0, 0, 0, 0, 0]);
    assert.deepEqual([chest("pixel").earned, chest("pixel").total], [0, 8]);
    assert.ok(chest("falcon").streaks[2].earned === false && chest("falcon").streaks[1].earned);
  });

  it("gives a player missing from a successful answer genuine zeros", () => {
    const nobody = chest("not-a-player");
    assert.equal(nobody.earned, 0);
    assert.equal(nobody.total, 8);
  });

  it("follows the API's achievability, so a fourth game shows Overkill", () => {
    const four = { ...table, medals: table.medals.map((m) => ({ ...m, achievable: true })) };
    assert.deepEqual(playerChest(four, "falcon").multikills.map((m) => m.name), ["Double Kill", "Triple Kill", "Overkill"]);
    assert.equal(playerChest(four, "falcon").total, 9);
  });

  it("words each requirement and accessible name", () => {
    const medal = (key: string) => table.medals.find((m) => m.key === key)!;
    assert.equal(medalRequirement(medal("killing_spree"), table.medals),
      "Earn at least one competitive win on 3 consecutive days.");
    assert.equal(medalRequirement(medal("running_riot"), table.medals),
      "Earn at least one competitive win on 7 consecutive days.");
    assert.equal(medalRequirement(medal("invincible"), table.medals),
      "Earn at least one competitive win on 20 consecutive days.");
    assert.equal(medalRequirement(medal("triple_kill"), table.medals), "Win three different games on the same day.");
    assert.equal(medalRequirement(medal("double_kill"), table.medals), "Win two different games on the same day.");
    assert.equal(medalRequirement(medal("overkill"), table.medals), "Win four or more different games on the same day.");
    const falcon = chest("falcon");
    assert.equal(medalLabel(falcon.multikills[0]), "Double Kill, earned 26 times");
    assert.equal(medalLabel(falcon.streaks[2]), "Running Riot, not earned yet");
    assert.equal(medalLabel({ ...falcon.streaks[0], count: 1 }), "Killing Spree, earned once");
  });
});

describe("Memorycard featured achievements", () => {
  const day = (date: string) => boardsByGame(fixture<Daily>(paths.daily(date)));
  const context = (board: Board | undefined) => winnerContext(board, winnerSummary(board)).map((p) => p.text).join(" · ");

  it("give each daily winner's margin, tie or solo play with the player count", () => {
    assert.equal(context(day("2026-12-03").maptap), "Won by 74 points · 3 players");
    // Tradle's margin is in guesses, as the API gives it.
    assert.equal(context(day("2026-11-20").tradle), "Won by 1 guess · 4 players");
    assert.equal(context(day("2026-11-20").maptap), "Tied · 4 players");
    assert.equal(context(day("2026-10-26").tradle), "Tied · 4 players");
    assert.equal(context(day("2026-10-22").tradle), "Only player");
    // Nobody won: the reason is the headline, so the context is only the count.
    assert.equal(context(day("2026-11-14").tradle), "3 players");
    assert.equal(context(day("2026-11-28").tradle), "");
    assert.deepEqual(winnerContext(undefined, { kind: "no-results" }), []);
    // The outcome is emphasised; the count is not.
    assert.deepEqual(winnerContext(day("2026-12-03").maptap, winnerSummary(day("2026-12-03").maptap)).map((p) => Boolean(p.strong)), [true, false]);
  });

  it("step headlines down for long names and joint winners", () => {
    assert.equal(headlineSize("Falcon"), "l");
    assert.equal(headlineSize("Falcon & Otter"), "l");
    assert.equal(headlineSize("Juniper Wolfeschlegelstein"), "s");
    assert.equal(headlineSize("Comet & Falcon & Juniper"), "m");
    assert.equal(headlineSize("x".repeat(43)), "xs");
    // Counted in characters, not UTF-16 units.
    assert.equal(headlineSize("🦊".repeat(14)), "l");
  });

  it("measure the longest word, so names wrap between words (D109)", () => {
    assert.equal(longestWord("Falcon"), 6);
    assert.equal(longestWord("Falcon & Otter"), 6);
    assert.equal(longestWord("Comet & Maximilian Featherstonehaugh"), 17);
    assert.equal(longestWord("🦊🦊🦊 & Al"), 3);
    assert.equal(longestWord(""), 1);
  });

  it("take each personal best from the records, with the leaderboard's count when they agree", () => {
    const directory = fixture<PlayerDirectory>(paths.players());
    for (const game of GAME_SLUGS) {
      const board = fixture<Leaderboard>(paths.leaderboard(game, ALL_TIME, "win-rate"));
      for (const { player } of directory.players) {
        const records = fixture<Records>(paths.records(game, ALL_TIME, player.slug));
        const entry = board.players.find((p) => p.player.slug === player.slug);
        const best = personalBest(records, entry);
        if (!best) {
          assert.equal(records.topResults.length, 0);
          continue;
        }
        assert.equal(best.result, records.topResults[0]);
        const value = best.result.score ?? best.result.attempts;
        assert.equal(entry?.best?.value, value, `${game} ${player.slug}: records and leaderboard agree`);
        assert.equal(best.times, entry?.best?.count);
        // Ties for the best are dated by the latest of them.
        const equal = records.topResults.filter((r) => (r.score ?? r.attempts) === value);
        assert.ok(equal.every((r) => (r.puzzleDate ?? "") <= (best.result.puzzleDate ?? "")));
      }
    }
    const falcon = personalBest(fixture<Records>(paths.records("tradle", ALL_TIME, "falcon")),
      fixture<Leaderboard>(paths.leaderboard("tradle", ALL_TIME, "win-rate")).players.find((p) => p.player.slug === "falcon"));
    assert.equal(falcon?.result.attempts, 1);
    assert.equal(falcon?.times, 7);
    // Without the leaderboard (or when it disagrees), no count is claimed.
    const records = fixture<Records>(paths.records("maptap", ALL_TIME, "falcon"));
    assert.equal(personalBest(records, undefined)?.times, undefined);
    const other = { ...fixture<Leaderboard>(paths.leaderboard("maptap", ALL_TIME, "win-rate")).players[0], best: { value: 1, count: 9 } };
    assert.equal(personalBest(records, other)?.times, undefined);
    assert.equal(personalBest({ ...records, topResults: [] }, undefined), undefined);
  });

  it("place a best result on its day", () => {
    const records = fixture<Records>(paths.records("maptap", ALL_TIME, "pixel"));
    const won = records.topResults.find((r) => r.winner);
    const lost = records.topResults.find((r) => !r.winner)!;
    if (won) assert.equal(bestPlacing(won), "Won");
    assert.equal(bestPlacing(lost), `${formatOrdinal(lost.rank)} of ${lost.participants}`);
    assert.equal(bestPlacing({ ...lost, winner: false, rank: 2, participants: 4 }), "2nd of 4");
  });
});

describe("Memorycard preview fixtures", () => {
  it("cover every request of normal navigation", () => {
    // Mirrors what the views request: keep in step with MemorycardPreviewFixturesTest.requests().
    const expected = new Set<string>([paths.catalog(), paths.players(), paths.medals()]);
    const catalog = fixture<Catalog>(paths.catalog());
    const first = "2026-09-13";
    for (let day = first; day <= TODAY; day = addDays(day, 1)) {
      expected.add(paths.daily(day));
      for (const days of PERFORMANCE_WINDOWS) {
        const window = windowEnding(day, days);
        for (const game of GAME_SLUGS) expected.add(paths.puzzles(game, window));
      }
      expected.add(paths.rounds("tradle", { from: day, to: day }));
    }
    for (const game of GAME_SLUGS) {
      for (const kind of ["7d", "30d", "all"] as const) {
        const range = presetRange(kind, TODAY)!;
        for (const ranking of RANKING_METHODS) expected.add(paths.leaderboard(game, range, ranking));
        expected.add(paths.rounds(game, range));
        expected.add(paths.puzzles(game, range));
        expected.add(paths.records(game, range));
      }
    }
    const directory = fixture<PlayerDirectory>(paths.players());
    for (const { player } of directory.players) {
      for (const game of GAME_SLUGS) {
        expected.add(paths.history(game, player.slug, windowEnding(TODAY, PLAYER_WINDOW_DAYS)));
        expected.add(paths.records(game, ALL_TIME, player.slug));
      }
      expected.add(paths.rounds("maptap", ALL_TIME, player.slug));
      expected.add(paths.rounds("geohistory", ALL_TIME, player.slug));
    }
    const missing = [...expected].filter((p) => !(p in FIXTURES));
    assert.deepEqual(missing, []);
    // The preview opens on its fixed day, which has results (deterministic, whatever the real date).
    assert.deepEqual(overviewDate(undefined, TODAY, maxSelectableDate(catalog, TODAY)), { date: TODAY, following: true });
  });

  it("are synthetic and public only", () => {
    const directory = fixture<PlayerDirectory>(paths.players());
    assert.deepEqual(directory.players.map((p) => p.player.name), ["Comet", "Falcon", "Juniper", "Maple", "Otter", "Pixel"]);
    assert.doesNotMatch(JSON.stringify(FIXTURES), /\d{17,}/);
  });
});

describe("Memorycard ranking methods (D125)", () => {
  /** A localStorage stand-in. */
  function memoryStorage(initial: Record<string, string> = {}) {
    const values = new Map(Object.entries(initial));
    return {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => void values.set(key, value),
      values,
    };
  }
  const broken = {
    getItem: () => {
      throw new Error("SecurityError");
    },
    setItem: () => {
      throw new Error("QuotaExceededError");
    },
  };

  it("default to Win Rate and remember the visitor's choice", () => {
    assert.equal(DEFAULT_RANKING, "win-rate");
    assert.deepEqual(RANKING_METHODS, ["win-rate", "average"]);
    const storage = memoryStorage();
    assert.equal(readRanking(storage), "win-rate"); // no saved choice
    writeRanking(storage, "average");
    assert.equal(storage.values.get(RANKING_STORAGE_KEY), "average");
    assert.equal(readRanking(storage), "average"); // a later visit
    writeRanking(storage, "win-rate");
    assert.equal(readRanking(storage), "win-rate");
    // A value from elsewhere, no storage, or storage that throws: the default, and nothing breaks.
    assert.equal(readRanking(memoryStorage({ [RANKING_STORAGE_KEY]: "best" })), "win-rate");
    assert.equal(readRanking(undefined), "win-rate");
    assert.equal(readRanking(broken), "win-rate");
    assert.doesNotThrow(() => writeRanking(broken, "average"));
    assert.equal(parseRanking("average"), "average");
    assert.equal(parseRanking("Average"), null);
    assert.equal(parseRanking(null), null);
  });

  it("are always named in leaderboard requests, after the range", () => {
    assert.equal(paths.leaderboard("maptap", ALL_TIME, "win-rate"), "/games/maptap/leaderboard?ranking=win-rate");
    assert.equal(paths.leaderboard("tradle", { from: "2026-11-04", to: "2026-12-03" }, "average"),
      "/games/tradle/leaderboard?from=2026-11-04&to=2026-12-03&ranking=average");
  });

  it("follow what the API applied, and an API before D125 ranked by average", () => {
    const board = fixture<Leaderboard>(paths.leaderboard("maptap", ALL_TIME, "win-rate"));
    assert.equal(appliedRanking(board), "win-rate");
    assert.equal(appliedRanking(fixture<Leaderboard>(paths.leaderboard("maptap", ALL_TIME, "average"))), "average");
    const older: Leaderboard = { ...board };
    delete older.ranking;
    assert.equal(appliedRanking(older), "average");
    assert.equal(rankingColumn("win-rate"), "winPercent");
    assert.equal(rankingColumn("average"), "average");
  });

  it("are described in each game's direction", () => {
    assert.equal(describeRanking("win-rate", "maptap"), "Ranked by win rate, then average score.");
    assert.equal(describeRanking("average", "geohistory"), "Ranked by average score, then win rate.");
    assert.equal(describeRanking("win-rate", "tradle"), "Ranked by win rate, then fewest average guesses.");
    assert.equal(describeRanking("average", "tradle"), "Ranked by fewest average guesses, then win rate.");
    // The column guide's rank entry (D126): the method, its tiebreaker and the other method.
    assert.equal(explainRanking("win-rate", "maptap"), "Ranked by win rate, then average score. The second figure breaks ties, compared unrounded; players level on both share a rank. Rank by Average ranks by average score, then win rate instead.");
    assert.match(explainRanking("average", "tradle"), /^Ranked by fewest average guesses, then win rate\. .* Rank by Win Rate ranks by win rate, then fewest average guesses instead\.$/);
  });

  it("rank the same players with the same figures, in a different order where the metrics disagree", () => {
    for (const game of GAME_SLUGS) {
      for (const kind of ["7d", "30d", "all"] as const) {
        const range = presetRange(kind, TODAY)!;
        const winRate = fixture<Leaderboard>(paths.leaderboard(game, range, "win-rate"));
        const average = fixture<Leaderboard>(paths.leaderboard(game, range, "average"));
        // Qualification and every figure are the same; only ranks and order may differ.
        const figures = (b: Leaderboard) =>
          b.players.map((e) => ({ ...e, rank: undefined })).sort((x, y) => x.player.slug.localeCompare(y.player.slug));
        assert.deepEqual(figures(winRate), figures(average), `${game} ${kind}`);
        assert.equal(winRate.minPlayed, average.minPlayed);
        // Official order: the ranks never decrease down the ranked list.
        for (const b of [winRate, average]) {
          const ranks = splitLeaderboard(b).ranked.map((e) => e.rank!);
          assert.deepEqual(ranks, [...ranks].sort((x, y) => x - y), `${game} ${kind} ${b.ranking}`);
        }
      }
    }
    // The synthetic league's GeoHistory: Comet has the second-best win rate but the lowest average.
    const order = (ranking: "win-rate" | "average") =>
      splitLeaderboard(fixture<Leaderboard>(paths.leaderboard("geohistory", ALL_TIME, ranking))).ranked
        .map((e) => `${e.rank} ${e.player.slug}`);
    assert.deepEqual(order("win-rate"), ["1 juniper", "2 comet", "3 otter", "4 falcon"]);
    assert.deepEqual(order("average"), ["1 juniper", "2 otter", "3 falcon", "4 comet"]);
    // Tradle's last 7 days: Falcon and Otter both won half; Falcon's 3.25 guesses beat Otter's
    // 3.33 although both read 3.3 (exact values, D125).
    const tradle = splitLeaderboard(fixture<Leaderboard>(paths.leaderboard("tradle", presetRange("7d", TODAY)!, "win-rate")));
    assert.deepEqual(tradle.ranked.slice(0, 2).map((e) => [e.player.slug, e.rank, e.winPercent, e.average]),
      [["falcon", 1, 50, 3.3], ["otter", 2, 50, 3.3]]);
  });

  it("keep official ranks when a column is sorted, and the rank column restores the official order", () => {
    const board = fixture<Leaderboard>(paths.leaderboard("geohistory", ALL_TIME, "win-rate"));
    const { ranked } = splitLeaderboard(board);
    const byAverage = sortEntries(ranked, "average", "desc");
    assert.deepEqual(byAverage.map((e) => e.player.slug), ["juniper", "otter", "falcon", "comet"]);
    assert.deepEqual(byAverage.map((e) => e.rank), [1, 3, 4, 2]); // the win-rate ranks stay
    assert.deepEqual(sortEntries(byAverage, "rank", "asc"), ranked);
    assert.equal(defaultDirection("rank", false), "asc");
  });
});

describe("Memorycard boot splash", () => {
  it("plays only in a tab that hasn't seen it, without reduced motion or disabled storage", () => {
    assert.equal(shouldPlaySplash(null, false), true);
    assert.equal(shouldPlaySplash("1", false), false);
    assert.equal(shouldPlaySplash(null, true), false);
    assert.equal(shouldPlaySplash(undefined, false), false);
  });

  it("is bounded: the cap allows a late intro to finish, and a normal run lasts about three and a half seconds", () => {
    const { animationMs, holdMs, fadeMs, loadTimeoutMs, maxMs } = SPLASH_TIMING;
    assert.ok(maxMs >= loadTimeoutMs + animationMs + holdMs, "the cap would cut off an intro that arrives just in time");
    assert.ok(maxMs <= 6000);
    assert.equal(animationMs, 2950, "the intro's own length (its frames' durations)");
    const total = animationMs + holdMs + fadeMs;
    assert.ok(total >= 3000 && total <= 4500, `visible for ${total} ms`);
  });

  it("uses the same session key as index.html's boot script", () => {
    const html = readFileSync(new URL("../index.html", import.meta.url), "utf8");
    assert.ok(html.includes(`sessionStorage.getItem("${SPLASH_SESSION_KEY}")`));
  });
});

describe("Memorycard arcade cabinets", () => {
  const percent = (value: string) => Number(value.replace("%", ""));
  const size = (file: string) => {
    const png = readFileSync(new URL(`../src/assets/memorycard/arcade/${file}`, import.meta.url));
    assert.equal(png.toString("ascii", 12, 16), "IHDR");
    return [png.readUInt32BE(16), png.readUInt32BE(20)];
  };

  it("match the supplied artwork's size", () => {
    for (const game of GAME_SLUGS) {
      assert.deepEqual(size(`cabinet-${game}.png`), [ARCADE_ART.cabinet.width, ARCADE_ART.cabinet.height], game);
      assert.deepEqual(size(`cabinet-${game}-tall.png`), [ARCADE_ART.cabinetTall.width, ARCADE_ART.cabinetTall.height], game);
    }
    assert.deepEqual(size("screen.png"), [ARCADE_ART.screen.width, ARCADE_ART.screen.height]);
    assert.deepEqual(size("screen-only-wide.png"), [WIDE_SCREEN.width, WIDE_SCREEN.height]);
    // The Daily winners' trophy (D106): ui/PixelTrophy.tsx gives it these dimensions.
    assert.deepEqual(size("../trophy.png"), [52, 55]);
  });

  it("crop within their artwork and keep the whole screen in view", () => {
    for (const [variant, { art: kind, crop }] of Object.entries(ARCADE_VARIANTS)) {
      const art = ARCADE_ART[kind];
      assert.ok(crop.x >= 0 && crop.y >= 0, variant);
      assert.ok(crop.x + crop.width <= art.width && crop.y + crop.height <= art.height, variant);
      const s = art.screen;
      assert.ok(s.x >= crop.x && s.y >= crop.y && s.x + s.width <= crop.x + crop.width && s.y + s.height <= crop.y + crop.height, variant);
    }
    // The desktop Daily winners use the neutral screen; the rest are the game-coloured cabinet,
    // the full one being the tall artwork shown whole, base included.
    assert.equal(ARCADE_VARIANTS.screen.art, "screen");
    assert.equal(ARCADE_VARIANTS.full.art, "cabinetTall");
    assert.deepEqual(ARCADE_VARIANTS.full.crop, { x: 0, y: 0, width: 1082, height: 1054 });
    assert.equal(ARCADE_VARIANTS.compact.art, "cabinet");
  });

  it("place the art and the screen as percentages of the crop", () => {
    const full = arcadeLayout("full");
    assert.equal(full["--mc-arcade-ratio"], "1082 / 1054");
    assert.equal(full["--mc-arcade-art-w"], "100%");
    assert.equal(full["--mc-arcade-art-x"], "0%");
    assert.equal(full["--mc-arcade-screen-x"], "14.7874%"); // 160 / 1082
    assert.equal(full["--mc-arcade-screen-h"], "48.1973%"); // 508 / 1054

    // The compact cabinet keeps the whole width and drops the base: the screen sits lower in
    // proportion, at the same artwork pixels.
    const compact = arcadeLayout("compact");
    const crop = ARCADE_VARIANTS.compact.crop;
    assert.equal(compact["--mc-arcade-ratio"], `${crop.width} / ${crop.height}`);
    const y = crop.y + (percent(compact["--mc-arcade-screen-y"]) * crop.height) / 100;
    assert.ok(Math.abs(y - ARCADE_ART.cabinet.screen.y) < 0.01);

    const screen = arcadeLayout("screen");
    assert.equal(screen["--mc-arcade-ratio"], "811 / 559");
    assert.equal(screen["--mc-arcade-screen-x"], "3.0826%"); // 25 / 811
  });

  it("put short names on the screen and longer ones beside it", () => {
    assert.equal(screenNames("Falcon", "full"), "l");
    assert.equal(screenNames("Falcon", "compact"), undefined); // never on the compact cabinet (D108)
    assert.equal(screenNames("Al", "compact"), undefined);
    assert.equal(screenNames("Comet & Juniper", "full"), "m");
    assert.equal(screenNames("Comet & Juniper", "screen"), "m");
    assert.equal(screenNames("Comet & Juniper", "compact"), undefined);
    assert.equal(screenNames("Juniper & Falcon & Otter", "full"), "m"); // 24 characters
    assert.equal(screenNames("Juniper & Falcon & Otter", "screen"), "m"); // always on the neutral screen (D108)
    assert.equal(screenNames("Comet & Maximilian Featherstonehaugh & Juniper Wolfeschlegelstein", "screen"), "xs");
    assert.equal(screenNames("Maximilian Featherstonehaugh", "full"), undefined);
  });

  it("slice the wide screen around its corners with one scanline period between", () => {
    const { slice, period, width, height } = WIDE_SCREEN;
    // The corners hold the reflections (to y 154, from y 410) and the bottom curve (to x 490).
    assert.ok(slice.top > 154 && height - slice.bottom <= 410);
    assert.ok(slice.left > 490 && width - slice.right <= width - 491);
    assert.equal(height - slice.top - slice.bottom, period); // the repeated band
    assert.ok(slice.left + slice.right < width);
    const layout = wideScreenLayout(0.1);
    assert.equal(layout["--mc-crt-slice"], "270 500 269 500");
    assert.equal(layout["--mc-crt-border"], "27px 50px 26.9px 50px");
    assert.equal(layout["--mc-crt-period"], "2px");
    assert.equal(layout["--mc-crt-min"], "53.9px");
  });

  it("grow the wide screen by whole scanline periods only", () => {
    const min = wideScreenMinHeight(0.1); // 53.9
    const p = WIDE_SCREEN.period * 0.1; // 2
    assert.equal(wideScreenRows(40, 0.1), 0);
    assert.equal(wideScreenRows(min, 0.1), 0);
    assert.equal(wideScreenRows(min + 0.01, 0.1), 1);
    assert.equal(wideScreenRows(min + p, 0.1), 1);
    assert.equal(wideScreenRows(min + p + 0.5, 0.1), 2);
    assert.equal(wideScreenRows(min + 10 * p, 0.1), 10);
    assert.ok(wideScreenMinHeight() > 55 && wideScreenMinHeight() < 65, `${WIDE_SCREEN_SCALE}`);
  });

  it("give each result its unit, and say when a Tradle wasn't solved", () => {
    assert.equal(resultUnit({ score: 854 }), "points");
    assert.equal(resultUnit({ score: 854 }, true), "pts");
    assert.equal(resultUnit({ solved: true, attempts: 3 }), "guesses");
    assert.equal(resultUnit({ solved: false }), "not solved");
  });
});
