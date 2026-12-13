# Changelog

What changed for the user, newest first. The release workflow takes the section of a version as the notes of its
release and of its `esteemworks-app.json`. Versions before 0.15.0 were tried on one TV only and are not listed.

## 0.24.1 (2026-12-13)

- The glass of the clock no longer flashes bright for a moment while you move through a menu over a moving picture (seen with Shapes on Glow). The glass of each moment is now finished aside and taken over in one step

## 0.24.0 (2026-12-10)

- A found update shows with a small point in the accent on the settings in the bar, and on "About Andito" inside, which names the version ("0.24.0 ready"). The point goes as soon as the update is installed

## 0.23.2 (2026-12-09)

- Now playing shows music that Spotify plays on another device, a phone or a speaker, with "on another device" under the title. Such an app tells only the piece, not whether it is paused, so the chip stays until the piece would be over and goes by itself when no next one follows
- Kit piece ReadingPane version 2: links in a text can be chosen one by one. Andito's texts have none, nothing changes to see

## 0.23.1 (2026-12-08)

- Privacy and Licenses can be read to their end with the remote: Down scrolls the text step by step, Up at its top goes back to the head. Kit piece ReadingPane version 1
- The privacy notice names the look for updates as it is since 0.23.0: every 6 hours, while Update automatically is on

## 0.23.0 (2026-12-07)

- Andito keeps itself up to date: every 6 hours it looks for a new version on GitHub, checks it as before, and installs it while the TV rests, with the screen off or the screen saver on, never while you use the home screen. No question on Android 12 and later. Where the TV insists on asking, the update waits under About with the reason. "Update automatically" under About switches it off. With the EsteemWorks app manager on the TV, the manager installs Andito's updates as before
- The list of all apps fades into its glass under the head as well, as the settings do, instead of ending at a hard edge while it scrolls
- The small music mark on a favorite keeps its beat on TVs whose animations run at another speed

## 0.22.0 (2026-12-06)

- All sixteen pictures have depth, as chosen on the canvas ("paper with depth"): the same paper scenes, now with near, middle and far. Far planes take on the air of the hour and grow lighter and simpler, the farthest are a little soft, near ones stay sharp. The sun, the moon and their rings are as soft as what stands in front of them, so nothing sharp sits behind something blurred
- The scenes show depth themselves: things grow smaller with distance, there are more planes, framing pieces stand in the bottom corners and what stands on the ground casts a shadow. Woods has five rows of trees down to a far hill line, a near bank with stones, a path and ferns; Lisboa steps down in terraces to the river, with the near houses at the sides; Skyline has a river in front; Coast has small hotels and palms down the shore and a lifeguard hut; Cumulus a third balloon, Tide a far sail and a buoy, Orbit a near moon, Koi fish deep down in the pond
- The light follows the time of day in every picture: low on the left in the morning, high by day, low on the right in the evening, the moon at night. Coast's sun used to stand in one place
- The clock stays easy to read in the light hours on every picture
- A picture that is shown for the first time no longer holds up the home screen: the screen stands at once on the picture's base color, and the picture fades in as soon as it is drawn

## 0.21.0 (2026-12-06)

- Now playing: what plays on the TV, from any app that reports a media session (Spotify, YouTube Music, Plex, Jellyfin and others), shows in a piece of glass right of the bar at the top, with cover, title, artist, app and a thin line for how far the piece has come. Right from the bar or up from the favorites reaches it. With the focus in it, Previous, Play or Pause and Next come out inside the glass; OK on the piece itself opens the app. When nothing plays, it is not there. The favorite of the app that plays carries a small mark that moves with the music and stands still while it is paused. A paused piece goes after ten minutes
- Now playing needs notification access, once: Settings or About, Setup, open the TV's page for it. It can be switched off in Settings. Andito reads no notification and listens only while the home screen shows
- About puts every control first and the facts after them, as plain lines on the glass: nothing looks as if the remote could reach it when it cannot. The version is now the subtitle of the update row
- A settings page opened anew starts at the top. Background used to open on the chosen picture, below its colors; a page that is only a choice still opens on the entry that is chosen
- With the focus on the last row of a settings page, the page shows its end, and Down scrolls on to what stands below
- The back button of the settings is a rounded square, no longer a disc, as the family's other controls
- The rows under the favorites end at the rounded shape of their glass while they scroll: nothing slips out past its upper corners any more, and they sink into the glass at the corners as along its edges
- The rows under the favorites show where you are, with the same thin track as the settings and all apps

## 0.20.3 (2026-12-06)

- The icon fills its circle on Google TV: no white shows at its corners any more. Andito has an adaptive icon now, the paper arches in the middle and the night sky to every edge, and one in a single colour for themed icons
- Apps installed, removed or updated while Andito is open show up at once, in the favorites and in the list of all apps. The focus stays on the app it was on, or moves to the next one if that app went

## 0.20.2 (2026-12-05)

- Lisboa: the grey tomcat is a light grey again, set off from the houses behind him. In 0.20.1 he came out lilac, in the tone of the walls

## 0.20.1 (2026-12-05)

