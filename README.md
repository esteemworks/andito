<p align="center">
  <img src="art/andito-banner-1920.png" alt="Andito Launcher: a hallway of paper arches at night, the evening at its end" width="100%">
</p>

# Andito Launcher

A calm home screen for Android TV and Google TV: your apps in your order, what you were watching, rows from your
apps, and pictures drawn in code that follow the time of day. No account, no telemetry, no ads. Made with AI.

| Get it | How |
| --- | --- |
| EsteemWorks, the family's app manager | Install [EsteemWorks for Android TV](https://github.com/esteemworks/app-manager/releases/latest) once; it installs Andito and keeps it up to date |
| The APK | `Andito-<version>.apk` from the [releases](../../releases/latest), with `SHA256SUMS.txt` |

Andito is an EsteemWorks app. The name is Italian for the hallway of a house, the way in.

**Status:** `0.20.0`, in daily use on a TCL Google TV (Android 12, 32 bit, 1.8 GB of memory), tried on a Grundig
Android TV (Android 11) and a Chromecast with Google TV (Android 14). Needs Android 9 or later.

## What it does

| Part | What it is |
| --- | --- |
| Favorites | your apps in your order. Hold OK on one for its menu; "Arrange favorites" is a mode: OK picks up, arrows carry, OK puts down |
| Continue watching | what apps report as begun, without what is watched to the end, at most two per app. Hold OK on an entry to hide it, or everything from its app |
| Rows from your apps | what each app offers for a home screen, in the order of the favorites, each ending in a tile that opens the app. Hold OK on an entry to hide its row. Settings decide which rows of which app show |
| Now playing | what plays, from any app with a media session, in a piece of glass right of the bar: cover, title, artist, app and how far the piece has come. With the focus in it, Previous, Play or Pause and Next come out; OK opens the app. Music an app plays on another device (Spotify on a phone or speaker) shows with "on another device"; such an app tells no pause, so it stays until the piece would be over. Not there when nothing plays. Needs notification access once |
| All apps | every app with a TV start, favorites marked with a star |
| Inputs | HDMI and the other inputs of the TV, as a menu |
| Clock | time and date in one of fourteen forms: stacked, in a line, small in a chip of glass, and eleven drawn by hand (`Clocks.kt`), from glass figures (Lens) to an arc of the day (Sun path) |
| Background | pictures drawn in code (Bloom, Flow, Dunes, Glow, Plain, Peaks, Tide, Cumulus, Canopy, Woods, Koi, Skyline, Orbit, Contour, Deco, Lisboa) that take the colors of the time of day, or your own pictures from a folder. With "Moving picture" on they move a little, and the glass with them |
| Settings | home screen on or off, color mode and when light and dark begin, seventeen color worlds, accent, picture, glass, rows, the TV's own settings |
| About | version, updates, the family's app manager, what the app needs from the TV, privacy and licenses |

At rest the shelf stands low and shows the favorites alone, the picture has the screen. Going down a row brings the
shelf up to its full height. Back, or Home, leads to the first favorite and lets the shelf down again, and from there
Back leads to the TV's screen saver.

## Install

| Way | How |
| --- | --- |
| EsteemWorks, the family's app manager | Install [it](https://github.com/esteemworks/app-manager/releases/latest) once; it lists Andito under "Available", installs it and keeps it up to date |
| The APK | Download `Andito-<version>.apk` from the [releases](../../releases/latest) and install it from a USB stick, a phone (for example with a file sharing app) or with `adb install` |

Every release carries `SHA256SUMS.txt`. The APK is signed with Andito's own key; its certificate's SHA-256 is
`6a1b667b4ec059291f323f4595b5378cd0b202be12fe603db4c198c880e29794`.

## Set up

Everything is done with the remote, from the app's own menus:

1. **Rows from your apps.** On first start Andito asks to read what other apps offer. Declined, Settings, About,
   Setup asks again
2. **Home screen.** Then it asks whether to be the home screen. That needs Andito's accessibility service, which only
   you can switch on: "Set up" opens the TV's accessibility settings, and once Andito is switched on there, it comes
   back by itself. TVs without a direct way to that page get the steps as a menu
3. **Own pictures** (optional). Andito asks for read access to pictures when "My pictures" is chosen as the background

"Use as home screen" in Settings goes with the service: switched off, the service switches itself off too, and the
TV behaves exactly as before.

**Some TVs block apps from starting by themselves after a restart** (TCL does). Then one step needs ADB, once:

```
adb shell cmd appops set io.github.esteemworks.andito APP_AUTO_START allow
```

