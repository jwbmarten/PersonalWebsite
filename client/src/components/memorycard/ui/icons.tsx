// Small inline icons for the dashboard. Decorative: always paired with visible or screen-reader
// text, so they are hidden from assistive technology.
import type { JSX, SVGProps } from "react";
import type { GameSlug } from "../../../lib/memorycard/types";

type IconProps = SVGProps<SVGSVGElement>;

function Svg(props: IconProps & { children: React.ReactNode }): JSX.Element {
  const { children, ...rest } = props;
  return (
    <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false" {...rest}>
      {children}
    </svg>
  );
}

export function DashboardIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M3 3h8v10H3V3Zm2 2v6h4V5H5Zm8-2h8v6h-8V3Zm2 2v2h4V5h-4ZM13 11h8v10h-8V11Zm2 2v6h4v-6h-4ZM3 15h8v6H3v-6Zm2 2v2h4v-2H5Z" />
    </Svg>
  );
}

export function UsersIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M9 4a4 4 0 1 1 0 8 4 4 0 0 1 0-8Zm0 10c4.4 0 8 2 8 4.5V21H1v-2.5C1 16 4.6 14 9 14Zm8.5-9.6a3.6 3.6 0 0 1 0 7.2 5.9 5.9 0 0 0 0-7.2ZM19 14.3c2.4.6 4 2 4 3.7V21h-4v-2.5c0-1.6-.8-3-2.1-4.1l2.1-.1Z" />
    </Svg>
  );
}

export function TargetIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20Zm0 2.5a7.5 7.5 0 1 0 0 15 7.5 7.5 0 0 0 0-15Zm0 3a4.5 4.5 0 1 1 0 9 4.5 4.5 0 0 1 0-9Zm0 2.5a2 2 0 1 0 0 4 2 2 0 0 0 0-4Z" />
    </Svg>
  );
}

export function LayersIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="m12 2 10 5-10 5L2 7l10-5Zm-7.6 8.6L12 14.4l7.6-3.8L22 12l-10 5-10-5 2.4-1.4Zm0 5L12 19.4l7.6-3.8L22 17l-10 5-10-5 2.4-1.4Z" />
    </Svg>
  );
}

export function PinIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M12 2a7 7 0 0 0-7 7c0 5.2 7 13 7 13s7-7.8 7-13a7 7 0 0 0-7-7Zm0 9.6A2.6 2.6 0 1 1 12 6.4a2.6 2.6 0 0 1 0 5.2Z" />
    </Svg>
  );
}

export function ColumnsIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M12 2 2 7v2h20V7L12 2ZM4 10h3v8H4v-8Zm6.5 0h3v8h-3v-8Zm6.5 0h3v8h-3v-8ZM2 19h20v3H2v-3Z" />
    </Svg>
  );
}

export function GridIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M3 3h8v8H3V3Zm2 2v4h4V5H5Zm8-2h8v8h-8V3Zm2 2v4h4V5h-4ZM3 13h8v8H3v-8Zm2 2v4h4v-4H5Zm8-2h8v8h-8v-8Zm2 2v4h4v-4h-4Z" />
    </Svg>
  );
}

export function TrophyIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M7 3h10v2h4v3a5 5 0 0 1-4.6 5A5 5 0 0 1 13 15.9V18h3v3H8v-3h3v-2.1A5 5 0 0 1 7.6 13 5 5 0 0 1 3 8V5h4V3Zm0 4H5v1a3 3 0 0 0 2 2.8V7Zm10 0v3.8A3 3 0 0 0 19 8V7h-2Z" />
    </Svg>
  );
}

export function FlameIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M13 2s1 3.2-1.4 6.3C10 10.4 8 11.8 8 14.6a4 4 0 0 0 8 0c0-1.6-.8-2.8-.8-2.8s2.8 1 2.8 4.7A6 6 0 0 1 6 16.5C6 10.6 13 8.4 13 2Z" />
    </Svg>
  );
}

export function ChartIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M3 3h2v16h16v2H3V3Zm4 12 4-5 3 3 5-7 1.6 1.2-6.4 9-3-3-2.6 3.3L7 15Z" />
    </Svg>
  );
}

export function UserIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M12 2a5 5 0 1 1 0 10 5 5 0 0 1 0-10Zm0 12c5 0 9 2.5 9 5.5V22H3v-2.5C3 16.5 7 14 12 14Z" />
    </Svg>
  );
}

export function StarIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="m12 2 3 6.6 7 .7-5.3 4.8 1.6 7L12 17.4 5.7 21l1.6-7L2 9.3l7-.7L12 2Z" />
    </Svg>
  );
}

export function ChevronLeft(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M15.5 3.5 7 12l8.5 8.5 2.1-2.1L11.2 12l6.4-6.4-2.1-2.1Z" />
    </Svg>
  );
}

export function ChevronRight(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="m8.5 3.5 8.5 8.5-8.5 8.5-2.1-2.1 6.4-6.4-6.4-6.4 2.1-2.1Z" />
    </Svg>
  );
}

export function SortIcon(props: IconProps & { dir?: "asc" | "desc" }): JSX.Element {
  const { dir, ...rest } = props;
  return (
    <Svg {...rest}>
      {dir !== "desc" && <path d="m12 4 6 7H6l6-7Z" />}
      {dir !== "asc" && <path d="m12 20-6-7h12l-6 7Z" />}
    </Svg>
  );
}

export function SunIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M12 7a5 5 0 1 1 0 10 5 5 0 0 1 0-10Zm-1-6h2v4h-2V1Zm0 18h2v4h-2v-4ZM1 11h4v2H1v-2Zm18 0h4v2h-4v-2ZM4.2 2.8l2.9 2.9-1.4 1.4-2.9-2.9 1.4-1.4Zm12.7 12.7 2.9 2.9-1.4 1.4-2.9-2.9 1.4-1.4ZM2.8 19.8l2.9-2.9 1.4 1.4-2.9 2.9-1.4-1.4ZM15.5 7.1l2.9-2.9 1.4 1.4-2.9 2.9-1.4-1.4Z" />
    </Svg>
  );
}

export function MoonIcon(props: IconProps): JSX.Element {
  return (
    <Svg {...props}>
      <path d="M14.5 2A9.5 9.5 0 1 0 22 16.6 8 8 0 0 1 14.5 2Z" />
    </Svg>
  );
}

export function GameIcon({ game, ...props }: IconProps & { game: GameSlug | string }): JSX.Element {
  switch (game) {
    case "maptap":
      return <PinIcon {...props} />;
    case "geohistory":
      return <ColumnsIcon {...props} />;
    default:
      return <GridIcon {...props} />;
  }
}
