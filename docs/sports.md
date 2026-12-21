# Sports

Scores, fixtures and standings for the teams and leagues you follow, with your team's live game
in a live score notification. Inspired by Apple Sports' focus (your teams first, scores at a glance; no news,
video or betting), in Tessera's Material 3 Expressive style with dynamic colour.

## Leagues

NBA, WNBA, NBL, AFL, NRL, MLB and NFL. The maintainer also asked for the WNBL, but ESPN doesn't
carry it (checked 2026-11-21: none of ESPN's 15 basketball leagues is the WNBL); it needs another
source, behind the same `ScoreSource` interface.

## Data source (network)

Sports needs the network; this spec is the justification CLAUDE.md asks for.

- **ESPN's public JSON** (`site.api.espn.com`): keyless, live scores for every league above. It's
  undocumented and unofficial, so it may change without notice, and F-Droid would mark the app
  with the NonFreeNet anti-feature. Everything goes through `ScoreSource`, so another source can
  replace it. The maintainer chose it (2026-11-21).
- Only league and team ids and dates are sent. Team logos come from ESPN's image server.
- Requests: a scoreboard per followed league for yesterday, today and tomorrow (ESPN's days are
  US time for US leagues, and it no longer accepts date ranges), and a season schedule per
  followed team. Where both have a game, the scoreboard's is fresher.
- **Box score** (0.7): the game summary the sheet already asks for (`summary?event=<id>`) carries
  each player's stats for every league but the NRL, so the box score is shown in the app with no
  extra request. Where it has none (the NRL, or a summary without players), the button opens
  ESPN's public box-score page (the summary's own link, else one built from the league and game id
  by `Espn.boxScorePageUrl`) in the browser through `ACTION_VIEW`: no Custom Tabs library, and the
  app itself sends nothing more. Only `https` links on espn.com are opened.
- The app credits "Scores from ESPN".

## Following

- First run (and Edit teams): switch leagues on, then pick teams (chips with logos). With no team
  picked, a league shows all its games around today.
- Follows are stored on the device (`follows.json`).

## Screens

- **Scores** (0.2, laid out like Apple Sports): tabs Yesterday (results from the last three days,
  older days under their date), Today (live games, then results, then "Later today") and Upcoming
  (a week ahead, by day). A game card: the league centred on top; away team left, home right
  (logo with the name under it, a star on the outer edge for followed teams); beside each logo the
  score, or before the game the team's record; between them the clock with a red dot, "Final"
  (the loser dimmed) or the start time. The broadcaster is only in the game sheet. Logos use
  ESPN's dark-background versions on a dark theme. Pull to refresh; while the
  app is open it refreshes every 15 s when something is live, about to start or past its start
  time but not yet under way (games often start late), every 5 min otherwise.
- **Leagues** (a screen from the top bar, a tab per followed league): Games (yesterday to three days ahead) and Standings
  (conferences or one ladder, with the league's columns: NBA/WNBA/NBL W, L, PCT, GB, STRK; AFL P,
  W, L, D, %, PTS; NRL P, W, L, D, PD, PTS; MLB W, L, PCT, GB, STRK; NFL W, L, T, PCT, STRK).
  Followed teams are highlighted and starred.
- **Game** (a sheet): the score card, the line score by period, and each team's leaders. The
  sheet opens once the details are in (a loading indicator shows over the list meanwhile, until
  the sheet has finished rising over it, then fades; Back cancels), so it comes up at its final height instead of growing and jumping.
  Under the leaders, **Box score** opens the box score screen, or ESPN's box-score page when the
  summary has no player stats (see Data source).
- **Box score** (0.7, a screen over the sheet; Back returns to it): a tab per team (away first),
  then a table per stat group as ESPN gives them (one for basketball and the AFL; batting and
  pitching for MLB; passing, rushing and so on for the NFL). The player column stays put while
  the stats scroll sideways; ESPN's labels head the columns, the team's totals end each table, and
  a player who didn't play shows ESPN's reason. "Open on ESPN" in the top bar opens the full page.
  While the game is live it refreshes with the sheet (every 15 s).
- **Settings**: Live scores on or off; Hide scores (0.3).
- **Team** (0.3, a screen): from the team chips under a game's score in its sheet, or a row in the
  standings. The logo, record and standing as ESPN words them ("14-3 · 1st in Atlantic
  Division"), the next five games, the last ten results (newest first) and the roster (number,
  name, position) where ESPN has one: US leagues do, the AFL and NRL don't. A star in the top bar
  follows or unfollows the team.
- **Spoiler-free** (0.3, Settings → Scores → Hide scores, off by default): live and final games show a
  dash for each score and no winner dimming; tapping a card shows that game's score (for this
  session), and opening a game shows it too. Live scores then show the teams and clock only
  ("Rockets at Nuggets", "3:20 - 4th", a "Live" chip), and so does the widget.
- **Widget** (0.3, "My team", Glance, 4×1, home and lock screen): a followed team's live game,
  else its next game in the coming week, else its latest result from the last three days
  (`WidgetPick`, unit tested): logos, abbreviations, scores (or records before the game) and the
  clock or start time. It fetches when drawn (every 30 minutes) and live scores redraw it with
  each score.

## Live scores

