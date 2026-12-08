// The Medal Chest (D121): a player's lifetime medals on their profile, between Personal bests and
// the All-time summary. One panel: winning streaks (six) and multikills (two) in one row from
// 46 rem of panel width, stacked below it (streaks 3 × 2 on phones). Every achievable medal is
// always shown in its fixed order: earned ones in full colour with a gold count, the rest
// desaturated with a grey zero. Each medal is a button whose tooltip gives its name and rule, on
// hover, keyboard focus or tap; it closes on Escape, a tap elsewhere or leaving the medal.
import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, type CSSProperties, type JSX, type RefObject } from "react";
import { createPortal } from "react-dom";
import { medalLabel, playerChest, type ChestMedal } from "../../../lib/memorycard/medals";
import type { MedalTable } from "../../../lib/memorycard/types";
import doubleKill from "../../../assets/memorycard/medals/double_kill.webp";
import invincible from "../../../assets/memorycard/medals/invincible.webp";
import killingFrenzy from "../../../assets/memorycard/medals/killing_frenzy.webp";
import killingSpree from "../../../assets/memorycard/medals/killing_spree.webp";
import overkill from "../../../assets/memorycard/medals/overkill.webp";
import rampage from "../../../assets/memorycard/medals/rampage.webp";
import runningRiot from "../../../assets/memorycard/medals/running_riot.webp";
import tripleKill from "../../../assets/memorycard/medals/triple_kill.webp";
import untouchable from "../../../assets/memorycard/medals/untouchable.webp";
import { TrophyIcon } from "../ui/icons";
import { Laurel } from "../ui/Laurel";
import { Panel } from "../ui/Panel";
import { ErrorState, Loading } from "../ui/StatusState";
import type { QueryState } from "../useGamesQuery";

/** The owner's medal artwork, trimmed of transparent margins and centred on a square. */
const ART: Record<string, string> = {
  killing_spree: killingSpree,
  killing_frenzy: killingFrenzy,
  running_riot: runningRiot,
  rampage,
  untouchable,
  invincible,
  double_kill: doubleKill,
  triple_kill: tripleKill,
  overkill,
};

export function MedalChest({ query, slug }: { query: QueryState<MedalTable>; slug: string }): JSX.Element {
  const chest = query.status === "success" ? playerChest(query.data, slug) : undefined;
  return (
    <Panel id="mc-medals" title="Medal Chest" icon={<TrophyIcon />} headingLevel={3} className="mc-panel--chest"
      actions={chest && (
        <span className="mc-chest__earned">
          <strong>{chest.earned}/{chest.total}</strong> earned
        </span>
      )}>
      {query.status === "error" ? (
        <ErrorState error={query.error} onRetry={query.retry} />
      ) : !chest ? (
        <Loading rows={3} label="Loading medals" />
      ) : (
        <Medals streaks={chest.streaks} multikills={chest.multikills} />
      )}
      <span className="mc-chest-laurels" aria-hidden="true">
        <Laurel side="left" className="mc-chest-laurels__left" />
        <Laurel side="right" className="mc-chest-laurels__right" />
      </span>
    </Panel>
  );
}

/** Which tooltip is open; `pinned` when opened by a click or tap (it then outlasts the hover). */
type Open = { key: string; pinned: boolean } | null;

/**
 * The tooltip's state for one medal event. A mouse opens it on hover, a keyboard on focus; a
 * click, tap or Enter pins it open or, when pinned, closes it. Leaving the medal closes an unpinned
 * tooltip, and moving focus away closes any.
 */
function next(cur: Open, key: string, event: "enter" | "leave" | "focus" | "blur" | "toggle"): Open {
  const mine = cur?.key === key;
  switch (event) {
    case "enter":
    case "focus":
      return mine ? cur : { key, pinned: false };
    case "leave":
      return mine && !cur.pinned ? null : cur;
    case "blur":
      return mine ? null : cur;
    case "toggle":
      return mine && cur.pinned ? null : { key, pinned: true };
  }
}

