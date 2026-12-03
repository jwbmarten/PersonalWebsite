# Regression checklist

Run the relevant parts before every review checkpoint that touches the frontend, API, or infrastructure. This list covers the features the Memorycard and redesign work is most likely to affect; it is not exhaustive. Compare against [`baseline.md`](baseline.md), and update this list when features are added (for example, `/memorycard`).

## Automated (local stack running)

```bash
docker compose up -d --build                  # or just site_api after Java changes
                                              # NB: rebuilding site_api applies new Flyway migrations to pwDEV. In 4a.1, V4 is applied to pwDEV only with explicit authorization at the final verification checkpoint (approving or committing V4 is not that authorization)
(cd client && npm run build && npm run lint)  # lint: no new problems beyond the baseline's 14
(cd client && npm test)                       # date/time helper tests (Node's built-in runner)
(cd services/api && ./mvnw test -Dtest='*ControllerTest')   # web-layer tests; no database or Docker needed
(cd services/api && ./mvnw test)                            # full suite; needs Docker (Testcontainers PostgreSQL, never pwDEV)
bash scripts/smoke-local.sh                   # API endpoints, input validation, SPA routes, no IPs in stats
node scripts/capture-screenshots.mjs          # screenshots, console errors, AnalyticsPing
```

For visual changes, keep the previous `.baseline/screenshots/` by copying the folder first. Then compare the before and after images at 1440, 390 and 320 px.

## Manual

Run these in a real browser at http://localhost:8088 (the built site) or http://localhost:5173 (Vite).

### Analytics tracking (`AnalyticsPing`)
- [ ] A full load of `/`, `/stats` and `/status` each sends one `POST /api/track?path=...` (DevTools Network panel; type `ping`).
- [ ] Client-side navigation through the nav links sends a track request for the new path. A query string is included; hash-only changes are not tracked.
- [ ] In Vite dev mode, StrictMode sends each track request twice. That is expected; the production build sends once.

### `/status` (Raspberry Pi metrics)
- [ ] Server status shows ONLINE, plus the uptime. A brief initial "DOWN" flash is pre-existing.
- [ ] Connection latency appears after load. It stays on "connecting..." until the window has focus, and re-checks after tab or focus changes.
- [ ] The CPU temperature, CPU usage and memory cards show values. Temperature is 0.0 under WSL; that is expected.
- [ ] The three line charts render and update every 30 s without re-animating or jumping.
- [ ] Chart time labels match the viewer's local clock, not UTC.
- [ ] Stop the API (`docker compose stop site_api`): an error message appears and the page does not crash. Start it again: the page recovers on the next poll.

### `/stats` (site analytics)
- [ ] The summary cards, the "Visits per day" area chart, the Top pages and Top countries bar charts, and the Recent visits table render.
- [ ] The Days selector (7/14/30/90) refetches and redraws the area chart.
- [ ] "Visits per day" labels show the correct UTC calendar day (today's visits are not labeled with yesterday's date).
- [ ] No IP addresses appear anywhere on the page or in its API responses.

### Home
- [ ] The Music recommendation card loads a track, and "NEXT TRACK" fetches a different one.
- [ ] The server status and latency cards behave as on `/status`.
- [ ] Section fade-ins play on scroll, and the nav fades out after the hero.

### Navigation and responsive behavior
- [ ] On desktop, the nav links go to Home, RPi Metrics and Site Analytics, and the GitHub and LinkedIn links open.
- [ ] On mobile (390 px), the hamburger opens the menu. Escape and a backdrop click close it, and focus returns to the hamburger.
- [ ] Touch-emulated scrolling (DevTools device mode) over a chart scrolls the page rather than getting stuck. This is the `pointer: coarse` fix; tooltips are disabled on touch, which is pre-existing behavior.
- [ ] There is no horizontal overflow at 320 px on any page.

### Privacy and safety
- [ ] No secrets, `.env` values, visitor IPs or database dumps appear in the diffs or committed files.
- [ ] `git status` is free of `*:Zone.Identifier` files, `dist/` and `node_modules/`.