While a followed team plays, its score is in an ongoing notification laid out as Apple Sports
does on the lock screen (0.5; before, an Android Live Update with a progress bar):

- **Expanded:** the league above; each team's logo and big score on its side (away left, home
  right), the clock between; the names under the logos, the away team's left-aligned and the home
  team's right-aligned, with football's down and distance between; the last play below.
- **Collapsed:** the logos, scores and clock on one line.
- After full time the losing score is dimmed, and a dismissible final score stays for up to
  three hours. Spoiler-free leaves out the scores and the last play.
- Logos are the dark-background ones in dark mode; text uses the system's notification styles.
- Two or more games at once: Android (16+) bundles an app's notifications, so the lock screen shows
  a line per game until it's expanded; per-game groups don't stop it.
- The title and text stay "Rockets 115 · Nuggets 117" and "3:20 - 4th · Nuggets by 2" for screen
  readers, watches and cars.
- **Not a Live Update:** Android promotes only standard layouts to a Live Update (the status bar
  chip, the pinned place on the lock screen). The maintainer chose the Apple Sports layout over
  those (2026-11-23).

### Refreshing (1.1)

A score is worth checking when someone can see it, so the live score follows the screen
(`LiveSchedule`, unit tested).

**While a followed game is live, a foreground service watches it** (`LiveService`, type
`specialUse`; docs/decisions.md, 2026-12-21). Its notification is the live score itself, so
nothing extra appears in the shade.

- **Screen on:** a check every 15 s, asking ESPN's current scoreboard for the live games' leagues
  only (one small request each; ESPN caches scoreboards for up to about 10 s, so faster wouldn't
  be fresher). Every 10 minutes it fetches everything followed instead, to catch another followed
  game starting.
- **Screen off:** a check every minute (a watch, a car or the always-on display may still show the
  notification). It holds no wake lock, so a phone in deep sleep may stretch this.
- **Waking the phone:** the service listens for the screen coming on and the phone being unlocked
  (`ACTION_SCREEN_ON`, `ACTION_USER_PRESENT`, registered at run time) and checks straight away, at
  most once every 20 s. A foreground service's process isn't frozen, so these arrive.
- **The game ends:** the final score stays (dismissible, for up to 3 hours), the service stops
  and WorkManager looks for the next game a minute later. With two games live, the service keeps
  whichever one it showed first in the foreground until that one ends.
- **A backstop:** WorkManager still runs every 15 minutes while the service watches. A run that
  finds it watching only books the next one; one that doesn't (Android stopped it) starts it again.

**Starting it.** Android lets an app start a foreground service from the background only in some
cases. Two of them apply here: the app's battery use is Unrestricted, or the user tapped one of
its notifications.

- When live scores are turned on (picking teams in the first run, or the switch in Settings), the
  app asks once to let Sports run in the background (the system's "Let app always run in
  background?" dialog). Settings → Scores → **Keep up in the background** shows whether it's
  allowed and asks again when tapped.
- Opening Sports during a game starts the service too.
- Otherwise the live score has a **Refresh** button. Tapping it starts the service, which then
  keeps the score current until the game ends.

**When it can't start** (battery optimised, the app closed, Refresh not tapped), WorkManager
watches as it did in 0.7: a run checks every 15 s with the screen on for up to 9 minutes, and
with the screen off one quick check every 2 minutes. JobScheduler's quota and Doze may hold these
back, so the score can fall minutes behind until Refresh is tapped or the app is opened.

**No game live:** it sleeps until a minute before the next followed game, then checks every
minute until that game starts (ESPN's games often start late, and the game stays "scheduled" until
then), up to 3 hours after its scheduled time. With nothing coming, it looks again in 6 hours.

**The widget** is redrawn from the scores the check just fetched, and only when they changed: it
doesn't fetch them again.

Why the score went stale in 0.7 (a Kings vs Heat game stuck at 9:26 in the 2nd with 2 minutes
left): back-to-back 9-minute runs use up the time JobScheduler gives an app that isn't in its
"active" standby bucket (about 10 minutes per 2 hours for "working set", per 8 hours for
"frequent"), so the next run waited. And once no job ran, Android froze the cached app, which
queues runtime broadcasts until it thaws, so waking the phone never reached the screen-on receiver.
While the app is open, live games refresh every 15 s on its own screens too.

## Engine (pure Kotlin, unit tested)

- ESPN JSON → games, teams, standings and game detail, read loosely (fields can be missing, and
  a score is a string on scoreboards but an object on schedules).
- Sections (live, today, upcoming, recent) in the device's time zone; which games are followed;
  the refresh schedule; the live score's schedule and wake debounce (`LiveSchedule`, `RefreshGate`);
  box scores and the box-score page URL.

## Permissions

| Permission | Why |
|------------|-----|
| `INTERNET` | Scores, fixtures, standings and logos. |
| `POST_NOTIFICATIONS` | Live scores for followed teams' games. Asked when teams are picked. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The live score's foreground service while a followed game is live (Refreshing). |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asks once to make battery use Unrestricted, the only way Android lets that service start from the background. Optional: without it, Refresh on the live score starts it. |

## Out of scope for v0.1

WNBL (needs a source; ESPN doesn't carry it), betting odds, news, video, fantasy, player profiles,
Wear OS.

## First run

See [setup.md](setup.md) for what sports asks for the first time it opens.
