import type { JSX, ReactNode } from "react";
import { describeError } from "../../../lib/memorycard/errors";
import type { QueryState } from "../useGamesQuery";

export function Loading({ rows = 4, label = "Loading" }: { rows?: number; label?: string }): JSX.Element {
  return (
    <div className="mc-skeleton" role="status" aria-live="polite">
      <span className="mc-sr-only">{label}…</span>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} style={{ width: `${92 - ((i * 17) % 35)}%` }} />
      ))}
    </div>
  );
}

export function Empty({ children }: { children: ReactNode }): JSX.Element {
  return <p className="py-3 text-sm opacity-80">{children}</p>;
}

export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }): JSX.Element {
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 py-2 text-sm">
      <span>{describeError(error)}</span>
      {onRetry && (
        <button type="button" className="mc-button mc-slant" onClick={onRetry}>
          Retry
        </button>
      )}
    </div>
  );
}

interface QueryProps<T> {
  query: QueryState<T>;
  rows?: number;
  /** True when the loaded data has nothing to show. */
  isEmpty?: (data: T) => boolean;
  empty?: ReactNode;
  children: (data: T) => ReactNode;
}

/** Loading, error and empty states around a query's content. */
export function Query<T>({ query, rows, isEmpty, empty, children }: QueryProps<T>): JSX.Element {
  if (query.status === "error") return <ErrorState error={query.error} onRetry={query.retry} />;
  if (query.status !== "success" || query.data === undefined) return <Loading rows={rows} />;
  if (isEmpty?.(query.data)) return <Empty>{empty ?? "No public results yet."}</Empty>;
  return <>{children(query.data)}</>;
}
