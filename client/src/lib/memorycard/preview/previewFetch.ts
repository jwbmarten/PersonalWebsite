// DEVELOPMENT ONLY. Answers dashboard requests from synthetic fixtures recorded from the real
// API by MemorycardPreviewFixturesTest (services/api). It is loaded only through a dynamic import
// inside an `import.meta.env.DEV` branch of client.ts, so production builds never include it or
// the fixtures; scripts/check-memorycard-build.mjs verifies that.

import fixturesUrl from "./fixtures.json?url";
import { ApiError } from "../errors.ts";
import type { MedalTable } from "../types.ts";
import type { PreviewMode } from "./mode.ts";

type Fixtures = Record<string, unknown> & { _meta: { today: string; marker: string } };

let loaded: Promise<Fixtures> | null = null;

function fixtures(): Promise<Fixtures> {
  loaded ??= fetch(fixturesUrl).then((res) => {
    if (!res.ok) throw new ApiError(res.status, "not_recorded_in_preview");
    return res.json() as Promise<Fixtures>;
  });
  return loaded;
}

/** The fixtures' fixed "today" in the reporting zone. */
export async function previewToday(): Promise<string> {
  return (await fixtures())._meta.today;
}

function wait(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(resolve, ms);
    signal?.addEventListener("abort", () => {
      clearTimeout(timer);
      reject(new DOMException("Aborted", "AbortError"));
    });
  });
}

export async function previewFetch(path: string, mode: PreviewMode, signal?: AbortSignal): Promise<unknown> {
  const data = await fixtures();
  await wait(mode === "slow" ? 2500 : 120, signal);
  if (mode === "error") throw new ApiError(503, "database_unavailable");
  if (mode === "empty") return emptyResponse(path, data);
  if (path === "/games/medals" && mode.startsWith("medals-")) {
    if (mode === "medals-error") throw new ApiError(503, "database_unavailable");
    if (mode === "medals-loading") await wait(10 * 60_000, signal); // until the page is left
    return fullCollection(recorded(path, data) as MedalTable);
  }
  if (mode === "partial") {
    if (path.startsWith("/games/tradle/")) throw new ApiError(503, "database_unavailable");
    if (path.startsWith("/games/daily")) {
      const daily = recorded(path, data) as { date: string; boards: Array<{ game: string }> };
      return { ...daily, boards: daily.boards.filter((b) => b.game !== "tradle") };
    }
  }
  if (mode === "no-results-today") return beforeToday(path, data);
  return recorded(path, data);
}

/** The league before anyone has played today (D143): the catalog's latest results are
 *  yesterday's and today's day is empty; everything else as recorded. */
function beforeToday(path: string, data: Fixtures): unknown {
  const today = data._meta.today;
  const yesterday = previousDay(today);
  if (path === "/games") {
    const catalog = recorded(path, data) as { games: Array<{ slug: string; latestPuzzle?: unknown }> };
    const boards = (recorded(`/games/daily?date=${yesterday}`, data) as { boards: Array<{ game: string; puzzleKey: string }> }).boards;
    for (const game of catalog.games) {
      const board = boards.find((b) => b.game === game.slug);
      game.latestPuzzle = board ? { puzzleKey: board.puzzleKey, puzzleDate: yesterday } : undefined;
    }
    return catalog;
  }
  if (path === `/games/daily?date=${today}`) return { date: today, boards: [] };
  return recorded(path, data);
}

function previousDay(date: string): string {
  const d = new Date(`${date}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() - 1);
  return d.toISOString().slice(0, 10);
}

function recorded(path: string, data: Fixtures): unknown {
  if (!(path in data) || path === "_meta") throw new ApiError(404, "not_recorded_in_preview");
  return structuredClone(data[path]);
}

function recordedRule(data: Fixtures): unknown {
  return (data["/games/maptap/leaderboard?ranking=win-rate"] as { rule: unknown }).rule;
}

/** Synthetic lifetime counts with every achievable medal earned, rarer the longer the streak. */
const FULL_COUNTS: Record<string, number> = {
  killing_spree: 14,
  killing_frenzy: 7,
  running_riot: 4,
  rampage: 2,
  untouchable: 1,
  invincible: 1,
  double_kill: 27,
  triple_kill: 18,
};

function fullCollection(table: MedalTable): MedalTable {
  return {
    ...table,
    players: table.players.map((p) => ({
      ...p,
      counts: Object.fromEntries(Object.entries(p.counts).map(([key, n]) => [key, Math.max(n, FULL_COUNTS[key] ?? 0)])),
    })),
  };
}

/** What the API answers with no public results at all. */
function emptyResponse(path: string, data: Fixtures): unknown {
  const [route, query = ""] = path.split("?");
  const params = new URLSearchParams(query);
  const range = params.has("from") ? { from: params.get("from"), to: params.get("to") } : {};
  const segments = route.split("/").filter(Boolean); // ["games", game, kind, ...]
  const game = segments[1];
  if (route === "/games") {
    const catalog = structuredClone(data["/games"]) as { games: Array<Record<string, unknown>> };
    catalog.games.forEach((g) => delete g.latestPuzzle);
    return catalog;
  }
  if (route === "/games/players") return { players: [] };
  if (route === "/games/medals") return { ...(data[route] as MedalTable), players: [] };
  if (route === "/games/daily") return { date: params.get("date"), boards: [] };
  switch (segments[2]) {
    case "puzzles":
      if (segments.length > 3) throw new ApiError(404, "puzzle_not_found");
      return { game, ...range, puzzles: [], hardest: [], easiest: [] };
    case "leaderboard":
      // The rule as the recorded API applied it, so nothing here restates the configuration.
      return { game, ...range, available: 0, minPlayed: 0, rule: recordedRule(data),
        ranking: params.get("ranking") ?? "average", players: [] };
    case "rounds":
      return { game, ...range, results: 0 };
    case "records":
      return { game, ...range, topResults: [], biggestMargins: [] };
    case "players":
      throw new ApiError(404, "player_not_found");
    default:
      throw new ApiError(404, "not_recorded_in_preview");
  }
}
