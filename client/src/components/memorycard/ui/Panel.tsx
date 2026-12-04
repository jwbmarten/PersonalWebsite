import type { JSX, ReactNode } from "react";

export type Scope = "day" | "period" | "alltime" | "today";

const SCOPE_DEFAULT: Record<Scope, string> = {
  day: "Daily",
  period: "Selected period",
  alltime: "All time",
  today: "As of today",
};

/**
 * Says which period a panel's figures cover, so daily, selected-period and all-time figures
 * are never confused when they appear together.
 */
export function ScopeTag({ scope, children }: { scope: Scope; children?: ReactNode }): JSX.Element {
  return (
    <span className={`mc-scope mc-scope--${scope}`}>
      <span>{children ?? SCOPE_DEFAULT[scope]}</span>
    </span>
  );
}

interface PanelProps {
  title: ReactNode;
  icon?: ReactNode;
  /** Dark analytics panel (charcoal) or light table panel (paper). */
  tone?: "dark" | "light";
  scope?: { scope: Scope; label?: ReactNode };
  actions?: ReactNode;
  /** The period the figures cover, as a quiet first line of the footer (the Overview's
   * convention, in place of a header tag). */
  period?: ReactNode;
  footer?: ReactNode;
  flush?: boolean;
  className?: string;
  headingLevel?: 2 | 3;
  id?: string;
  children: ReactNode;
}

/** The dashboard's bevelled panel: a hard shadow, an outline and a slanted title bar. */
export function Panel({
  title,
  icon,
  tone = "dark",
  scope,
  actions,
  period,
  footer,
  flush,
  className = "",
  headingLevel = 2,
  id,
  children,
}: PanelProps): JSX.Element {
  const Heading = headingLevel === 2 ? "h2" : "h3";
  return (
    <section className={`mc-panel mc-panel--${tone} ${className}`} aria-labelledby={id ? `${id}-title` : undefined}>
      <div className="mc-panel__frame mc-bevel">
        <div className="mc-panel__body mc-bevel">
          <div className="mc-panel__header">
            <Heading className="mc-panel__title mc-display" id={id ? `${id}-title` : undefined}>
              {icon}
              <span>{title}</span>
            </Heading>
            {scope && <ScopeTag scope={scope.scope}>{scope.label}</ScopeTag>}
            {actions && <div className="mc-panel__actions">{actions}</div>}
          </div>
          <div className={`mc-panel__content ${flush ? "mc-panel__content--flush" : ""}`}>{children}</div>
          {(footer || period) && (
            <div className="mc-panel__footer">
              {period && <span className="mc-panel__period">{period}</span>}
              {footer && <span>{footer}</span>}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
