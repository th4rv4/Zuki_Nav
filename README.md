<div align="center">
  <img src="docs/readme/icon.png" alt="Zuki Nav app icon" width="96">
  <h1>Zuki Nav</h1>
  <p><strong>Google Maps turn-by-turn on your Suzuki's dash.</strong></p>
  <p>For bikes and scooters with Suzuki Ride Connect. Free, open source, no account, no ads, and about 3 MB.</p>

  <p>
    <a href="https://github.com/th4rv4/Zuki_Nav/releases/latest"><img src="https://img.shields.io/github/v/release/th4rv4/Zuki_Nav?style=flat-square&color=2D6BFF" alt="Latest release"></a>
    <a href="https://github.com/th4rv4/Zuki_Nav/releases"><img src="https://img.shields.io/github/downloads/th4rv4/Zuki_Nav/total?style=flat-square&color=2D6BFF" alt="Downloads"></a>
    <img src="https://img.shields.io/badge/Android-10%20and%20up-333?style=flat-square&logo=android&logoColor=white" alt="Android 10 and up">
    <a href="LICENSE"><img src="https://img.shields.io/github/license/th4rv4/Zuki_Nav?style=flat-square&color=333" alt="License: MIT"></a>
    <a href="https://th4rv4.github.io/Zuki_Nav/#support"><img src="https://img.shields.io/badge/UPI-support-FF4F8B?style=flat-square" alt="Support with UPI"></a>
  </p>

  <p>
    <a href="https://th4rv4.github.io/Zuki_Nav/">Website</a> ·
    <a href="https://github.com/th4rv4/Zuki_Nav/releases/latest">Download</a> ·
    <a href="#features">Features</a> ·
    <a href="#installation">Installation</a> ·
    <a href="#supported-models">Supported models</a> ·
    <a href="#how-to">How to</a> ·
    <a href="#for-developers">For developers</a> ·
    <a href="https://github.com/th4rv4/Zuki_Nav/issues">Issues</a>
  </p>
</div>

<p align="center">
  <img src="docs/readme/hero.webp" alt="Five Zuki Nav screens: fuel range, a trip coloured by speed, the live Ride tab with the next turn, lean and g-force, and the list of trips" width="100%">
</p>

## Why Zuki Nav

Suzuki Ride Connect only shows directions on the dash when you navigate inside
its own app. Zuki Nav reads the directions Google Maps already shows on your
phone and sends them to the same dash, so you keep your saved places, live
traffic and routes. Then it grew into a diary for your rides.

| | Zuki Nav | Suzuki Ride Connect |
| --- | --- | --- |
| Directions from | **Google Maps** | Mappls |
| Starting a route | Any way you open Google Maps | In Suzuki's app |
| Source code | **Open, MIT** | Closed |
| Price | Free | Free |

<sub>Zuki Nav is unofficial and not affiliated with Suzuki. Use it at your own risk, and don't fiddle with your phone while riding.</sub>