- Long lists show where you are: a thin track with a light grip at the right edge of the glass, in all apps and in the settings. It appears while the list moves and fades out after a second; a list that fits shows none. As in Laterna, after the family's TV stylesheet
- A look at the TV's own home screen from the settings ("Open once") now ends for good when another app comes up. Before, after an update or a restart of Andito's service, Home could lead once more to the TV's own home screen, until an app was opened
- After an update, Andito comes back by itself if it was on the screen. Android shows its own home screen while an app is updated, and Home used to stay there until an app was opened
- Lisboa: the two gulls climb out of the picture at its top edge, rather than vanishing in the middle of the sky. The cats stand out from the houses behind them: a soft halo, dark around the tomcat and light around the black cat, more light along their outline, and the tomcat in a lighter grey of his own

## 0.20.0 (2026-12-05)

- The app has its name: Andito Launcher, app id `io.github.esteemworks.andito`, part of EsteemWorks. It installs beside TV Home (`local.tvhome`), which it replaces; favorites and settings do not come along by themselves
- About after the family's standard: version, updates, the family's app manager, setup, privacy, licenses and the EsteemWorks wordmark
- Updates from GitHub: once a day Andito asks for its newest release (switchable under About). An update is checked against its SHA-256 and Andito's signing key before Android installs it
- "Get EsteemWorks" installs the family's app manager. Once it is on the TV, it installs Andito's updates and About opens it
- Own pictures are read from a folder named `Andito`; a folder `TV Home` still counts
- Releases are signed with Andito's own key and built by GitHub Actions
- Its own banner and icon: a hallway of paper arches at night, the evening at its end
- Tells the family's other apps its colors (read only, `io.github.esteemworks.andito.look`), so Laterna can look like the home screen
- English and German, after the TV's language

## 0.19.4 (2026-12-01)

- Lisboa redrawn: the roofs of Lisbon at dusk. A grey tomcat lies on the ridge of a terracotta roof, a black cat sits beside him, strings of paper flags of the Santos Populares sway from a white chimney. Behind: houses running down to the river, Sao Vicente, the castle on its hill, the Tagus and the bridge before the light

## 0.19.3 (2026-12-01)

- New background Lisboa, a street on a hill over Lisbon (redrawn in 0.19.4)
- A picture set from the workbench no longer comes back over your own choice after the app was rebuilt
- On TVs with the classic Android TV home screen, a click opens the app again instead of its menu while Andito is the home screen
- Continue watching reads on TVs whose store lacks a column

## 0.19.0 (2026-11-20)

- New background Woods: a clearing in a pine forest with a pond. A wild boar roots, a fish leaps, a gull glides across. Mist in the morning; after dark glowing mushrooms, fireflies and a shooting star now and then
- The shadow of the tilted hour of the Shapes clock is no longer cut off
- The clouds of Deco lose their pale band

## 0.18.0 (2026-11-18)

- New background Deco: a pastel coast at dusk with art deco hotels and neon, a long bridge over the water, palms, a speedboat and the sun low in the sea. The neon hums and flickers after dark
- New color world Neon: coral, hot pink and violet. Settings, Picture, Colors

## 0.17.3 (2026-11-18)

- The bar at the top right moves from one width to the next in a single movement when you switch between its points

## 0.17.2 (2026-11-18)

- Eleven new clocks: Lens, Layers, Depth, Fill, Dots, Shapes, Cookie, Hands, Sun path, Poster and Float. Settings, Clock
- The moving picture keeps moving behind menus, the settings and all apps, and their glass moves with it
- Colors now sits on the Picture page, above the pictures. Use as home screen moved to the end of Home screen
- Home leads to the first favorite, as Back does
- On a settings page with nothing to choose, the focus stays on the back button
- The minutes of the Poster clock stand on the same line as the hours

## 0.16.4 (2026-11-18)

- The moving picture keeps moving while you move around the home screen. Only the glass of bar and shelf waits a moment after a key

## 0.16.3 (2026-11-18)

- "Set up" works on TVs without a direct way to the accessibility page: a menu shows the steps instead of an error

## 0.16.2 (2026-11-17)

- "Set up" finds the TV's accessibility page on more TVs, through the TV's settings app itself

## 0.16.1 (2026-11-17)

- The accessibility service no longer touches any key of the remote
- Home shows the TV's own home screen for a moment before Andito covers it

## 0.16.0 (2026-11-17)

- At first start the app asks whether to be the home screen. "Set up" opens the TV's accessibility settings and comes back by itself once the service is on
- Switching "Use as home screen" off switches the accessibility service off too

## 0.15.2 (2026-11-17)

- The service that takes the Home button runs in its own small process, so key presses never wait for the home screen
- After a restart the app comes to the front reliably

## 0.15.1 (2026-11-17)

- Set up without adb: on first start the app asks to read what other apps offer; Settings, About, Setup asks again

## 0.15.0 (2026-11-17)

- Thirteen layered paper backgrounds that move and follow the time of day: Bloom, Flow, Dunes, Glow, Plain, Peaks, Tide, Cumulus, Canopy, Koi, Skyline, Orbit and Contour
- Top bar with Search, All apps, Inputs and Settings
- Glass focus, settings and All apps in light and dark mode
