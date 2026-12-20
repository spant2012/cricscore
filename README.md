# ANKA - Cricket Scorer App

ANKA (अङ्क, Nepali for "score") is an offline cricket scorer for your phone. The umpire or scorer taps runs, extras and wickets on a large keypad, and the app keeps the live scoreboard, full scorecard and ball-by-ball log. It works without internet once opened, and your matches are saved on the phone.

**Open it:** https://spant2012.github.io/cricscore/

## Features

- Big keypad for runs, extras, wickets and undo
- Fix anything: edit, insert or delete any ball, and add, edit or delete matches, tournaments, fixtures and teams, with undo
- Overthrows (also on run outs), penalty runs, and a 5+ key for bonus or custom runs
- Live scoreboard, full scorecard and ball-by-ball log
- Charts tab with partnerships, phases and batting and bowling breakdowns, and a big-screen scoreboard view
- A4 PDF scorecard, result poster image and a text summary to share
- Tall 9:16 poster for WhatsApp or Facebook status
- Over-by-over updates to share
- Points table, plus a Stats tab with career stats and player profiles across all matches or one tournament
- Tournament awards and a champion poster
- Saved squads and player of the match
- Rename players any time, even mid-match (handy when squads start as "Player 1", "Player 2")
- Impact players, IPL style, always in More, with substitutes set up mid-match
- Bench players, team manager and coach for each squad
- Fixtures maker with group tables, quarter-finals, semis and final, match times and venue
- Import a tournament's fixture list from a CSV file (a blank template is in the app)
- Ball-by-ball CSV export
- Send a match, tournament or full backup to another phone as a file, or by QR code with no internet
- Rain rule: shorten an innings and set a revised target by run rate (not DLS)
- English and नेपाली (Nepali) switch
- Vibration, sound effects and celebration effects (each can be turned off)
- Smooth motion: the score counts up, and wickets, fours and sixes flash
- Swipe left on the keypad to undo, swipe up for extras
- Optional shot map on an oval or a box-cricket ground, for the team or each batter
- Team colours and initials badges
- Quick start: a new match from fixtures or "Same teams again" in 3 taps
- Dark glass look in Balmiki blue and orange, with a light theme switch for bright sun
- Fifty and hundred alerts, plus spoken calls

## Use it on an Android phone

1. Open https://spant2012.github.io/cricscore/ in Chrome.
2. Tap the **⋮** menu, then **Add to Home screen** (or **Install app**).
   ANKA also offers an install pop-up on its own after a moment.
3. Open ANKA from the home screen icon. After the first visit it works fully offline, even with no signal at the ground.

You can also download `index.html` and open it straight from the phone's files.

## Live stream graphics (OBS)

The **Broadcast** tab turns ANKA into a control room for a live stream:

- Add `index.html#overlay` as a Browser source in OBS (1920 × 1080). It shows a scorebug, full-screen cards, name captions, a ticker, holding screens, Out / Not out / Review banners and a logo wipe over your camera.
- Preview a graphic on the phone, then **Take** it to air. A running order and a red **Hide everything** button are on the same screen.
- Themes (Night, Daylight, Neon, Classic), scorebug at the top or bottom, your own logo, optional sound and a stream delay.
- `index.html#control` is a big-button control page for a laptop or an OBS dock, and `index.html#commentary` gives commentators live stats and talking points.
- Viewer graphics: fan polls with live vote bars, shout-outs from the live chat, a Scan to follow QR code, a like and share prompt and did-you-know facts. Confetti and sparks mark sixes, fours, wickets and fifties.
- The phone links to the OBS laptop and the other screens over the same Wi-Fi with a QR code. Nothing goes over the internet.

## Files

- `index.html` — the whole app in one file
- `manifest.webmanifest`, `sw.js`, `icon-192.png`, `icon-512.png` — let the app install and work offline

---

Developed by [Rabbit Solutions](https://rabbitsolutions.com.np)