Optional, also over ADB: `pm grant io.github.esteemworks.andito android.permission.WRITE_SECURE_SETTINGS` lets "Use as
home screen" switch the service on as well, without the trip to the TV's settings. Everything else works without it.

**Never `am force-stop` the app:** Android then removes the accessibility service from its list, and the app is no
longer the home screen until it is switched on again. Installing an update is fine.

## Updates

| With | Then |
| --- | --- |
| EsteemWorks installed | the manager installs Andito's updates. About shows "Update ready" and opens it |
| Andito alone | Andito updates itself (`UpdateJob`). Every 6 hours with a network it asks GitHub for its newest release; a newer one is checked against its SHA-256 and Andito's signing key and installed without a question while the TV rests: screen off, or the screen saver on. A home screen is almost always in front, so it never installs while the home screen is in use. Android 12 and later allow this; on Android 11 and older, or while Andito may not install apps, the update waits under About ("Update to ...") with the reason, and choosing it installs it as before. Switchable under About, "Update automatically", on by default |

"Get EsteemWorks" under About installs the manager from its own latest release, with the same checks.

While a found update waits, the settings point of the bar carries a small point in the accent, and so does "About
Andito" inside the settings, whose value names the version ("0.24.0 ready"). Andito has no bell, so this is the Kit's
rule for apps without a notification area (`tv/STYLESHEET.md`, "A found update shows where one looks for it").
The point goes as soon as the update is installed.

After its own update Andito schedules the next look again and makes sure the Home key service is still on (Android keeps
it on across an update; where Andito may write the setting, it switches it on again if it was on before). Only the
release build updates itself. A debuggable `.dev` build takes `files/test-update.apk` instead, when it is there, to try
the quiet install on a TV: `adb shell cmd jobscheduler run -f io.github.esteemworks.andito.dev 4101` with the screen off.

## How it becomes the home screen

On many TVs the home screen that came with it always wins the Home button: it is a system app with a higher rank, and
the Home role is not asked. The usual answer is to disable it over ADB. Then nothing leads back from inside the app,
and a fault in the app leaves the TV without a home screen.

So a small accessibility service (`HomeKeyService`) does it the gentle way: when the TV's own home screen comes to the
front, it puts Andito in front of it. It reads no window content and takes no keys. "Use as home screen" in the
settings switches it off at once, and after two starts that did not finish it steps aside by itself.

## Own pictures

Put pictures (jpg, png, webp) into a folder named `Andito`, under `Pictures` on the TV or on a USB stick, there also at
its top. A folder named `TV Home`, from the time before the app had its name, still counts. Choose "My pictures" under
Settings, Background, Picture. They take turns by the clock, or the first one stays. The picture is shaded where the
clock stands, and accent and glass take their color from it.

## Build

Needs JDK 17 and the Android SDK (platform 34, build tools 34).

```
gradlew.bat assembleDebug
```

The app is `app/build/outputs/apk/debug/app-debug.apk`, signed with the development key of the PC it was built on.
Its app id ends in `.dev` (`io.github.esteemworks.andito.dev`), so it installs beside a release build instead of
replacing it.

`gradlew.bat assembleBench` builds the same app id, not debuggable, as a release build runs, for measuring how long the
pictures take (`full size drawn in` in the log). `run-as` does not work with it; it may be profiled with `simpleperf`.

A release build is signed only when `keystore.properties` lies beside `settings.gradle.kts` (never committed):

```
storeFile=<path to andito-release.p12>
storePassword=...
keyAlias=andito
keyPassword=...
```

### Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`
2. Give the version its section in `CHANGELOG.md`, `## <versionName> (<date>)`, with the changes as a list
3. Commit, tag `v<versionName>` and push the tag

The workflow `.github/workflows/andito-release.yml` builds the signed APK, fails if it is signed with another key or
the tag does not match the version, and publishes the APK, `SHA256SUMS.txt` and `esteemworks-app.json` (the family's
catalog file, with the tags `android-tv` and `google-tv`). Started by hand under Actions, it builds the same files as a
test and keeps them for seven days, without a release. The secrets `SIGNING_KEY` (the `.p12` in base64),
`KEY_STORE_PASSWORD`, `KEY_PASSWORD` and `ALIAS` hold the key.
As its last step it starts the family's catalog (`esteemworks/esteemworks.github.io`, `catalog.yml`) with the
organisation's secret `CATALOG_DISPATCH`, so the app manager sees the release within the hour. Without that secret
the step passes and the catalog follows on its own schedule, which GitHub may delay by hours; then start it by hand:
`gh workflow run catalog.yml -R esteemworks/esteemworks.github.io`.

