import { useCallback, useEffect, useRef, useState } from "react";
import { fetchGames } from "../../lib/memorycard/client";
import { useDashboard } from "./context";

export type QueryState<T> =
  | { status: "loading"; data?: undefined; error?: undefined; retry: () => void }
  | { status: "success"; data: T; error?: undefined; retry: () => void }
  | { status: "error"; data?: undefined; error: unknown; retry: () => void }
  | { status: "idle"; data?: undefined; error?: undefined; retry: () => void };

// Identical requests from several panels share one fetch, and a result is reused for a minute
// while navigating. Memory only, per tab: the API itself is no-store (withdrawn consent must not
// linger in caches), and this never outlives the page.
const TTL_MS = 60_000;
const cache = new Map<string, { at: number; pending: boolean; promise: Promise<unknown> }>();

/** `fresh`: skip a settled cached answer (a background refresh). A request still in flight is
 * always shared, so refreshes never overlap. */
function load<T>(key: string, run: () => Promise<T>, fresh = false): Promise<T> {
  const hit = cache.get(key);
  if (hit && (hit.pending || (!fresh && Date.now() - hit.at < TTL_MS))) return hit.promise as Promise<T>;
  const promise = run();
  const entry = { at: Date.now(), pending: true, promise };
  cache.set(key, entry);
  promise.then(
    () => {
      entry.pending = false;
    },
    () => {
      entry.pending = false;
      if (cache.get(key) === entry) cache.delete(key);
    },
  );
  return promise;
}

interface Options {
  /** Change this (e.g. a polling tick) to refetch in the background: the current data stays on
   * screen, so nothing flashes; it is replaced only if the answer differs, and a failed refresh
   * keeps it. */
  refresh?: number;
}

/** Fetches a public games API path (null: nothing to fetch yet). */
export function useGamesQuery<T>(path: string | null, options: Options = {}): QueryState<T> {
  const { mode } = useDashboard();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{ key: string | null; data?: T; error?: unknown; done: boolean }>({
    key: null,
    done: false,
  });
  const key = path === null ? null : `${mode} ${path}`;
  const refresh = options.refresh ?? 0;
  const lastRefresh = useRef(refresh);

  useEffect(() => {
    if (path === null || key === null) return;
    let alive = true;
    load<T>(key, () => fetchGames<T>(path, mode)).then(
      (data) => alive && setState({ key, data, done: true }),
      (error: unknown) => alive && setState({ key, error, done: true }),
    );
    return () => {
      alive = false;
    };
  }, [key, path, mode, attempt]);

  // Background refresh: only when `refresh` changes, never on the first render or a new path.
  useEffect(() => {
    if (refresh === lastRefresh.current) return;
    lastRefresh.current = refresh;
    if (path === null || key === null) return;
    let alive = true;
    load<T>(key, () => fetchGames<T>(path, mode), true).then(
      (data) =>
        alive &&
        setState((current) => {
          if (current.key !== key || !current.done) return current; // the initial load is still running
          if (current.error === undefined && JSON.stringify(current.data) === JSON.stringify(data)) return current;
          return { key, data, done: true };
        }),
      () => {
        // Keep what is on screen; the next tick tries again.
      },
    );
    return () => {
      alive = false;
    };
  }, [refresh, key, path, mode]);

  const retry = useCallback(() => {
    if (key) cache.delete(key);
    setState({ key: null, done: false });
    setAttempt((n) => n + 1);
  }, [key]);

  if (path === null) return { status: "idle", retry };
  if (state.key !== key || !state.done) return { status: "loading", retry };
  if (state.error !== undefined) return { status: "error", error: state.error, retry };
  return { status: "success", data: state.data as T, retry };
}
