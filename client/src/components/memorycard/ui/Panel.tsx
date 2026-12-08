import type { JSX, ReactNode } from "react";
import type { GameSlug } from "../../../lib/memorycard/types";

interface PanelProps {
  title: ReactNode;
  icon?: ReactNode;
  /** Dark analytics panel or table panel; the same body since D112 (removed in the next pass). */
  tone?: "dark" | "light";
  /** A game's own panel: its title banner takes the game's colour (D78). */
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

/** The dashboard's bevelled panel: a hard shadow, an outline and a slanted title bar. */
export function Panel({
  title,
  icon,
  tone = "dark",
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
    <section className={`mc-panel mc-panel--${tone} ${className}`} data-game={game} aria-labelledby={id ? `${id}-title` : undefined}>
      <div className="mc-panel__frame mc-bevel">
        <div className="mc-panel__body mc-bevel">
          <div className="mc-panel__header">
            <Heading className="mc-panel__title mc-display" id={id ? `${id}-title` : undefined}>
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
