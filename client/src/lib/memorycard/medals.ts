// The Medal Chest on player profiles (D121). The API computes every count (`GET /games/medals`,
// the same rules and code as the Discord recap's medals, D120); this only picks one player's
// row, keeps the achievable medals in the API's order and words each requirement.
//
// Erasable TypeScript only (Node runs the tests directly).

import type { MedalInfo, MedalTable } from "./types.ts";

export interface ChestMedal {
  key: string;
  name: string;
  kind: MedalInfo["kind"];
  /** The earning rule, shown in the medal's tooltip. */
  requirement: string;
  /** Lifetime count: how many times the player earned it. */
  count: number;
  earned: boolean;
}

export interface Chest {
  streaks: ChestMedal[];
  multikills: ChestMedal[];
  /** Distinct medals earned (not the sum of the counts). */
  earned: number;
  /** Medals shown: the achievable ones (Overkill waits for a fourth game). */
  total: number;
}

const NUMBER_WORDS = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"];

/** The medal's earning rule in a sentence (D120). The largest multikill means "or more". */
export function medalRequirement(medal: MedalInfo, medals: MedalInfo[] = [medal]): string {
  if (medal.kind === "streak") {
    return `Earn at least one competitive win on ${medal.threshold} consecutive days.`;
  }
  const top = Math.max(...medals.filter((m) => m.kind === "multikill").map((m) => m.threshold));
  const games = NUMBER_WORDS[medal.threshold] ?? String(medal.threshold);
  return `Win ${games}${medal.threshold === top ? " or more" : ""} different games on the same day.`;
}

/**
 * One player's chest from the table. A public player missing from a successful answer has no
 * counted result yet, so every count is a genuine zero (a failed request never reaches here).
 */
export function playerChest(table: MedalTable, slug: string): Chest {
  const counts = table.players.find((p) => p.player.slug === slug)?.counts ?? {};
  const shown = table.medals.filter((m) => m.achievable).map((medal): ChestMedal => {
    const count = counts[medal.key] ?? 0;
    return {
      key: medal.key,
      name: medal.name,
      kind: medal.kind,
      requirement: medalRequirement(medal, table.medals),
      count,
      earned: count > 0,
    };
  });
  return {
    streaks: shown.filter((m) => m.kind === "streak"),
    multikills: shown.filter((m) => m.kind === "multikill"),
    earned: shown.filter((m) => m.earned).length,
    total: shown.length,
  };
}

/** "Killing Spree, earned 14 times" / "Untouchable, not earned yet": a medal's accessible name. */
export function medalLabel(medal: ChestMedal): string {
  if (!medal.earned) return `${medal.name}, not earned yet`;
  return `${medal.name}, earned ${medal.count === 1 ? "once" : `${medal.count.toLocaleString("en-US")} times`}`;
}
