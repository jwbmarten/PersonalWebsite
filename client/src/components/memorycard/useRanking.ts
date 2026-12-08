import { useCallback, useSyncExternalStore } from "react";
import { readRanking, RANKING_STORAGE_KEY, writeRanking, type RankingMethod } from "../../lib/memorycard/ranking";

// The visitor's leaderboard ranking method (D125), shared by every view: the Leaderboards page
// chooses it, and the Overview's Leaderboard and the profiles' all-time ranks follow. It is kept
// in localStorage, so it survives navigation and later visits, and other tabs follow a change.

const listeners = new Set<() => void>();
let current: RankingMethod | null = null;

function storage(): Storage | undefined {
  try {
    return window.localStorage;
  } catch {
    return undefined;
  }
}

function snapshot(): RankingMethod {
  current ??= readRanking(storage());
  return current;
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  const onStorage = (event: StorageEvent) => {
    if (event.key !== RANKING_STORAGE_KEY && event.key !== null) return;
    current = readRanking(storage());
    listener();
  };
  window.addEventListener("storage", onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

/** The chosen ranking method and a setter that saves it. */
export function useRanking(): [RankingMethod, (method: RankingMethod) => void] {
  const method = useSyncExternalStore(subscribe, snapshot, snapshot);
  const setMethod = useCallback((next: RankingMethod) => {
    current = next;
    writeRanking(storage(), next);
    listeners.forEach((listener) => listener());
  }, []);
  return [method, setMethod];
}
