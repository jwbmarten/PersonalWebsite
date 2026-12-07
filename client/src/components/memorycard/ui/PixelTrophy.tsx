// The owner's gold pixel-art trophy (D106), 52 × 55 px, drawn with hard pixel edges
// (memorycard.css, .mc-pixel-trophy). Decorative: the text around it says who won.
import type { JSX } from "react";
import trophyArt from "../../../assets/memorycard/trophy.png";

const TROPHY_SIZE = { width: 52, height: 55 } as const;

export function PixelTrophy({ className }: { className?: string }): JSX.Element {
  return (
    <img className={`mc-pixel-trophy${className ? ` ${className}` : ""}`} src={trophyArt} alt=""
      width={TROPHY_SIZE.width} height={TROPHY_SIZE.height} decoding="async" draggable={false} />
  );
}
