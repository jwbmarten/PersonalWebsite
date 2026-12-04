import { createContext, useContext } from "react";
import type { DashboardContext } from "../../lib/memorycard/client";

export const DashboardCtx = createContext<DashboardContext | null>(null);

/** The catalog, "today" in the reporting zone, and the preview mode. */
export function useDashboard(): DashboardContext {
  const value = useContext(DashboardCtx);
  if (!value) throw new Error("useDashboard outside the Memorycard dashboard");
  return value;
}
