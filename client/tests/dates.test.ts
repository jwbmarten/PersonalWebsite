// Run with `npm test` (Node's built-in test runner; Node 22.18+/24 runs TypeScript directly).
import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { formatCalendarDate, formatLocalTime, parseInstant } from "../src/lib/dates.ts";

// Timezones on both sides of UTC, including the extremes, to catch day and hour shifts.
const ZONES = ["America/New_York", "America/Los_Angeles", "UTC", "Asia/Tokyo", "Pacific/Kiritimati", "Pacific/Pago_Pago"];

function inZone<T>(tz: string, fn: () => T): T {
  const previous = process.env.TZ;
  process.env.TZ = tz; // Node applies TZ changes to Date immediately
  try {
    return fn();
  } finally {
    if (previous === undefined) delete process.env.TZ;
    else process.env.TZ = previous;
  }
}

describe("formatCalendarDate (calendar dates never shift by timezone)", () => {
  it("formats the /stats axis label as the same day in every viewer timezone", () => {
    for (const tz of ZONES) {
      assert.equal(inZone(tz, () => formatCalendarDate("2026-12-02", { month: "short", day: "numeric" }, "en-US")), "Dec 2", tz);
      assert.equal(inZone(tz, () => formatCalendarDate("2026-01-01", undefined, "en-US")), "Jan 1", tz);
    }
  });

  it("formats post dates as the same numeric date in every viewer timezone", () => {
    for (const tz of ZONES) {
      assert.equal(
        inZone(tz, () => formatCalendarDate("2025-10-01", { year: "numeric", month: "numeric", day: "numeric" }, "en-US")),
        "10/1/2025",
        tz,
      );
    }
  });

  it("returns invalid or non-date input unchanged", () => {
    for (const bad of ["2026-02-30", "2026-13-01", "12/02/2026", "", "not a date", "2026-12-02T10:00:00Z"]) {
      assert.equal(formatCalendarDate(bad, undefined, "en-US"), bad);
    }
  });
});

describe("parseInstant", () => {
  const expected = Date.UTC(2026, 11, 2, 19, 21, 52, 999);

  it("parses UTC instants with Z or an explicit offset", () => {
    assert.equal(parseInstant("2026-12-02T19:21:52.999Z")?.getTime(), expected);
    assert.equal(parseInstant("2026-12-02T14:21:52.999-05:00")?.getTime(), expected);
    assert.equal(parseInstant("2026-12-02T19:21:52Z")?.getTime(), expected - 999);
  });

  it("treats legacy zone-less timestamps (old /system API) as UTC, in every viewer timezone", () => {
    for (const tz of ZONES) {
      assert.equal(inZone(tz, () => parseInstant("2026-12-02T19:21:52.999663935")?.getTime()), expected, tz);
    }
  });

  it("drops sub-millisecond digits so all browsers can parse them", () => {
    assert.equal(parseInstant("2026-12-02T19:21:52.999663Z")?.getTime(), expected);
  });

  it("returns null for unparseable input", () => {
    assert.equal(parseInstant("nonsense"), null);
    assert.equal(parseInstant(""), null);
  });
});

describe("formatLocalTime (/status chart labels)", () => {
  it("shows UTC instants in the viewer's timezone", () => {
    assert.equal(formatLocalTime("2026-12-02T19:21:52.999Z", "America/New_York"), "14:21");
    assert.equal(formatLocalTime("2026-12-02T19:21:52.999Z", "UTC"), "19:21");
    assert.equal(formatLocalTime("2026-12-02T19:21:52.999Z", "Asia/Tokyo"), "04:21");
  });

  it("corrects legacy zone-less timestamps, which used to be shown as UTC labeled as local time", () => {
    assert.equal(formatLocalTime("2026-12-02T19:21:52.999663935", "America/New_York"), "14:21");
  });

  it("uses the viewer's own timezone by default", () => {
    assert.equal(inZone("America/New_York", () => formatLocalTime("2026-12-02T19:21:00Z")), "14:21");
    assert.equal(inZone("Asia/Tokyo", () => formatLocalTime("2026-12-02T19:21:00Z")), "04:21");
  });

  it("uses a 00-23 hour cycle and returns unparseable input unchanged", () => {
    assert.equal(formatLocalTime("2026-12-02T00:05:00Z", "UTC"), "00:05");
    assert.equal(formatLocalTime("garbage"), "garbage");
  });
});
