# Regression checklist

Run the relevant parts before every review checkpoint that touches the frontend, API, or infrastructure. This list covers the features the Memorycard work is most likely to affect; it is not exhaustive. Compare against [`baseline.md`](baseline.md), and update this list when features are added (for example, `/memorycard`).

## Automated (local stack running)

```bash
docker compose up -d --build                  # or just site_api after Java changes
                                              # NB: starting a new site_api image applies any new Flyway migration to pwDEV.
                                              # That needs explicit authorization and a verified backup first (README).
(cd client && npm run build)                  # run these three separately, so lint's baseline
(cd client && npm run lint)                   # failure (exit 1) can't stop the tests; lint: exactly the baseline's 14
(cd client && npm test)                       # date/time and Memorycard helper tests (Node's built-in runner)
node scripts/check-memorycard-build.mjs       # after the build: no Memorycard preview data in client/dist
(cd services/api && ./mvnw test -Dtest='*ControllerTest')   # web-layer tests; no database or Docker needed
(cd services/api && ./mvnw test)                            # full suite; needs Docker (Testcontainers PostgreSQL, never pwDEV)
bash scripts/smoke-local.sh                   # API endpoints (incl. /api/games), input validation, SPA routes, no IPs or Discord IDs
node scripts/capture-screenshots.mjs          # screenshots, console errors, AnalyticsPing (incl. /memorycard on the real API)
# With `npm run dev` running: the Memorycard synthetic preview, both themes, 1920/1440/768/390/320 px
BASE_URL=http://localhost:5173 MEMORYCARD_PREVIEW=1 node scripts/capture-screenshots.mjs .baseline/screenshots/memorycard
```

For visual changes, keep the previous `.baseline/screenshots/` by copying the folder first. Then compare the before and after images at 1440, 390 and 320 px.

`bash scripts/smoke-local.sh` alone writes no analytics. `--track` writes 2 local `page_views` rows, and the screenshot script writes one per page load (23 against the built site, Memorycard pages included; 65 for a full preview run, which goes through the Vite proxy to the same local API).

### Database (after a migration; read-only)

