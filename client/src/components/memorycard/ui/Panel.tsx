import type { JSX, ReactNode } from "react";
import type { GameSlug } from "../../../lib/memorycard/types";

interface PanelProps {
  title: ReactNode;
  icon?: ReactNode;
  /** A game's own panel: its banner names the game in the display face (D78, D113). */
  game?: GameSlug;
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

/** The dashboard's panel: a one-pixel chamfered outline, a title and its content (D113). */
export function Panel({
  title,
  icon,
  game,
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
    <section className={`mc-panel ${className}`} data-game={game} aria-labelledby={id ? `${id}-title` : undefined}>
      <div className="mc-panel__frame mc-bevel">
        <div className="mc-panel__body mc-bevel">
          <div className="mc-panel__header">
            <Heading className={`mc-panel__title${game ? " mc-display" : ""}`} id={id ? `${id}-title` : undefined}>
              {icon}
              <span>{title}</span>
            </Heading>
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