## Choices

- Kotlin with the platform's own views, no libraries: TVs are short of memory.
- All sizes are written for 1920 x 1080 and scaled to the real screen (`S` in `Ui.kt`). The TV draws every app at that size and scales it to its 4K panel.
- The graphics chip pays for every layer the size of the screen. The glass of the fixed panels is painted once into the one background picture; edges that fade are small cuts of that picture, not layers.
- Motion lives in `Motion.kt`: the curve of the EsteemWorks family, times as real milliseconds. The TV's animator scale is taken out again, only zero is obeyed as "no motion".
- The focus keeps its place and the content moves under it, across a row and down the rows. What goes on past the glass fades into its edge.
- Long lists (all apps, the settings) show where one is with a thin track at the right edge of the glass while they move (`ScrollTrack` in `Ui.kt`), after the family's TV stylesheet. The platform's scroll bars stay off.
- Pages that are only text, Privacy and Licenses, scroll in the Kit's reading pane (`io/github/esteemworks/tv/ReadingPane.java`, copied unchanged from EsteemWorks.Kit, `tv/pieces`). Text takes no focus, so the pane holds it while the text is longer than its window: Down scrolls by a step, Up at the top goes back to the head. A change is made in the Kit first and copied again.
- Shadows in the pictures are drawn as a step of their own. Android's shadow layer takes the colors of a shape's gradient and turns the shadow into a glow.
- The focus is a ring outside the tile and a breath of shade on every other tile. The tile itself does not grow: with the ring outside, growing ate the gap to its neighbors.
- A moving picture is a `Scene` (`Scene.kt`): a ground that stands still and a handful of parts drawn once, shown a little turned or shifted thirty times a second. Each scene also draws itself small and blurred; from that the glass of bar and shelf is made for every frame, so the glass moves with the picture, under menus and the settings too. While a key was just pressed the glass waits a moment and the picture moves on; behind another app it holds still.
- Dark tones of a color world are made by `deepen()`: less light, more color, warm hues towards red. Mixed with black, orange turns to bronze.
- Shadows under tiles, panels and sheets come from one small blurred picture per kind, laid out in parts around the shape (`SoftShadow` in `Ui.kt`). Only the rim that can be seen is drawn.
- Depth in the pictures comes from haze and color first, from the scenery second and from mild blur last (`Depth` in `Depth.kt`). All blur is paid once while a picture is drawn, never per frame.
- Every word is set in Bricolage Grotesque (SIL Open Font License, the license lies beside the font in `assets/fonts`), with the optical size that fits its size.

## Look at the pictures off the TV

```
adb shell am start -n io.github.esteemworks.andito.dev/io.github.esteemworks.andito.HomeActivity --es sheet all
adb exec-out run-as io.github.esteemworks.andito.dev cat files/sheets/bloom.png > bloom.png
```

Writes every picture in the four lights of the day on one sheet (`bloom.png`), and once at full size in the light of
the hour (`bloom-full.png`). The log tells how long the full size took to draw, and for the light hours how well the
clock reads on each picture (`clock contrast`, at least 4.5 to 1). `run-as` works with debug builds only, which carry
the app id ending in `.dev`.

## From TV Home

Builds before 0.20.0 were called TV Home and had the app id `local.tvhome`. Andito installs beside it and does not
take over its favorites or settings by itself. Switch TV Home's accessibility service off, uninstall it, then set up
Andito as above. The family's app manager knows Andito replaces `local.tvhome` and offers the same.

## Banner and icon

Drawn in code: `art/make-svg.py` writes the SVG sources, `art/render.py` renders them with headless Chrome into the
app's `mipmap-nodpi` and the banner of the family's catalog (`art/banner-320x180.png`). `art/drafts` keeps the three
directions that were weighed.

## License and notices

MIT, see [LICENSE](LICENSE). Privacy: [PRIVACY.md](PRIVACY.md). Security: [SECURITY.md](SECURITY.md). What comes from
others: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). Changes: [CHANGELOG.md](CHANGELOG.md). What comes next: [ROADMAP.md](ROADMAP.md).

<p align="center"><sub>An app of</sub><br>
  <a href="https://esteemworks.github.io/"><picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://esteemworks.github.io/assets/img/esteemworks-wordmark-ember-dark.svg">
    <img src="https://esteemworks.github.io/assets/img/esteemworks-wordmark-ember-light.svg" alt="EsteemWorks" height="28">
  </picture></a>
</p>
