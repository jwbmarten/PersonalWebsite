// Fetches from the public games API (/api/games/**, relative URLs only). Errors become an
// ApiError; there is never a fallback to other data.
//
// The development preview: in `npm run dev` only, ?preview=1 (or empty|error|slow|partial) in
// the URL switches the dashboard to recorded synthetic data until ?preview=0. The branch is
// guarded by import.meta.env.DEV, which Vite replaces with `false` in production builds, so the
// preview code and fixtures are dropped from them.

import { ApiError } from "./errors.ts";
import { parsePreviewParam, PREVIEW_STORAGE_KEY, type PreviewMode } from "./preview/mode.ts";
import { todayIn } from "./ranges.ts";
import type { Catalog } from "./types.ts";

/** The preview mode for this page load; always "off" in production builds. */
export function previewMode(): PreviewMode {
  if (!import.meta.env.DEV) return "off";
  const requested = parsePreviewParam(new URLSearchParams(window.location.search).get("preview"));
  if (requested === "off") sessionStorage.removeItem(PREVIEW_STORAGE_KEY);
  else if (requested) sessionStorage.setItem(PREVIEW_STORAGE_KEY, requested);
  return parsePreviewParam(sessionStorage.getItem(PREVIEW_STORAGE_KEY)) ?? "off";
}

export async function fetchGames<T>(path: string, mode: PreviewMode, signal?: AbortSignal): Promise<T> {
  if (import.meta.env.DEV && mode !== "off") {
    const preview = await import("./preview/previewFetch.ts");
    return (await preview.previewFetch(path, mode, signal)) as T;
  }
  let response: Response;
  try {
    response = await fetch(`/api${path}`, { signal, headers: { Accept: "application/json" } });
  } catch (error) {
    if (error instanceof DOMException && error.name === "AbortError") throw error;
    throw new ApiError(0, "network_error");
  }
  if (!response.ok) {
    let code = "http_error";
    try {
      const body = (await response.json()) as { error?: unknown };
      if (typeof body.error === "string") code = body.error;
    } catch {
      // Not JSON (e.g. a proxy error page): keep the generic code.
    }
    throw new ApiError(response.status, code);
  }
  return (await response.json()) as T;
}

export interface DashboardContext {
  catalog: Catalog;
  /** Today in the reporting zone (the fixtures' fixed day in the preview). */
  today: string;
  mode: PreviewMode;
}

export async function loadContext(mode: PreviewMode, signal?: AbortSignal): Promise<DashboardContext> {
  const catalog = await fetchGames<Catalog>("/games", mode, signal);
  if (import.meta.env.DEV && mode !== "off") {
    const preview = await import("./preview/previewFetch.ts");
    return { catalog, today: await preview.previewToday(), mode };
  }
  return { catalog, today: todayIn(catalog.reportingZone), mode };
}
