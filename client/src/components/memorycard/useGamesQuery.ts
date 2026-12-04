import { useCallback, useEffect, useState } from "react";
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
const cache = new Map<string, { at: number; promise: Promise<unknown> }>();

function load<T>(key: string, run: () => Promise<T>): Promise<T> {
  const hit = cache.get(key);
  if (hit && Date.now() - hit.at < TTL_MS) return hit.promise as Promise<T>;
  const promise = run();
  cache.set(key, { at: Date.now(), promise });
  promise.catch(() => cache.delete(key));
  return promise;
}

/** Fetches a public games API path (null: nothing to fetch yet). */
export function useGamesQuery<T>(path: string | null): QueryState<T> {
  const { mode } = useDashboard();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{ key: string | null; data?: T; error?: unknown; done: boolean }>({
    key: null,
    done: false,
  });
  const key = path === null ? null : `${mode} ${path}`;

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