- `flyway_schema_history` lists every migration as successful, and the checksums of earlier versions are unchanged.
- Existing website data is unchanged. Compare aggregate fingerprints taken before and after the migration, inside a read-only transaction: per table, `count(*)`, `max(id)` and `md5(string_agg(md5(t::text), '' ORDER BY id))`. For `page_views`, bound the query by the earlier `max(id)` and report newer rows only as path counts. Never select IPs, user agents, referrers or whole rows.
- Actuator paths other than `health` return 404 through Caddy. `/api/games*` (Phase 4b, V5) answers through Caddy with `Cache-Control: no-store`, and its JSON holds no Discord IDs (the `GameStatsDatabaseTest` scan is the automated check). A leaderboard's `rule` shows the eligibility settings in use (default `{"minimum":3,"fraction":0.25}`; D39).
- V1–V6 are applied to pwDEV (V5 on 2026-12-03, V6 on 2026-12-04), with `game_players.erased_at` present and V1–V5 checksums unchanged. A new migration again needs authorization and a verified backup (`bash scripts/backup-prod-db.sh --local --dir <private dir> --verify`).
- Fingerprints: `docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -X -At -v ON_ERROR_STOP=1 [-v page_views_max=<earlier max id>]' < scripts/db-fingerprints.sql` (read-only; counts and hashes only).
- `/api/internal/*` always returns 404 through Caddy, including path variants: `bash scripts/check-caddy-internal-block.sh` (a throwaway Caddy with the repository Caddyfile; it never touches the running stack), and `bash scripts/check-internal-block-live.sh http://localhost:8088` against the running Caddy (read-only; Caddy's empty 404 for every variant, `no-store` on `/api/games`).
- Public analytics: `/stats/recent` referrers are bare origins and paths carry no query or fragment; top pages and referrers group by bare path and host, with IP-address hosts withheld (`(ip address)`; D70; `smoke-local.sh` asserts it).
- Erasure (D65): the full suite's `PlayerErasureTest` and `PlayerErasureConcurrencyTest`; Memorycard's `players erase` tests and contract fixture `player-erasure.json`; end to end, Memorycard's `scripts/e2e_local.sh` (`tests/e2e/test_z_erasure_flow.py`: the CLI erases a public synthetic player, the public statistics drop them, and a repeated post, a new post and an edit are ignored).
- Before a release: `bash scripts/scan-images.sh` over the release images (offline Trivy; findings assessed in tech-debt), and container log rotation in place (`docker inspect -f '{{.HostConfig.LogConfig}}' <container>`: json-file, 10m × 3).
- Backups: `backup-prod-db.sh` never lets a failed or unverified run displace or prune the last good dump.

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

### `/memorycard` (dashboard)
Review populated views on the development preview (`npm run dev`, then http://localhost:5173/memorycard?preview=1) and empty states on the real API (http://localhost:8088/memorycard while pwDEV has no game data).
- [ ] `?preview=1` shows the synthetic league with no banner, exactly as production would look (D53); the "Preview · Synthetic data" banner shows for `?preview=empty|error|slow|partial`; `?preview=0` leaves the preview. The built site (8088) ignores `?preview` and shows real (empty) data.
- [ ] Overview: the stepper moves a day at a time and stops at the latest date; `?date=2026-11-20` (preview) opens that day with a MapTap tie (both players win, "tied"); a recap link `/memorycard?date=YYYY-MM-DD` opens that date and stays on it. The scoreboard has one column per game and no total; a row expands with its rounds, symbols and grid.
- [ ] Overview periods: each panel's footer names its period. Stepping back to an earlier date changes the performance panel to "10 days to <date>" or "30 days to <date>" with the new range, and the GeoHistory and Tradle breakdowns (like the scoreboard and heatmap) to that day, with their participation in the footer (a day without results says so), while the leaderboard snapshot ("Past 7/30 days", ending today) and streaks ("As of today") stay. Performance opens on All games (MapTap and GeoHistory on the left score axis, Tradle dashed on the inverted right axis, gaps on days without a puzzle); each game's own view still lists its easiest and hardest puzzles.
- [ ] Overview alignment and statistics strip (≥1280 px): the scoreboard and leaderboard tops and bottoms line up, as do the heatmap and streaks; below 1280 px they stack. Under every Tradle histogram (Overview, Analysis, player Tradle panel) the solve rate, average guesses and first-guess solves sit in the strip, readable without overflow at 320 px, and "Show data table" still opens the distribution table.
- [ ] Overview on phones (390 and 320 px): the panels run date and winners, scoreboard, MapTap heatmap, GeoHistory, Tradle, performance, leaderboard, streaks, and Tab follows the same order. The heatmap shows the player, R1–R5 and the score without sideways scrolling (no emoji); with a long name it scrolls and the sticky player column stays opaque, with no cell lines over it. The leaderboard and streaks game selectors show the chosen game's name, the others as icons with tooltips, and keep their width when the game changes.
- [ ] Overview GeoHistory round heatmap and performance period: the heatmap lists each player's five recorded symbols (on tier colours) and final score in score order, winners marked, with a key of the day's tiers; all five rounds fit at 320 px. The scoreboard, heatmaps and Tradle footers show only the date (Tradle adds its player count). Performance opens on 10D below 768 px and 30D above; choosing a period keeps it when the window is resized, and the footer, date labels and easiest/hardest lists follow the period.
- [ ] Logo intro (D54, D55, D74): on each load or refresh of Memorycard, and on returning from another page of the site, the logo animates once from its first frame (held about half a second; about 1.9 s in all) and rests on the coloured logo; switching views, dates, filters or themes doesn't replay it; with reduced motion turned on it shows the static logo at once; the logo and navigation don't move while it plays.
- [ ] Overview scoreboard: the group row (average, played and winning margin; Tradle's solve rate and solvers' guesses) sits above the column headings (D85), which sit directly above the player rows; each card is aligned with its game, and all three games still fit at 320 px. The primary navigation shows four destinations (2 × 2 on phones) with the current view in yellow; the theme toggle is separate. The group summary cards sit centred under their games (a "Tied" chip on a tied day), scores line up across each row, and the site navigation stays pinned at the top without covering content.
- [ ] Daily ordering and charts (D85): scoreboard rows run from the best average daily rank over the games each player played (shared ranks count as given; a missing game neither helps nor hurts), an equal average going to whoever played more games, then by name; the MapTap round heatmap shows figures on the heat colours with no emoji (GeoHistory keeps its symbols); the Overview's Tradle chart counts players (whole-number ticks, "Number of players" and "Number of guesses" axis titles, X last), and its tooltip and data table give the same counts; Analysis and profiles keep percentages. The page note reads "Statistics reflect publicly visible players."
- [ ] Visual refinements (D76), on the preview in both themes at 1440, 390 and 320 px, on a busy day (`?date=2026-11-29`) and a quiet one (`?date=2026-10-22`): the Leaderboard and Streaks game selectors look like the Players/Analysis game bar (selected game filled in its colour and named, the others icons only, width unchanged); timeframe buttons on Overview, Leaderboards and Analysis are slate with cream text, the selected one yellow, with no box around them. The day heatmaps have centred names and totals from 640 px, larger totals (winner yellow), alternating name and total cells, dark gutters and rounded outer corners per row. Leaderboard and streak rows alternate, medals follow ranks (shared on ties), first place has a subtle tint. The scoreboard reads "Group stats" under a people icon. Every Tradle statistic strip is one lighter rounded surface. Night: distinct page, navigation, panel and row surfaces; readable heat figures; card heights and the grid unchanged; no sideways overflow.
- [ ] Overview panel families (D77), both themes, 1440, 390 and 320 px, busy and quiet days: no Overview panel has a yellow frame. Today's Scores, both round heatmaps and Tradle guesses have light bodies in paper (cream gutters, pale-yellow winning total with charcoal figures, wine trophies, a sunken cream Tradle strip) and the slate body with a lighter slate frame in night, with yellow titles; Leaderboard, Streaks and Performance have darker bodies, subdued frames and cream titles with yellow icons. Selected tabs, timeframe buttons, winning cells and first place stay yellow; the other views are unchanged.
- [ ] Consistency pass (D78), all four views in both themes at 1440, 390 and 320 px: no panel or player card has a yellow frame (the main navigation keeps its yellow frame; the scoreboard's group boxes keep their game borders). Game banners: Overview round heatmaps and Tradle guesses; the three leaderboards; a profile's three all-time cards and its round panel; Analysis Players by round, Points lost by round, Round performance, Guess distribution and Guesses by player, each in its game's colour with readable title and icon. Everything else keeps the near-black banner. The Overview Performance selector: inactive tabs dark with cream labels, All games yellow, a chosen game in its colour, 10D/30D unchanged, fitting at 320 px.
- [ ] Theme preference (D78), in a fresh browser profile: with the device set to dark the first visit opens in night, with light in paper; changing the device setting while the page is open switches it at once. After using the toggle, the choice is kept on reload and later visits and no longer follows the device.
- [ ] Accent (D79), both themes: selected tabs and timeframe buttons, the date stepper, Daily Winners, panel titles, navigation icons and the theme toggle use the same golden yellow in paper as at night (no lemon yellow); winning cells and first-place rows keep their pale yellow. The main navigation has a near-black frame in paper and a slate one at night.
- [ ] Slanted buttons (D81), both themes: the theme toggle, Back to today, the date arrows, the Daily Winners tab, the chosen timeframe and Show more are solid shapes with no added edge. Tabbing to each button and date arrow shows a near-black ring inside it, parallel to its slant and not cut off; clicking one with the mouse shows no ring. The Overview's chart panel is titled "Recent Performance".
- [ ] Overview today and rollover (D56): `/memorycard` with no date shows New York today with "Live · today", even before anyone has posted (an empty day says results appear as players post them); at New York midnight an open tab moves to the new day by itself. An explicit `?date=` (a recap link, or today's date) stays put across midnight and new results, with "Back to today" (or "Follow today" when it is today), which clears the date and follows today again. The preview stays on its fixed day.
- [ ] Overview refresh (D56): while following today (or viewing today or a later date) and the tab is visible, `/api/games/daily` is requested about once a minute; nothing while the tab is hidden; once on returning to it; nothing after leaving Memorycard. A refresh never flashes skeletons, collapses an expanded row, resets a selector or replays the logo.
- [ ] Leaderboards (D56): one shared timeframe selector (7 days, 30 days, all time, custom; an invalid or longer-than-366-day custom range is refused before any request) above MapTap, GeoHistory and Tradle tables; no game selector. Each table sorts on its own (`?maptapSort=` etc.; the rank column stays); medals for the top three eligible ranks (shared on ties), a yellow first-place row, centred figures, green/red form arrows; unranked players sit in a "Not yet ranked" section in the same columns; footers give the period and the eligibility sentence; names open profiles. `?game=tradle` scrolls to Tradle. Reloading keeps the range and sorts. At 1440 px and wider the rank and player columns line up across the three tables (D57), the timeframe selector has no box around it, and "About these columns" under each table (and each explained header's tooltip and screen-reader description) explains Form, Streak, Longest and, for Tradle, Avg guesses and Solve streak, saying which are this period's and which are current.
- [ ] Leaderboards on phones (390 and 320 px): all three tables show; each scrolls sideways inside its panel with the rank and name columns pinned and opaque; no page overflow; the timeframe selector fits.
- [ ] Site navigation on `/memorycard`: sticky, with a faint bottom border and a soft shadow (no heavy black line) in both themes; other pages unchanged.
- [ ] Players: the directory lists public players only; a profile switches player and game; the calendars and history cover the last 365 days; an unknown slug shows "Player not found".
- [ ] Players directory (D58): player cards in 3 columns from 1280 px, 2 from 640 px and 1 below; each whole card opens the profile (one link, named by the player, with the totals as its description) and shows total puzzles, each game's count in its colour and the last day played; "GeoHistory" stays whole at 320 px; no consent paragraph (the masthead's "Public players only" note remains, and hidden players are still absent).
- [ ] Player profile (D58), for MapTap, GeoHistory and Tradle in both themes: "◀ All players" returns to the directory; the name is large; the switch-player menu keeps the game. The "Game breakdown" heading is larger and set well apart from the all-time cards, and its bar is centred. The all-time cards are static (D60): neutral frames and their game's title banner (D78), no tag, hover cue or button. A tab in the bar selects that game: it takes the game's colour, `?game=` updates, Back undoes it, and the player and logo stay put. Panel periods are in footers (no header badges); the history chart has a key for each result and the rolling average; Records rows are ruled; the MapTap rounds table's label column is narrow with large round headings.
- [ ] Player records and rounds (D60), at 320, 390 and desktop for all three games: in Records, figures, units, dates and ranks or player counts line up within and across Personal bests and Biggest wins, with no sideways scrolling (units under the figures below 390 px). "MapTap round averages" colours averages on the Overview heatmap's bands. "GeoHistory round breakdown" shows each tier's share per round (R1–R5, equal columns, rounds summing to about 100%), tinted by tier and readable in both themes, with no averages; Analysis still has its GeoHistory distribution, with flat symbols.
- [ ] Player calendars (D58): month labels across the top and Mon/Wed/Fri down the side; days before the earliest public result are hatched "Before earliest result" (legend entry only when present), distinct from "No result" (D64); win outlines and day tooltips unchanged. A full year fits without scrolling from 768 px up, including 1,280 px (D59), with the last month label ending at the calendar's edge; on phones each calendar scrolls sideways, opening on the latest weeks with the weekday labels pinned, and the page itself never scrolls sideways.
- [ ] Analysis (D61), for MapTap, GeoHistory and Tradle in both themes at desktop, 1024, 390 and 320 px:
  - **Controls:** the centred game bar switches games and the timeframe sits beneath it (7 days, 30 days, all time, custom). `?game=` and `?range=` update, Back and Forward restore them, and direct links open the same view.
  - **Panels:** no date badges in panel headers; every footer names the period. Desktop order is MapTap Records | Players by round, then game history | points lost; GeoHistory Records | Round performance, then game history | overall round performance; Tradle the distribution, then game history | Records. Phones read Records and the main breakdown first (the distribution first for Tradle), game history last.
  - **Game history:** 10 rows, then "Show N more" until all the period's puzzles are listed, with the count updating. Chevrons open and close boards (several at once, kept open while more are shown; Enter works), and a new game or timeframe resets the list. Easiest and hardest tags are green and red.
  - **GeoHistory:** five round bars use the tier colours and key, with tooltips and a data table that also lists unrecognised symbols. The overall bar keeps its shares and counts, with no "Symbols seen" strip.
  - **Layout:** Records have no inner scrollbar. Nothing scrolls sideways from 320 px up.
- [ ] Analysis final adjustment (D62), for all three games in both themes at 1920, 1440, 1280, 1024, 768, 390 and 320 px:
  - **Desktop order:** MapTap and GeoHistory show Players by round (wide) | Records, then game history | the round analysis (MapTap points lost; GeoHistory round performance). Overall round performance is absent. Phones read Players by round, Records, game history, then the round analysis; Tradle is unchanged.
  - **GeoHistory Players by round:** one 100% tier bar per player per round in the tier colours, with the tier key above. Cell tooltips give each tier's share and count, and "Show data table" lists every player × round. Results match the player's result count, and no averages appear.
  - **Records and history:** Records show three best results and three margins on Analysis only (Players profiles keep theirs). Game history opens with 7 puzzles, then "Show 7 more".
  - **Overflow:** nothing scrolls sideways from 320 px up, except the opt-in data table inside its panel on phones.
- [ ] Analysis phone order and Tradle guesses by player (D63), in both themes at 1920, 1440, 1280, 1024, 768, 390 and 320 px:
  - **Phones:** game history is the last panel for MapTap (after Points lost), GeoHistory (after Round performance) and Tradle (after Records). MapTap and GeoHistory desktop layouts are as in D62.
  - **Tradle desktop:** Guess distribution with its three statistics beside Guesses by player, then Records beside the wider game history.
  - **Guesses by player:** every public player with results in the period, eligible or not. Each bar runs from dark green (1) to red (X), with labels only where they fit. The result counts match the leaderboard's Played, and X matches its failures. Tooltips and "Show data table" give exact counts and shares. The panel follows the timeframe selector.
  - **Overflow:** nothing on the page scrolls sideways; on phones only the opt-in data table scrolls, inside its panel.
- [ ] Milestone 3 final verification fixes (D64):
  - **Catalog refresh:** with the Overview open, `/api/games` is refetched about once a minute while the tab is visible, not while it is hidden, once on return, and never after leaving the dashboard. A newly dated puzzle (tomorrow's Tradle or MapTap) enables the stepper's ▶ without a reload.
  - **Long names:** a 40-character public name (with spaces, or one unbroken word) wraps in tables, and no page scrolls sideways at 320 or 390 px. The profile's player switcher stays on screen.
  - **Focus and contrast:** tabbing to the Overview's date shows a ring on the date bar. Labels inside the GeoHistory round bars stay dark on every tier colour.
  - **Production build:** `?preview=1` and `?preview=empty` change nothing on the built site (`:8088`), and `node scripts/check-memorycard-build.mjs` passes.
- [ ] `?preview=empty`, `error` (Retry), `slow` (skeletons) and `partial` behave as described in the banner.
- [ ] The paper/night toggle switches and persists across reloads; text stays legible in both. Other pages are unaffected by the choice.
- [ ] Keyboard only: tabs, segmented controls, sort headers, row expanders, "Show data table" and the theme toggle are reachable with a visible focus ring. With reduced motion, charts don't animate.
- [ ] 1920, 1440, 768, 390 and 320 px: no horizontal page overflow; the scoreboard shows all three games at 320 px; wide tables scroll inside their panel.

### Navigation and responsive behavior
- [ ] On desktop, the nav links go to Home, RPi Metrics, Site Analytics and Memorycard, and the GitHub and LinkedIn links open. The mobile menu lists the same pages.
- [ ] On mobile (390 px), the hamburger opens the menu. Escape and a backdrop click close it, and focus returns to the hamburger.
- [ ] Touch-emulated scrolling (DevTools device mode) over a chart scrolls the page rather than getting stuck. This is the `pointer: coarse` fix; tooltips are disabled on touch, which is pre-existing behavior.
- [ ] There is no horizontal overflow at 320 px on any page.

### Privacy and safety
- [ ] No secrets, `.env` values, visitor IPs or database dumps appear in the diffs or committed files.
- [ ] `git status` is free of `*:Zone.Identifier` files, `dist/` and `node_modules/`.
