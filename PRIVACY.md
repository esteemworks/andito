# Privacy

Andito has no server of its own, no account, no telemetry, no crash reporting and no ads. Everything it stores stays
on the TV. Its one connection of its own is the update check, on by default and switchable under Settings, About,
which asks GitHub for the newest release and sends nothing about you.

## Connections

| Host | When | What it is for |
| --- | --- | --- |
| `github.com/esteemworks/andito` and GitHub's download host `objects.githubusercontent.com` | Every 6 hours while "Update automatically" is on (the default), and when you choose "Look now" or an update under About. Without the EsteemWorks app manager, Andito then installs a newer release by itself while the TV rests | The file `esteemworks-app.json` of the latest release and, if you install an update, the new APK. Only the request itself is sent; GitHub sees your network's address, as with any visit |
| `github.com/esteemworks/app-manager` and the same download host | Only when you choose "Get EsteemWorks" under About | The family's app manager |
| The addresses the apps on your TV name | While the home screen shows their rows | The pictures of their programs. Each app decides where they come from |

## What Andito reads

| What | Why |
| --- | --- |
| The apps on the TV | Favorites and All apps |
| What apps offer for the home screen (`READ_TV_LISTINGS`) | The rows and Continue watching. Andito reads only, it changes nothing in them |
| Pictures in a folder named `Andito` (or `TV Home`) | Only if you choose "My pictures" as the background, after Android asked you |
| What plays, and in which app (notification access) | Only if Now playing is on and you allowed it: title, artist, cover and how far the piece has come, for the piece of glass beside the bar, while the home screen shows. No notification is read, one small cover is kept in memory and nothing else, nothing leaves the TV |
| Which app is in front | The accessibility service, to bring Andito back when the TV's own home screen comes up. Nothing on the screen is read |

## What stays on the TV

Favorites, their order, hidden entries and every setting, in the app's private storage. Uninstalling Andito deletes
them.

Other apps on the same TV may ask Andito for its colors (`io.github.esteemworks.andito.look`), so that EsteemWorks apps
such as Laterna can look like the home screen: whether Andito is the home screen, the accent's three tones and their
name, glass, motion and color mode. Nothing else is given, and nothing leaves the TV.

## AI

Andito was written with Claude (Anthropic) under the author's direction and tested on real TVs. The app itself
contains no AI and sends nothing to an AI service.

## Contact

Questions about privacy: open an issue in this repository, or report privately as in [SECURITY.md](SECURITY.md).
