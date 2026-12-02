// Date and time helpers. Conventions: docs/date-time-conventions.md.
//
// Two kinds of values come from the API, and they must not be mixed up:
// - Instants (a moment in time): ISO-8601 with an offset, e.g. "2026-12-02T19:21:52.999Z".
//   Display them in the viewer's timezone.
// - Calendar dates (a day, no time or zone): "YYYY-MM-DD", e.g. "2026-12-02".
//   Display them exactly as given; never convert them through a timezone.
//
// This file uses only erasable TypeScript syntax so Node can run its tests directly.

const ISO_DATE_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/;
const HAS_OFFSET = /(?:Z|[+-]\d{2}:?\d{2})$/i;
const CALENDAR_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * Parses an API instant. ISO date-times without an offset are treated as UTC: older
 * API versions sent /system timestamps as zone-less UTC LocalDateTime values.
 * Fractional seconds beyond milliseconds are dropped, because not every browser
 * parses them. Returns null for anything unparseable.
 */
export function parseInstant(value: string): Date | null {
  let s = value.trim();
  if (ISO_DATE_TIME.test(s)) {
    s = s.replace(/(\.\d{3})\d+/, "$1");
    if (!HAS_OFFSET.test(s)) s += "Z";
  }
  const d = new Date(s);
  return Number.isNaN(d.getTime()) ? null : d;
}

/**
 * Formats an instant as a 24-hour "HH:MM" time in the viewer's timezone (or `timeZone`,
 * mainly for tests). Unparseable input is returned unchanged.
 */
export function formatLocalTime(value: string, timeZone?: string): string {
  const d = parseInstant(value);
  if (!d) return value;
  return new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", hourCycle: "h23", timeZone }).format(d);
}

/**
 * Formats a "YYYY-MM-DD" calendar date without shifting it by any timezone. The
 * default is "Dec 2". `locale` undefined means the viewer's locale. Invalid input is
 * returned unchanged.
 */
export function formatCalendarDate(
  value: string,
  options: Intl.DateTimeFormatOptions = { month: "short", day: "numeric" },
  locale?: string,
): string {
  const m = CALENDAR_DATE.exec(value.trim());
  if (!m) return value;
  const [year, month, day] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const d = new Date(Date.UTC(year, month - 1, day));
  if (d.getUTCFullYear() !== year || d.getUTCMonth() !== month - 1 || d.getUTCDate() !== day) return value;
  // Interpret and format in UTC, so the calendar day never moves.
  return new Intl.DateTimeFormat(locale, { ...options, timeZone: "UTC" }).format(d);
}
