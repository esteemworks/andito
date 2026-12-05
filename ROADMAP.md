# Roadmap

Where Andito is heading, in the order it is planned. What is already done is in the [changelog](CHANGELOG.md).
Ideas and wishes are welcome as issues.

## 1. Now playing

What is playing on the TV, from Spotify, YouTube Music, Plex, Jellyfin, Kodi, a Chromecast stream or any other app
that reports a media session. No account, no web service: a small notification listener reads the TV's media
sessions (`MediaSessionManager.getActiveSessions`). Where the TV hides the page for notification access, it is
granted once over ADB, as the rows are:

```
adb shell cmd notification allow_listener io.github.esteemworks.andito/.NowPlayingService
```

- A chip of glass beside the clock: a small cover, title and artist, a thin line for how far the piece has come.
  OK opens the app, holding OK gives Pause, Next and Previous
- The favorite of the app that plays carries a small moving mark, still while paused
- The session that played last wins; a paused one goes after about ten minutes
- Switchable in Settings; set up from Settings, About, Setup like the rows
- The cover scaled down at once and only one kept; listening only while the home screen shows
- A line in PRIVACY.md: what is playing is read for the chip and stays on the TV

## 2. After that

- The cover colors the look while music plays, as own pictures do
- A quiet picture with the cover and title while music plays and nobody uses the remote
- A mark on programs the apps report as live
- The inputs that have a signal shown plainly
- A mark on the family's app manager while it installs updates
