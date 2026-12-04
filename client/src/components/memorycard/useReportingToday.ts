import { useEffect, useState } from "react";
import type { DashboardContext } from "../../lib/memorycard/client";
import { todayIn } from "../../lib/memorycard/ranges";

/** How often a visible dashboard checks whether the reporting day has changed. */
const CHECK_MS = 15_000;

/**
 * Today in the reporting zone (America/New_York), kept current: checked every 15 s while the tab
 * is visible and again when it is shown, so the day turns over within seconds of midnight New
 * York time. The preview's "today" is the fixtures' fixed day and never changes.
 */
export function useReportingToday(context: DashboardContext | null): string | undefined {
  const zone = context && context.mode === "off" ? context.catalog.reportingZone : null;
  const [live, setLive] = useState<string | undefined>(undefined);
  useEffect(() => {
    if (!zone) return;
    let timer: number | undefined;
    const check = () => setLive(todayIn(zone));
    const start = () => {
      window.clearInterval(timer);
      timer = window.setInterval(check, CHECK_MS);
    };
    const onVisibility = () => {
      window.clearInterval(timer);
      timer = undefined;
      if (!document.hidden) {
        check();
        start();
      }
    };
    check();
    if (!document.hidden) start();
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, [zone]);
  return zone ? (live ?? context!.today) : context?.today;
}