## Table of contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Supported models](#supported-models)
- [Installation](#installation)
- [How to](#how-to)
- [How the app behaves](#how-the-app-behaves)
- [Year Recap](#year-recap)
- [Lean & G-Force](#lean--g-force-beta)
- [Troubleshooting](#troubleshooting)
- [Privacy](#privacy)
- [For developers](#for-developers)
- [Contributing](#contributing)
- [Support The Developer](#support-the-developer)
- [License](#license)

## Features

**On the dash**
- **Google Maps turn-by-turn:** the turn arrow, distance to the turn, arrival time and distance left. Reroutes show **RE-ROUTING**, and arriving shows **DESTINATION REACHED**.
- **Calls and messages:** see who's calling or messaging, on the phone or WhatsApp, by the name you saved. Bank, OTP and promo texts stay off the dash if you want.
- **Reject Unknown Callers:** declines numbers that aren't in your contacts, while riding or always. A second call within 5 minutes can still ring through.
- **Auto-Reply:** answers WhatsApp chats with your own message while you ride. Group chats are skipped.
- **Engine alerts:** **WARMED UP** at your warm-up temperature and **ENGINE HOT** at your limit.
- **Your greeting:** the dash says hello by name when you switch on, with an optional spinning compass.
- **Speed Alert:** sets the dash's own speed warning.

**Your rides**
- **Live Ride tab:** a copy of your dash on the phone: next turn, speed, fuel, engine temperature, ODO and both trip meters.
- **Every ride saved:** distance from the bike's own trip meter, time, speeds and stops. A chai break doesn't cut a ride in two.
- **Route maps:** the ride drawn by speed, engine temperature or lean, with each stop marked. They work offline.
- **Share Image:** any ride as a route poster, on a transparent, dark or light background.
- **Month Recap and [Year Recap](#year-recap):** your month on one card, and your year as story slides.
- **Parked Spot:** where you left the bike, with walking directions back.

**Your bike**
- **Fuel range that learns:** works out how far each fuel bar really takes you, so the range gets better with every tank. Mileage and cost per km come from full-tank refills.
- **Thermals:** engine temperature live, and each ride's peak. Swipe the chart for older rides.
- **[Lean & G-Force](#lean--g-force-beta) (Beta):** lean angle, cornering, hard braking and acceleration, from the phone in your pocket.
- **Service reminders:** chain, service and your own, counted from the ODO, with your papers and their expiry dates.

**The app**
- **Wake On Ignition:** Android wakes the app when you switch on, so nothing runs while the bike is parked (Android 12 and newer).
- **Themes:** Light, Dark and true-black AMOLED, eight accents or your wallpaper's colours.
- **Widget:** range left, fuel bars and ODO on your home screen.
- **Backup & Restore:** one zip with everything, after every ride if you like.
- **Updates from inside the app:** checks GitHub for a new release and installs it when you say so.

## Screenshots

<p align="center">
  <img src="docs/readme/features.webp" alt="A message on a real Gixxer SF 250 dash, a Year Recap slide, a ride shared over a photo, service reminders, call settings, message settings, and themes and accents" width="100%">
</p>

<details>
<summary><b>More screens</b></summary>

Real screens from a phone connected to a Gixxer SF 250. The bike's numbers come from its own dash.

<table>
  <tr>
    <td align="center" valign="top"><img src="docs/screens/ride.webp" width="190" alt="Ride"><br><sub><b>Ride</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/trip.webp" width="190" alt="A Trip"><br><sub><b>A Trip</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/fuel.webp" width="190" alt="Fuel"><br><sub><b>Fuel</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/thermals.webp" width="190" alt="Thermals"><br><sub><b>Thermals</b></sub></td>
  </tr>
  <tr>
    <td align="center" valign="top"><img src="docs/screens/share.webp" width="190" alt="Share Image"><br><sub><b>Share Image</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/service.webp" width="190" alt="Service"><br><sub><b>Service</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/messages.webp" width="190" alt="Messages"><br><sub><b>Messages</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/backup.webp" width="190" alt="Backup"><br><sub><b>Backup</b></sub></td>
  </tr>
</table>

</details>

## Supported models

Every bike and scooter that works with Suzuki Ride Connect in India:

| Model | Type | Name code | Family |
|---|---|---|---|
| Gixxer / Gixxer SF | Motorcycle | `BM11` | B |
| Gixxer 250 / SF 250 / FFV | Motorcycle | `BM21`, `BM22` | B |
| V-Strom SX | Motorcycle | `BM01` | B |
| Access 125 | Scooter | `AS01`, `AS02` | A |
| Access | Scooter | `AS21`, `BS4x` | A / B |
| Access TFT Edition | Scooter | `CS0x` | C |
| e-ACCESS | Scooter | `CEx` | C |
| Burgman Street | Scooter | `AS11`, `AS12`, `BS11`, `BS12`, `BS51` | A / B |
| Burgman Street EX | Scooter | `BS31`, `BS32` | B |
| Burgman Street TFT Edition | Scooter | `CS1x` | C |
| Avenis | Scooter | `BS21`, `BS22` | B |

The author rides a Gixxer SF 250, and that's the only bike it has been fully
tested on. If you try another model, please [say how it went](https://github.com/th4rv4/Zuki_Nav/issues).
Bikes sold outside India use other connectivity systems and aren't supported.

<details>
<summary><b>What the name code and family mean</b></summary>

The model is detected from the dash's Bluetooth name (`S` + family letter +
model code, e.g. `SBM21…`). An unknown code still works: the family letter
picks the checksum and layout.

What changes between models, all taken from the Suzuki app:

- **Family A** uses a different checksum and a status frame without weather.
- **Family C** (TFT) shows the ETA without a leading zero and gets no status
  frame (the Suzuki app's own status frame for them is broken).
- **Access-type** clusters (Access, e-ACCESS, TFT editions, Burgman `BS51`)
  use other icon IDs for a left off-ramp and the first exit of a
  counter-clockwise roundabout.

Frame bytes are checked against the Suzuki app's own code for every model.

</details>

## Installation

1. Download the APK from the [latest release](https://github.com/th4rv4/Zuki_Nav/releases/latest) and install it. If your phone asks, allow installs from your browser.
2. Open Zuki Nav and follow the setup screen:
   - **Nearby Devices** and **Notification Access** let it reach the dash and read Google Maps, calls and messages.
   - **Contacts** (optional) shows callers by the name you saved them under.
   - **Remove Suzuki Ride Connect.** The dash talks to one app at a time.
3. Switch the ignition on, pick your bike and tap **Finish Setup**.
4. Start a route in Google Maps and ride.

Set Google Maps to English, as that's the only language Zuki Nav reads.

<details>
<summary><b>Updating</b></summary>

Open **Settings › Updates**, tap **Check For Updates**, then **Download And Install**, and confirm when Android asks. It never installs by itself.

You can also install a new APK straight over the old one. **Don't uninstall first:** that deletes your rides and settings. Only versions before v1.6.0 need one uninstall, because the signing key changed. Save a backup before you do.

</details>

## How to

| To… | Do this |
| --- | --- |
| **Navigate** | Start a route in Google Maps, any way you like. The dash follows by itself. |
| **Save battery while parked** | **Settings**, turn on **Wake On Ignition**. |
| **Draw your routes** | **Trips › Trip Settings**, turn on **Record Route**. Allow location **all the time**, as the phone is in your pocket when a ride ends. |
| **Measure lean and g-force** | **Bike › Motion**, turn on **Lean & G-Force**. |
| **Share a ride** | Open the trip and tap **Share Image**. Pick the background, line and stats, then **Share** or **Save**. |
| **Join two rides** | Open the first one and tap **Merge With Next Ride**. |
| **End a ride early** | Tap **End Ride** on the Current Ride card once the bike is off. There's an **Undo**. |
| **See an older ride's heat or lean** | On **Thermals** or **Motion**, swipe the ride chart and tap a bar. |
| **Get mileage and cost** | Fill in litres and amount on two full-tank refills. |
| **Show missed calls from while you were parked** | **Settings › Calls › Missed While Parked**: Never, 30 Min, 1 Hr or Always. |
| **Keep your rides safe** | **Settings › Backup & Restore**, pick a folder and turn on the backup after every ride. |
| **Try the dash without riding** | **Settings › Troubleshooting › Dash Test**. |

## How the app behaves

You don't need to do anything for any of this. It's here so nothing surprises
you.

### When a ride ends

- A ride goes on while the bike is switched on, even standing still.
- Switch off for under 10 minutes and it's still the same ride. The break
  shows as a stop.
- With a Google Maps route open, a ride waits up to 2 hours, so a long lunch
  on a trip stays one ride. Reaching your destination or closing the route
  brings back the 10 minutes.
- A stop is 2 minutes or more switched off, or 5 minutes or more standing
  still (a long jam). Red lights count as plain stationary time.
- While the bike is off, the Current Ride card shows when the ride will end
  by itself, and an **End Ride** button (with Undo) if you're done early.

### Connecting to the dash

- Switch the ignition on and the app finds the dash by itself, greets you and
  starts sending. Each connection try gives up after 20 seconds and tries
  again, a little later each time (2, 4, 8, then every 15 seconds).
- If the dash goes quiet for 20 seconds while connected, the app drops the
  link and reconnects.
- Only one app can talk to the dash at a time. If the dash shows nothing,
  check that Suzuki Ride Connect isn't installed and the bike isn't paired in
  your phone's Bluetooth settings.

### When you park

- **First 5 minutes:** the app keeps trying to reconnect, so a quick stop for
  chai, fuel or a photo picks up where it left off.
- **After 5 minutes:** it goes easy on the battery.
  - With **Wake On Ignition** on (Settings, Android 12 and newer), the app
    stops itself completely and Android wakes it when you switch the bike on.
    Nothing runs while you're parked.
  - Without it, the app waits quietly and checks for the bike about every
    2 minutes. After an hour it only waits for Android to see the bike.
- While a Google Maps route is open the app stays awake, because the
  notification still shows you the way.

### Dash drops out, or you switched off?

The dash looks the same to the app in both cases, so it goes by whether the
bike was moving:

- **It was moving** (10 km/h or more): the dash dropped out. Your
  ride carries on and the trip stays in one piece. The app retries every
  2 seconds for the first minute, then as usual. If the dash isn't back
  within 5 minutes, it counts as the bike switched off where it dropped.
- **It was standing still or rolling to a stop:** the app waits up to a minute
  and watches your phone's location. If you ride on, it was a dropout after
  all. If you haven't ridden off, the bike is off: your parked
  spot is saved and alerts wait for the next ride. The ride itself follows
  the rules in [When a ride ends](#when-a-ride-ends), so switching on again soon
  carries on the same ride.

### Alerts while parked

Calls and messages that arrive while the bike is off can't reach the dash.
They stay on your phone as usual. **Missed While Parked** (Settings, Calls)
sets whether missed calls and unread messages from while you were parked show
on the dash at the next ride: Never, 30 Min, 1 Hr or Always.

### Arriving and rerouting

- When Google Maps says you've arrived, the dash shows **DESTINATION REACHED**
  for about 7 seconds, then goes back to the normal screen.
- While Google Maps recalculates after a missed turn, the dash shows
  **RE-ROUTING** instead of an old, wrong arrow.

### Fuel and range

- The bike only tells the app how many of the 6 fuel bars are lit. The app
  learns how many km each bar lasts while it's connected, so **Range Left**
  improves with every tank. A **"--"** on the Fuel screen is still the
  estimate from your tank size.
- The first bar, the one with the **E**, is the last bar. When it starts
  **blinking** on the dash, you're on **reserve**. The app keeps that apart:
  its own **R** piece lights up on the Ride tab and the Fuel screen, with the
  km the reserve should last.
- Refuels are noticed on their own when the bars jump back up, and you can
  add one by hand. Average, Last Tank and Cost per km need two full refills
  to measure a whole tank between them.

## Year Recap

Your year as story slides, on the Trips tab from 25 December to 15 January.

<table>
  <tr>
    <td align="center" valign="top"><img src="docs/screens/recap-year.webp" width="190" alt="Total km, rides and riding time, with the biggest ride drawn above"><br><sub><b>Your Year</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/recap-month.webp" width="190" alt="The best month as a bar chart, the day and time ridden most, and the longest streak"><br><sub><b>Best Month</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/recap-bike.webp" width="190" alt="Max lean, and the hardest corner, brake and launch"><br><sub><b>You And The Bike</b></sub></td>
    <td align="center" valign="top"><img src="docs/screens/recap-summary.webp" width="190" alt="The whole year on one card"><br><sub><b>My 2026</b></sub></td>
  </tr>
</table>

It starts with your total km and goes deeper: how you rode, your biggest ride,
your routes as doodles, engine and fuel, lean and g-force. Only what you
recorded gets a slide. **Share** or **Save** any of them, or **Share All**.
Top speed stays off unless you add it.

## Lean & G-Force (Beta)

Turn it on in **Bike › Motion**. The phone can be in your pocket, in a bag or on
a mount. After each ride you get the most you leaned to each side, the
cornering g-force, and the hardest braking and acceleration, with the speeds
and how long it took. With **Record Route** on too, they show on the trip's map.

<p align="center"><img src="docs/screens/how-motion-works.webp" width="420" alt="How Zuki Nav measures your ride: the phone, GPS and the bike's dash feed two questions. Lean is the average of what your speed and turning need and the sideways push the phone felt. A hard brake or launch needs both a hard push and a real speed change. Potholes, GPS jumps and leg movements are ignored."></p>

It needs location allowed all the time, and keeps the phone awake while the
bike is on. It's still being fine-tuned and has only been tested on the
author's phone and bike, so take the numbers as a guide.

## Troubleshooting

- **The dash shows nothing.** Make sure Suzuki Ride Connect is uninstalled and
  the bike isn't paired in your phone's Bluetooth settings.
- **My ride got split in two.** A ride ends after the bike has been off for
  10 minutes (up to 2 hours with a Maps route open). See [When a ride ends](#when-a-ride-ends).
- **Missed calls didn't show on the dash.** Check **Missed While Parked** in
  Settings, Calls.
- **Range shows "--" or "estimate".** The app is still learning. It gets
  better with every tank, and a full-to-full pair of refills unlocks Average
  and Cost.
- **Anything else.** Settings, Troubleshooting has **Dash Test** (try every
  turn icon on your dash), a view of what's being sent, and the log to share
  when you report a problem.

## Privacy

Everything stays on your phone. The app goes online only to check for updates
and to look up place names for your trips. Backups go to the folder you choose.
Names and places are kept out of the log you share when you report a problem.

## For developers

Zuki Nav reads the guidance notification Google Maps already shows and sends
it to the cluster over Bluetooth LE, using the cluster's own protocol. Every
frame is described in [docs/PROTOCOL.md](docs/PROTOCOL.md).

<details>
<summary><b>Build from source</b></summary>

GitHub Actions (`.github/workflows/build.yml`) builds when a version tag
is pushed, or when started by hand (Actions → Build → Run workflow). Plain
commits don't trigger it. Unit tests run and the APK is attached to the run
as an artifact.

Releases are signed with a private release key kept in the repo's Actions
secrets: `RELEASE_KEYSTORE_BASE64` (the `.jks` file, base64), `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`. Without them the workflow
falls back to the debug APK, which Google Play Protect flags as harmful
because its key is public. Moving from a debug-signed build to the release
key needs one uninstall and reinstall, as Android only updates an app
signed with the same key.

A tag push also publishes a GitHub Release named after the tag, with the
APK attached and every commit since the previous `v*` tag listed in the
notes. The app's version name is taken from the tag (`v0.2.0` → `0.2.0`).

```
git tag v0.2.0
git push origin v0.2.0
```

To build locally:

```
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds are signed with `app/debug.keystore` (password `android`), which
is checked in so that every build, local or CI, can update the previous one.
It is a public key: anyone can sign an APK with it, so only install builds
from this repo's releases.

Needs JDK 17+ and an Android SDK with platform 36 (`local.properties` → `sdk.dir`).
For a signed release, add `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` to `local.properties` (or set
them as environment variables) and run `./gradlew assembleRelease`.

</details>

<details>
<summary><b>How the turn arrow is chosen</b></summary>

1. **The Maps arrow itself.** Google Maps ships its arrows as named drawables
   (`maneuver_turn_sharp_left`, `maneuver_roundabout_enter_and_exit_cw_slight_right`, …).
   On first use the app renders those from the installed Maps app and
   fingerprints their shapes. Each notification arrow is matched to the
   nearest one. No Google artwork is bundled.
2. **The instruction text**, if Maps spells the maneuver out ("Sharp right",
   "take the 2nd exit"). English only.
3. **The previous arrow**, if neither gives an answer.

</details>

<details>
<summary><b>Turn icons</b></summary>

Run **Dash Test → Cycle All** once to check every icon on your dash.
Icons 1 to 46 have all been checked on a Gixxer SF 250. Icons 47 to 64
depend on the traffic side and the model: on a Gixxer SF 250, icon 46 is a
"!" and 47 to 64 are blank. The app sends the icon the Traffic Side setting
asks for either way.

</details>

<details>
<summary><b>Code layout</b></summary>

```
protocol/   frame builder, checksum, distance format, icon table, model table (pure Kotlin)
nav/        Maps notification parsing, arrow fingerprinting, listener
ble/        GATT client
service/    foreground service, boot receiver
trips/      ride and stop rules, route recording, trip storage
alerts/     calls, messages, Reject Unknown Callers, Auto-Reply
fuel/       refills, mileage and range
thermal/    engine temperature and its alerts
maint/      service reminders
papers/     PUC, insurance and licence with expiry reminders
backup/     Backup & Restore
update/     in-app updates from GitHub releases
widget/     home screen widget
ui/         screens (Ride, Trips, Dash Test, Settings, Setup), themes and shared components
```

</details>

## Contributing

Found a bug or have an idea? [Open an issue](https://github.com/th4rv4/Zuki_Nav/issues), with the log from
**Settings › Troubleshooting › Share Log** if something went wrong. Reports from
other models help the most, especially results from **Dash Test › Cycle All**.

## Support The Developer

Zuki Nav is free and open source, built in spare time on real rides. If it
made your trips better, you can support its development with a UPI tip:

**UPI ID: `atharvaagnihotri@upi`**

Paste it into GPay, PhonePe, Paytm or any UPI app, or use **Pay With UPI**
on the [website](https://th4rv4.github.io/Zuki_Nav/#support) or in the
app (Settings > About & Support) from your phone. Stars, bug reports and test results from other models help just as
much.

## Acknowledgements

The way Maps' arrows and notification layouts are read follows
[KTM-Nav-GEN3](https://github.com/Pavanayi1/KTM-Nav-GEN3) (MIT).

## License

[MIT](LICENSE)