function Medals({ streaks, multikills }: { streaks: ChestMedal[]; multikills: ChestMedal[] }): JSX.Element {
  const [open, setOpen] = useState<Open>(null);
  const root = useRef<HTMLDivElement>(null);

  // While a tooltip is open: Escape closes it, and so does a press anywhere but on its medal.
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(null);
    };
    const onDown = (e: PointerEvent) => {
      const medal = root.current?.querySelector(`[data-medal="${open.key}"]`);
      if (!medal?.contains(e.target as Node)) setOpen(null);
    };
    document.addEventListener("keydown", onKey);
    document.addEventListener("pointerdown", onDown);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.removeEventListener("pointerdown", onDown);
    };
  }, [open]);

  const group = (label: string, medals: ChestMedal[], kind: string) => (
    <div className={`mc-chest__group mc-chest__group--${kind}`} role="group" aria-labelledby={`mc-chest-${kind}`}>
      <h4 className="mc-chest__label" id={`mc-chest-${kind}`}>{label}</h4>
      <ul className="mc-chest__medals" style={{ "--mc-chest-cols": medals.length } as CSSProperties}>
        {medals.map((medal) => (
          <li key={medal.key}>
            <Medal medal={medal} open={open?.key === medal.key}
              onEvent={(event) => setOpen((cur) => next(cur, medal.key, event))} />
          </li>
        ))}
      </ul>
    </div>
  );

  return (
    <div className="mc-chest" ref={root}>
      {group("Winning streaks", streaks, "streaks")}
      {multikills.length > 0 && group("Multiwins", multikills, "multikills")}
    </div>
  );
}

/** One medal: artwork, name and count, stacked; a button so touch and keyboard reach its rule. */
function Medal({ medal, open, onEvent }: {
  medal: ChestMedal;
  open: boolean;
  onEvent: (event: "enter" | "leave" | "focus" | "blur" | "toggle") => void;
}): JSX.Element {
  const tipId = useId();
  const button = useRef<HTMLButtonElement>(null);
  return (
    <div className="mc-award-slot" data-medal={medal.key}>
      <button ref={button} type="button"
        className={`mc-award ${medal.earned ? "mc-award--earned" : "mc-award--locked"}`}
        aria-label={medalLabel(medal)} aria-describedby={tipId}
        onPointerEnter={(e) => e.pointerType === "mouse" && onEvent("enter")}
        onPointerLeave={(e) => e.pointerType === "mouse" && onEvent("leave")}
        // Keyboard focus only: a click or tap focuses the button too, and is handled by onClick.
        onFocus={(e) => e.currentTarget.matches(":focus-visible") && onEvent("focus")}
        onBlur={() => onEvent("blur")}
        onClick={() => onEvent("toggle")}>
        <span className="mc-award__art" aria-hidden="true">
          {ART[medal.key] && (
            <img src={ART[medal.key]} alt="" width={192} height={192} decoding="async" draggable={false} />
          )}
        </span>
        <span className="mc-award__name" aria-hidden="true">{medal.name}</span>
        <span className="mc-award__count mc-num" aria-hidden="true">{medal.count.toLocaleString("en-US")}×</span>
      </button>
      <MedalTip id={tipId} medal={medal} open={open} anchor={button} />
    </div>
  );
}

const MARGIN = 8;

/**
 * The tooltip, portalled to the dashboard root: the panel's clip-path would cut it off and its
 * filter would anchor a fixed element to the panel. Above the medal's artwork, centred and kept
 * inside the viewport (below the medal when there is no room above). Always in the DOM, so it
 * is the medal's accessible description; hidden until opened.
 */
function MedalTip({ id, medal, open, anchor }: { id: string; medal: ChestMedal; open: boolean;
  anchor: RefObject<HTMLButtonElement | null> }): JSX.Element | null {
  const tip = useRef<HTMLDivElement>(null);
  const [host, setHost] = useState<Element | null>(null);
  const [pos, setPos] = useState<{ left: number; top: number } | null>(null);

  useEffect(() => {
    setHost(anchor.current?.closest(".mc-root") ?? document.body);
  }, [anchor]);

  const place = useCallback(() => {
    const button = anchor.current;
    const box = tip.current;
    if (!button || !box) return;
    const art = button.querySelector(".mc-award__art")?.getBoundingClientRect() ?? button.getBoundingClientRect();
    const { width, height } = box.getBoundingClientRect();
    const left = Math.min(Math.max(MARGIN, art.left + art.width / 2 - width / 2), window.innerWidth - width - MARGIN);
    const above = art.top - height - 6;
    const top = above >= MARGIN ? above : button.getBoundingClientRect().bottom + 6;
    setPos({ left, top });
  }, [anchor]);

  useLayoutEffect(() => {
    if (!open) {
      setPos(null);
      return;
    }
    place();
    window.addEventListener("scroll", place, true);
    window.addEventListener("resize", place);
    return () => {
      window.removeEventListener("scroll", place, true);
      window.removeEventListener("resize", place);
    };
  }, [open, place]);

  if (!host) return null;
  return createPortal(
    <div ref={tip} role="tooltip" className="mc-award-tip" hidden={!open}
      style={pos ? { left: pos.left, top: pos.top } : { visibility: "hidden" }}>
      <span className="mc-award-tip__name">{medal.name}</span>
      {/* The button's description: its name is already the button's label. */}
      <span className="mc-award-tip__rule" id={id}>{medal.requirement}</span>
    </div>,
    host,
  );
}
