# JukeScape - OSRS Music Replacer

Replace OSRS music tracks with your own opus/ogg/mp3/flac/wav files, without frame drops.

JukeScape started as a rewrite of [alowaniak/music-replacer](https://github.com/alowaniak/music-replacer), built so the game thread never waits on music.

> **Made with AI:** JukeScape's code was written by [Claude](https://claude.com/claude-code), Anthropic's AI coding assistant. shoopdasoup decided what it should do and how it should look, and tested it in game.

## Why it doesn't stutter

| Original plugin | JukeScape |
| --- | --- |
| Every client frame (~50/s): config read + JSON parse + 2 `Files.exists` calls on the game thread | Every client frame: one widget text compare and a hash lookup only when the track changes |
| On track change, copies the whole file to a temp file **on the game thread**; WAVs are fully decoded into memory first | Game thread just posts a request (~15 µs); a dedicated audio thread streams the file |
| JaCo player singleton, volume pushed to it every frame | Own `SourceDataLine`, volume/fades applied per sample with smoothing, no clicks |
| Errors only in the log | Failures show in chat |
| Mutes the game's music by setting its volume to 0, then runs a game script to restart it afterwards | Never runs game scripts: turns the game's music down to 1 while a replacement plays, then restores your volume |

## Usage

- **Side panel:** the music icon in RuneLite's sidebar shows what's playing (with a skip button) and every replaced track. Click a track to see its playlist, reorder or remove songs, add more, or toggle shuffle.
- **Replace a track:** right-click it in the music tab → **Replace**, then pick one or more opus, ogg, mp3, flac or wav files.
- **Build a playlist:** right-click a replaced (bold) track → **Add song**. Songs play one after another, in the order you added them.
- **Drag and drop:** drop audio files, or a folder of them, onto a track in the side panel to add them to its playlist.
- **Shuffle, remove songs or remove the replacement:** right-click a replaced track → **Playlist**.
- **Play modes:** the track's **Mode** button in the side panel (or **Playlist → Play mode** in game) plays the songs in order or shuffled. Some boss tracks also get a mode of their own:
  - **Delve** (The Doom, for the Doom of Mokhaiotl): a song for each delve level. Song 1 plays on level 1, song 2 on level 2, and so on, as deep as you like: give it 16 songs and levels 9–16 each get their own. The last song covers every level deeper than your list goes. The song changes as the screen fades in on the new level.
  - **Yama phases** (Sign Here, Yama's arena): a song for each of the fight's five parts: Phase 1, Judge 1, Phase 2, Judge 2 and Phase 3. Song 1 plays from arriving until the first Judge, song 2 while fighting the first Judge of Yama, and so on. Each song starts as the screen fades in on its part. After the kill the last song keeps playing until you leave.
- **Advanced options** (in JukeScape's settings) adds more controls to the side panel:
  - **Song changes** (Delve): on arrival, or when the Doom appears.
  - **Throne music** (Yama phases): a song of its own, part 0, for while Yama sits on his throne before and after the fight. The fight's songs start as he stands up. With it on, song 1 is the throne song and the rest move along one, unless you've chosen their parts.
  - **Same-level songs** (Delve) and **Same-part songs** (Yama phases): when several songs share a level or part, play them in list order or shuffled. Shuffled starts with a random one and never plays the same song twice in a row, so two songs alternate from a random start.
  - **Which levels or parts each song plays on**: click a song and enter them like printing pages, e.g. `1-4`, `1, 2, 4` or `9+`. A level or part with no song keeps the previous one's song, so four songs can cover every delve, and `2, 4` plays one song for both of Yama's Judges. Several songs on one level take turns, in order or shuffled.
- **Profiles:** give a track several playlists and switch between them without losing any, from the track's **Profile** button in the side panel or **Playlist → Switch profile / New profile** in game. A new profile starts empty, and an empty profile plays the game's own music.
- **Everything else:** right-click the music tab icon → **Music replacements**:
  - *Open replacements folder*: any `Track Name.opus`/`.ogg`/`.mp3`/`.flac`/`.wav` you drop in there replaces that track, and a `Track Name` folder of songs is a playlist for it
  - *Reload folder*, *Remove all replacements*

A single replacement loops and a playlist keeps going until the game moves to another track. Replacements follow the in-game master and music volume, and fade between tracks.
Replaced tracks show in bold in the music list and in the "now playing" label.

Songs replaced or added in-game are saved in a folder named after the track, as `01 - Song name.opus`, `02 - …`, so they keep their names. Playlist folders play in file name order, and an empty `.shuffle` file in the folder plays them in random order.
Once a track has profiles, each one is a folder inside the track's folder (`The Doom/Remixes/01 - Song.opus`), and a `.profile` file names the one that plays.

Files live in `%USERPROFILE%\.runelite\music-replacer`, the same folder the original plugin used, so your existing replacements carry over. Turn the original plugin off while using this one.

### Config

- **Replacement volume**: remixes are much louder than the in-game MIDI, so they play at 70% by default
- **Fade time**: how long songs crossfade when the music changes, default 800 ms. Songs in different sample rates (say a 44.1 kHz mp3 and a 48 kHz opus) can't be mixed, so those fade out and then in instead

## YouTube add-on (developer mode only)

`youtube-addon/` holds a second plugin, **JukeScape YouTube**, that adds *A YouTube link* and *A YouTube search* to the Replace and Add song menus.
Paste a video link, or a playlist link to download up to 200 songs into a track's playlist. Links can also be dragged from a browser onto a track in the side panel, and when started from the panel its prompts are dialogs rather than the chatbox. Playlists and long videos show their length and estimated size and ask before downloading.
It isn't part of the Plugin Hub plugin: it runs [yt-dlp](https://github.com/yt-dlp/yt-dlp), and Hub plugins aren't allowed to run external programs.
It's kept out of this repository too, so a fresh clone builds and runs without it; with a local `youtube-addon/` folder, `gradlew run` loads it as well. To try JukeScape as Plugin Hub users get it, turn **JukeScape YouTube** off in RuneLite's plugin list.

- Install yt-dlp and ffmpeg (`winget install yt-dlp` installs both), then set **yt-dlp path** in the JukeScape YouTube settings if it isn't on your PATH.
- Downloads keep YouTube's original Opus audio: ffmpeg only repackages it, so there's no quality loss from re-encoding.
- If yt-dlp starts failing with HTTP 403, it's out of date: run `yt-dlp -U`.

## Running it

Plugins that aren't on the Plugin Hub run through RuneLite's developer mode. This launches it with JukeScape (and the YouTube add-on, if you have it):

```bash
./gradlew run
```

On Windows you can double-click `Launch JukeScape.bat` instead. It points Gradle at a JDK first; edit `JAVA_HOME` at its top if yours is somewhere else.

The dev client follows your Windows display scaling, so it suits whichever monitor it's on. Unlike the normal client, it ignores the Scale set in RuneLite's launcher. Add `-PuiScale=2` (to either command) to pick a scale instead. For crisp pixels when scaled, set the GPU or 117 HD plugin's **UI scaling mode** to *Nearest*.

A JDK 11 or newer is needed to build it. To log in with a Jagex account in developer mode, first follow RuneLite's [Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) guide (launcher → *Configure* → add `--insecure-write-credentials`, then log in once through the normal launcher).

### Tests

```bash
./gradlew test
```

The tests replay real Doom delves and a Yama kill tick by tick, check profiles, drag and drop, crossfading and the game's own music volume, and decode FLAC files made by a small test encoder that uses every coding the format has. Tests that play sound are skipped on machines without a sound output. They use their own folder under `build/`, never your replacements.

To also check the FLAC decoder against your own files (each FLAC file stores an MD5 of its audio):

```bash
./gradlew test -PflacDir="C:/Users/you/Music"
```

## Credits

- Original plugin by Alowan ([alowaniak/music-replacer](https://github.com/alowaniak/music-replacer)), BSD 2-Clause
- MP3 decoding by [JLayer](https://github.com/umjammer/jlayer) (LGPL 2.1)
- Ogg Vorbis decoding by [JOrbis](http://www.jcraft.com/jorbis/) (LGPL 2.0)
- Opus decoding by [Concentus](https://github.com/lostromb/concentus), a Java port of libopus (BSD)
- FLAC decoding is JukeScape's own, written from the format specification ([RFC 9639](https://www.rfc-editor.org/rfc/rfc9639)). Mono and stereo files at any sample rate and bit depth play; 24-bit audio plays at 16 bits.
