import { useEffect, useState } from "react";

/** How often a live view refetches while its tab is visible. */
export const LIVE_REFRESH_MS = 60_000;

/**
 * A tick that increases about once a minute while `enabled` and the tab is visible, and once
 * when a hidden tab is shown again. Hidden tabs don't poll. Pass it to useGamesQuery's `refresh`.
 */
export function useLiveRefresh(enabled: boolean, intervalMs: number = LIVE_REFRESH_MS): number {
  const [tick, setTick] = useState(0);
  useEffect(() => {
    if (!enabled) return;
    let timer: number | undefined;
    const bump = () => setTick((n) => n + 1);
    const start = () => {
      window.clearInterval(timer);
      timer = window.setInterval(bump, intervalMs);
    };
    const onVisibility = () => {
      if (document.hidden) {
        window.clearInterval(timer);
        timer = undefined;
      } else {
        bump();
        start();
      }
    };
    if (!document.hidden) start();
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, [enabled, intervalMs]);
  return tick;
}
