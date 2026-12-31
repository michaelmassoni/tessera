# Weather

A forecast app in the style of current Android: the conditions now, the next 24 hours, the next
10 days and the details (UV, wind, humidity, sunrise…), for your location and the places you
save. Material 3 Expressive with dynamic colour, like the rest of Tessera.

## Goals

- Answer "what's it like now, later today and this week" at a glance.
- Work without Google Play Services and without an account or API key.
- Keep working offline with the last forecast, saying how old it is.

## Data source (network)

Weather needs the network; this spec is the justification CLAUDE.md asks for.

- **Places in Australia: the [Bureau of Meteorology](https://www.bom.gov.au)**, through the
  API its own app uses (`api.weather.bom.gov.au/v1/locations/{geohash}`: location, daily and
  hourly forecasts, observations). These are the Bureau's issued forecasts, the ones on its app
  and the news, with the forecaster's text for today and the nearest station's observations.
  It's undocumented and Australia-only, so if it fails or changes, the app falls back to
  Open-Meteo. Places are addressed by 6-character geohash; only that is sent. The footer
  credits the Bureau and names the observing station.
  BOM's hourly forecast covers about three days from now, so the day details (below) also
  fetch Open-Meteo for the same place and use its hours only where BOM has none (earlier today,
  and the later days); BOM's own hours always win, and the screen says where hours came from.
- **Everywhere else, and as the fallback: [Open-Meteo](https://open-meteo.com)**: free,
  open-source forecast API (global models such as ECMWF, GFS and ICON), no key, no account, no
  tracking. Data is CC BY 4.0, so the app credits "Weather data by Open-Meteo.com".
  - Forecast: `api.open-meteo.com/v1/forecast` with `current`, `hourly`, `daily`,
    `timezone=auto`, `timeformat=unixtime`, `forecast_days=10`, always in metric (converted on
    the device, so a cached forecast survives a change of units).
  - Place search: `geocoding-api.open-meteo.com/v1/search`.
- Only coordinates rounded to 2 decimals (about 1 km) are sent. Nothing else leaves the phone.
- **Warnings (Australia, 0.4):** BOM's `/v1/locations/{geohash}/warnings`, and
  `/v1/warnings/{id}` for a warning's text, from the same API and with the same geohash.
- **Air quality (0.4):** Open-Meteo's air-quality API (`air-quality-api.open-meteo.com`, CAMS
  data, keyless) with the same rounded coordinates: the US AQI and PM2.5/PM10 now, and today's
  pollen counts (alder, birch, grass, mugwort, olive, ragweed), which CAMS has for Europe only.
- F-Droid: Open-Meteo is open source and self-hostable; BOM's app API is not documented, which
  F-Droid may flag as a non-free network service.

## Places

- **Current location** (optional): `ACCESS_COARSE_LOCATION` only, read with `LocationManager`
  (the platform's fused provider, else network, else the last known fix). No Play Services. Its
  name comes from the platform `Geocoder` when there is one, else "Current location".
- **Saved places**: search by name (Open-Meteo geocoding), shown as "Melbourne, Victoria,
  Australia". Add, delete, and move up or down (from the row's menu).
- Pages: swipe between places (current location first). The last page viewed is reopened.

## Screens

- **Forecast page** (one per place), a scrolling column:
  - Hero: place name, a large temperature, condition in words with its icon, "H 24° L 13°",
    "Feels like 21°".
  - Today's forecast (BOM only): the forecaster's text for today.
  - Next 24 hours: a horizontal row of hour chips: time ("Now" first), icon, chance of rain
    when 20% or more (a compact line under the icon), temperature.
  - The days the source gives (BOM about 8, Open-Meteo 10): one row per day: day name ("Today", "Tue"), icon, rain chance, low, a range bar
    placed on the 10 days' scale with today's current temperature marked, high.
  - Details: a grid of tiles: UV index (with its band: Low… Extreme), wind (speed, gusts,
    direction), humidity (and dew point), feels like, precipitation today, pressure,
    visibility, sun.
  - **Expressive tiles (0.6):** square tiles in Material 3 Expressive shapes, each with a picture
    in theme colours (no fixed colours, so they follow the wallpaper and dark mode): UV on a
    12-sided cookie with a dot per band (the current one large, in the error colour from High);
    wind in a circle with a big arrow the way the wind blows; humidity as a wave filled to the
    percentage with the dew point in a badge; feels like on a clover; precipitation on a cloud;
    pressure (960–1060 hPa) and air quality (US AQI 0–300, error colour past 100) as dials;
    visibility on a soft burst with a band (Good 10 km+, Moderate 4–10, Poor 1–4, Very poor);
    pollen on a flower; the sun's arc from sunrise to sunset with where it is now (after sunset,
    tomorrow's). Tiles grow taller with large text. Times follow the 24-hour setting in full
    ("14:00", never a bare "14").
  - "Updated 10 min ago" and the Open-Meteo credit at the bottom. Pull down to refresh.
  - **Warnings (0.4):** under the hero, one banner per BOM warning in force for the place (error
    colours for "major" warnings such as severe thunderstorms, floods, fire weather and
    heatwaves; tertiary for minor ones), with its short and full titles. Tapping one opens a
    sheet with when it was issued and the Bureau's text (its HTML as plain text, without the
    embedded images). Expired and cancelled warnings aren't shown.
  - **Air quality and pollen tiles (0.4):** the US AQI with its band (Good… Hazardous), and,
    where there's pollen data, today's level (Low, Moderate, High, Very high; rough bands in
    grains/m³) and the main type. They don't open the day details.
  - Tapping an hour, a day or a detail tile opens the **day details** for that day and measure.
- **Day details** (0.3): the days to pick from (name, icon, high/low); chips for the measures
  the day has hourly (temperature, feels like, precipitation as chance of rain, UV index, wind,
  humidity, visibility, pressure; at least half the day's hours, so BOM days show no pressure);
  the day at a glance (high/low and condition, strongest wind and gusts, highest UV and when,
  highest chance of rain and the expected total, average humidity or pressure and their range);
  and a chart of the day's hours: a line (bars for rain chance and UV) with values every three
  hours, conditions above temperature, wind arrows under wind, and a line at the current hour on
  today. Tap or drag on the chart to read any hour. TalkBack reads the values every three hours.
  Short notes explain UV, feels like, humidity and rain chance.
- **Places**: a list with each place's current temperature and condition; search field to add;
  each row's menu moves it up or down, or deletes it.
- **Settings** (shared Tessera settings screen plus): units for temperature (°C/°F), wind
  (km/h, m/s, mph, knots) and precipitation (mm, in), defaulting from the locale; use current
  location on/off.

## Notifications and widget (0.4)

- **Settings → Notifications**, all off by default: a morning forecast at 7:00 (condition, high
  and low, chance of rain, and BOM's text for today), rain alerts (the first hour in the next two
  with a 60% or higher chance of rain, when it isn't raining already; once per hour; it gives the
  time, "at about 1 PM", which stays right however late it's read), and severe
  weather warnings (each new major BOM warning once, Australian places only). Turning one on asks
  for the notification permission on Android 13+.
- They're for the current location (its last fix: the app has no background location
  permission) or else the first saved place.
- **Background work** (WorkManager), only while something needs it: a check every 30 minutes
  with a network connection while rain or warning alerts are on or a widget is placed, and a
  one-off job at the next 7:00 for the morning forecast that schedules the next one. Each run
  refreshes the cache the app reads.
- **Forecast widget (Glance, 4×2, resizable):** the place, the temperature now, the condition
  icon and high/low; from 250dp wide, the next five hours; from 240dp tall, as many days as fit
  (up to 8). It reads the cache, so it shows what the app or the background check fetched last;
  the app redraws it after every fetch. Tapping it opens the app.
- **Date & weather widget (0.7, 4×1):** today's date in large type (sized to fit), and under it
  the condition icon, temperature now, condition and high/low, like the At a Glance line. The
  date opens the calendar app (the default for CATEGORY_APP_CALENDAR, else Weather); the weather
  opens Weather. Redraws at midnight (an RTC alarm, not a wake-up) and on time, time zone and
  locale changes. By default it has no background and the dark theme's light text.
- **Widget settings (0.7):** each widget has its own, shown when it's placed and from the
  launcher's reconfigure: place (the app's main place, the current location, or any saved
  place; the background check also fetches places only a widget shows), what to show (high/low,
  place name; hours and days for the forecast widget; conditions and a long or short date for
  the date widget), background (solid, tinted, transparent) and opacity, theme (follow app, light,
  dark). The shared page with a live preview (docs/decisions.md, 2026-12-31).
- **Fixes (0.7):** warnings and air quality load even when the cached forecast is fresh (they
  showed only after a refresh before). For BOM places, visibility and pressure come from
  Open-Meteo for the same hours (BOM has neither). Pollen data (Open-Meteo, from CAMS Europe)
  covers Europe only, so the pollen tile shows only there.
- Channels: "Morning forecast" (low), "Rain alerts" (default), "Severe weather warnings" (high).

## Behaviour

- A forecast is cached per place (JSON in app storage). Opening the app shows the cache at once
  and refreshes it if it's more than 15 minutes old.
- Offline or failing: the cached forecast with "Updated 3 h ago", and a snackbar with Retry.
- Night: condition icons switch to night variants after sunset (`is_day`).
- Conditions come from WMO weather codes: clear, mostly clear, partly cloudy, overcast, fog,
  drizzle, rain (light, moderate, heavy), freezing rain, snow, showers, snow showers,
  thunderstorm, thunderstorm with hail.

## Engine (pure Kotlin, unit tested)

- WMO code → condition (and day/night icon), condition words.
- Open-Meteo JSON → `Forecast` (current, hourly from now, daily).
- Unit conversions and rounding; UV bands; wind direction to compass point.
- The 10-day range bar: each day's low/high as fractions of the period's span.
- Staleness ("Updated n min ago", when to refresh).
- Place search results and the saved places list.

## Accessibility

- The hero reads as one sentence: "Melbourne, 18 degrees, partly cloudy, high 24, low 13".
- Hour chips and day rows read their time, condition and temperatures.
- Icons that carry meaning have descriptions; the range bar is decorative (its numbers are
  read).
- Font scaling up to 200%: chips and tiles grow; the hero wraps.

## Permissions

| Permission | Why |
|------------|-----|
| `INTERNET` | The forecast and place search (Open-Meteo). |
| `ACCESS_COARSE_LOCATION` | Optional: the forecast for where you are. Asked only when you turn it on. |
| `POST_NOTIFICATIONS` | Optional: the morning forecast, rain alerts and warnings. Asked when one is turned on. |

## Out of scope for v0.1

- Radar maps: Open-Meteo has none; the free radar tile services need a separate basemap
  provider; and BOM's radar loops are images listed only on its web pages, so the app would
  have to scrape them. Revisit if BOM's app API exposes radar.
- Wear OS.

## First run

See [setup.md](setup.md) for what weather asks for the first time it opens.
