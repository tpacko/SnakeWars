# SnakeWars

A chalkboard take on *Achtung, die Kurve!* for up to five players in the same room. One Android phone or TV hosts the game and everyone else joins in a browser. It needs a shared Wi-Fi, but no internet and no account.

![Five snakes in the middle of a round, with power-ups on the board](docs/images/game.webp)

## How to play

- Your snake never stops. Hold the left or right side of the screen to turn, or the arrow keys on a PC.
- Hit a wall or any line, even your own, and you're out. Lines have gaps now and then, and you can slip through them.
- Each time someone crashes, everyone still going gets a point.
- Crash, and you see it again in slow motion. The crash that decides a round is replayed for everyone.
- The board stays as it is after a round until everyone has tapped the screen.

## Start a game

1. Install the app on one phone (Android 8 or newer) and tap **Host a game**.
2. The others scan the QR code or type the address into a browser on the same Wi-Fi. They can also use the app and tap **Join a game**.
3. Guests tick **I'm ready**, and the host starts the match. The host also picks the speed, the length of the match and which power-ups are in the game.

![The lobby with five players and a QR code](docs/images/lobby.webp)

Everyone can pick any colour that isn't too close to someone else's.

![The colour circle, with the colours of the others dimmed](docs/images/colours.webp)

### AI players

The host can fill free seats in the lobby with **Add AI** and tap a level to switch between easy, normal, hard and brutal. An AI player makes way as soon as a person wants its seat, even in the middle of a match: they get its snake and steer it from their first turn on. Once only AI players are left in a round, it goes three times as fast. Matches of one person against the AI don't count for the records.

### On a TV

Install the same app on an Android TV and open it. It hosts a game right away and shows a QR code, so all five players can use their phones. The TV doesn't play: it shows the whole board, the replays and the scores, and plays the sounds. Whoever joins first is the host and starts the match from their phone.

## Power-ups

Steer into one to pick it up. Round ones change your own snake, square ones everybody else's, and diamonds can hit anyone. Most effects last a few seconds. The host can switch each of them on or off in the lobby.

![The host's list of power-ups. Your own snake: thin line, faster, slower, through walls, ghost, blaster. Everybody else's: thick line, faster, slower, reversed, square turns, lights out. Anyone's: eraser, mystery.](docs/images/power-ups.webp)

## After a match

Everyone gets a title, a chart of the scores and all the numbers. The host's device also keeps records across matches.

![Results of a match with a chart of the scores](docs/images/results.webp)

## Build it

You need the Android SDK, which comes with [Android Studio](https://developer.android.com/studio).

```sh
./gradlew :app:installDebug   # install the app on a connected phone
./gradlew :app:installPlay    # the same for a TV, where the debug build is slow
./gradlew :core:runServer     # host on a PC instead, without the app
./gradlew test                # run the unit tests
```

`runServer` prints two addresses: one for the host, who can start matches, and one for the guests.

## How it works

| Folder | What is in it |
|---|---|
| `core` | The game itself in plain Kotlin, the web server (Ktor), and the page every player sees, in `src/main/resources/web` |
| `app` | The Android app: a menu in Jetpack Compose, finding games on the network, and the same page in fullscreen |

The host works out everything 60 times a second and sends the positions over a WebSocket. The players' devices only draw them and report which way they are turning.

The font is [Fredoka](https://github.com/hafontia/Fredoka-One), under the [SIL Open Font License](core/src/main/resources/web/fredoka-OFL.txt).
