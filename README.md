# Carmen Musicum

**A free Android music player for the music you keep on your own phone.**
No account, no ads, no streaming, no limit on playlists - and nothing is
locked inside the app.

"I wanted a player with no playlist limits, no ads and no account, that keeps
my music on my phone. So I built one." - Emordnilap67

In Carmen Musicum (roughly Latin for "a song") your songs are ordinary MP3
files in ordinary folders. Each folder is a playlist. You can
open them in any file manager, copy them to a computer, or take them to a
new phone, and Carmen Musicum just plays them - beautifully.

Getting songs in is as easy as sharing: send a YouTube or YouTube Music
playlist (or a single song) to Carmen Musicum and it saves every song as an
MP3 with its cover picture, tags and lyrics. Or copy in music you already have.

*Inside the app, the home screen greets you as **Repertorium**. Formerly
known as MY MUSIC.*

## Why you might like it

- **Your music stays yours.** Playlists are folders, songs are MP3s, and the
  app never needs the internet to play them.
- **Add music by sharing.** Share a YouTube playlist and it becomes a
  playlist here, or pour it into one you already have. Switch a playlist's
  YouTube check on and new songs added there arrive by themselves.
- **Your devices, linked.** Pair your phone and your tablet once and they
  keep each other the same by themselves - new songs, hearts, play counts,
  deletes and renames, even the day a song was added - over your own Wi-Fi, even from away from home. Like
  Spotify Connect, start a song on one and the other follows it, as its
  remote.
- **Lyrics that keep time.** Timed lyrics light up word by word, there's a
  full-screen **karaoke** mode, and badly timed lyrics are caught and
  replaced automatically.
- **A player worth looking at.** The record sits inside a ring of light that
  changes shape - seventy of them, from a triangle, hexagon and octagon to an
  eye, a pentagram, a pinwheel, gears, a mandala, a lotus, a cut gem, a pixel heart,
  a four-leaf clover and the card suits - and dances to the music
  (bass, voice and treble each move their own part, and both rings bounce
  lightly on the beat), in colours taken from each song's own picture,
  in front of a slowly turning Milky Way.
- **Made for big libraries.** Thousands of songs in one playlist, sorted the
  way Spotify sorts, with a shuffle that never repeats a song until it has
  played them all.
- **Free and open source** (GPL-3.0).

## Install

1. On your phone, open the [Releases page](../../releases/latest) and tap
   `CarmenMusicum-<version>.apk` to download it.
2. Open the download. If Android asks, let your browser or Files app install
   apps, then go back and tap **Install**.
3. Play Protect may warn that it doesn't know the app, because it isn't from
   the Play Store. Tap **More details**, then **Install anyway**.

You need Android 8 or newer. The built-in downloader needs a 64-bit ARM phone,
which covers almost every phone made since 2017.

## First run

1. Allow **Music and audio**, so Carmen Musicum can see your songs, and
   **Notifications**, for the player controls and download progress.
2. Tap **Music folder** and pick or make a folder for your music, for example
   `Music/Carmen Musicum`. Each folder inside it is a playlist.
3. Tap **Add songs**, or share a link to Carmen Musicum from YouTube or
   YouTube Music.

## A quick tour

**The home screen** shows your playlists as square cards, nine to a page
(twelve on a tablet held sideways) - swipe sideways for more. Each card shows the playlist's picture (or its first
song's), ringed in that picture's colours. The search box finds any song in
any playlist. **Hold a playlist's card** for its menu: Play, Shuffle, Share
playlist, Rename playlist, Change picture, Check YouTube for new songs, Check
for wrong audio, Find same-name songs and Delete playlist. A renamed playlist keeps its plays,
favourites, lyrics, picture and YouTube link.

**Inside a playlist**, tap a song to play it. The **...** button opens the
menu for the song that's playing: favourite, hide, wrong song, wrong lyrics,
share, add to or move to another playlist, play next, add to queue, delete.

**The player** opens when you tap the bar at the bottom (back, play, next,
in the song's own colours). The **music note** shows the lyrics, the
**microphone** opens karaoke, and the **devices** button (phone and speaker,
top right) plays the music on another device.

## What it does

- **Playlists are folders.** Every folder of songs inside your music folder
  shows up as a playlist - empty ones too, ready for songs - so you can see
  and manage them in any file manager.
- **Add songs from YouTube.** Share a playlist from YouTube or YouTube Music
  and tap Carmen Musicum, then pick where its songs go:
  - **one of your playlists** - songs you already have there aren't
    downloaded again;
  - **its own playlist**, named after the YouTube one; or a **new playlist**.

  Every song is listed at once and turns playable as soon as it's in, saved
  as an MP3 with its cover picture and tags, with the download's progress
  shown song by song. Share a single song and you pick which playlist it goes
  in. Share a playlist again later and only the new songs come in.
- **Spotify and Deezer links too:** share or paste a song, album or playlist
  link - Carmen Musicum reads the names and finds each song on YouTube.
  (Spotify shows an app without an account the first 100 songs of a playlist.)
- **Several at once:** up to three links download side by side, each into
  its own playlist, with one notification listing them all. Hold a
  playlist's card > **Download into this playlist** to add straight to it.
- **YouTube's speed limit:** YouTube only lets a few hundred songs an hour
  through. When it pauses the downloads, Carmen Musicum waits and carries on by
  itself.
- **New songs by themselves - only if you want them:** a shared YouTube
  playlist brings its songs in once. Turn on **Check YouTube for new songs**
  in a playlist's menu and it is checked every 6 hours (and when you tap
  **Update library**), so anything you add to the YouTube playlist comes in
  on its own. Every playlist starts with it off - your playlist here can be
  your own mix. Songs on your phone are never removed.
- **Songs already on your phone:** Add songs, then Pick songs on this phone.
- **Songs gone from YouTube:** when a song in a shared playlist has been
  removed from YouTube (or made private or age-restricted), Carmen Musicum
  looks for another upload of the same recording by itself - same name and
  artist, not a remix or live version, length within 4 seconds. Anything less
  certain waits under **Find another copy**, where blue means about the same
  length.
- **Lyrics:** tap the music note in the player. Timed lyrics light up word
  by word as they're sung; tap a line to jump there, and **Sooner** /
  **Later** nudge the timing for that song. They come from
  [LRCLIB](https://lrclib.net); if it has nothing, Carmen Musicum looks in the
  song file, the video's description and the video's captions. Words found
  without times get them from the video's captions. **Search by name** fixes
  a wrong match.
- **Lyrics that are checked:** LRCLIB is written by its users, and now and
  then an upload is timed to a music video's intro - every line seconds late.
  Carmen Musicum compares the lyrics it gets with the library's other uploads
  of the same song and length, and when those agree with each other and not
  with the first answer, it takes a well-timed one instead. Lyrics saved
  before are checked once, the next time their song plays.
- **Karaoke:** full screen over the song's blurred picture - the line being
  sung big, each word filling in as it's sung, the next line waiting below,
  and three dots counting down before the singing starts again.
- **Lyrics saved in the song:** lyrics Carmen Musicum finds are written into
  the MP3 itself, in the background and never into the song that's playing.
  They go wherever the file goes and never need the internet again. The
  sound, picture and other tags stay exactly as they were.
- **Sound:** every song at about the same loudness (measured once, the way
  broadcasters do it, with a limiter so nothing distorts), gapless
  crossfade that starts where a song's music really ends, and **Louder on
  Bluetooth** - the quieter songs lifted up to 18 dB more on speakers, earbuds,
  the car and headphones (a song that's already loud plays as it is), coming in
  on the top steps of the phone's volume so every step up is louder; the
  phone's own speaker stays as it was. Home screen > **Sound**.
- **Equalizer:** in plain words - "more bass", not "60 Hz" - with Bass, Middle
  and Treble sliders, your phone's presets and every band under Advanced.
  Home screen > **Equalizer**.
- **Queue:** **Play next** or **Add to queue** from the song menu. The player
  always shows what's **Up next**; tap it to see or change the queue, and tap
  any song in it to play it right away.
- **Favourites:** tap the heart in the player. The heart filter in any
  playlist lists your favourites from every playlist. Keep your music
  folder the same on a phone and a tablet with a sync app and your hearts
  are the same on both - each device's hearts are merged the first time,
  nothing lost.
- **Songs from your other device come in by themselves:** with the music
  folder kept the same by a sync app, a song added on one device shows up on
  the other within a minute while the app is open - no **Update library**
  needed. An open playlist stays open where you were.
- **Sort the way Spotify does:** Recently played, Most played, Recently
  added, Title or Artist, each with its order flipped. A song counts as
  played after 30 seconds.
- **Shuffle that never repeats:** a shuffle plays every song in the playlist
  once before any song comes round again - even across restarts - and two
  copies of the same song count as one. It spreads each artist out too, so
  one band's songs never bunch up back to back.
- **Move and tidy:** move a song to another playlist (its plays and heart go
  with it; after the first move, the same playlist is one tap away), delete a
  playlist when you're done sorting it - or **Delete all songs** to empty it
  and keep the playlist - hide or delete songs.
- **Same-name finder:** hold a playlist's card > **Find same-name songs**
  (or the **...** inside a playlist) shows only the songs in that playlist
  that share a name with another one, side by side - likely copies by the
  same artist first, then the same name by different artists. Copy marks
  like " (1)" and brackets like (Official Video) are ignored, but a remix,
  live or edit is never lumped in with the original. Nothing is deleted -
  you look them over and hold a song to delete the one you don't want.
- **Wrong audio check:** hold a playlist's card > **Check for wrong audio**
  finds songs that play a different song than the name says (common with
  files saved by title from other downloaders) and downloads the right ones.
  It only runs when you tap it - YouTube is never asked about songs you
  already have.
  One song playing the wrong thing: song menu > **Plays the wrong song**.
- **Share a playlist** as text - its name, its YouTube link and every song -
  to Messages, email or Drive.
- **Backup and new phone:** tap **Backup** on the home screen. Carmen Musicum
  keeps a backup inside your music folder (`Carmen Musicum backup`): play
  counts, hidden songs, favourites, playlist pictures, which YouTube playlist
  goes where, lyrics fixes, your sort order and a list of every song, plus a
  copy of the app. It updates by itself when you close the app. On a new
  phone, copy the music folder over, install, tap **Music folder** and pick
  it, then **Backup > Restore**. **Get songs back** downloads any songs that
  didn't come along.
- **The player:** a black record inside a ring of light that dances to the
  song - the bass sends echoes out on every beat, a ring of glowing particle
  bars follows the music (bass at the bottom, voice at the sides, treble at
  the top), the voice ripples the inner wave and the high notes make a cloud
  of stars drift and twinkle. The ring starts on a circle and melts from shape
  to shape - seventy of them, every one once a round, never two of the same family
  (smooth, star, angular, irregular) back to back and related shapes kept
  apart. They're always shuffled, and every time you open the app it's a new
  mix, made from the next digit of pi (200 digits, so 200 different rounds).
  If a song is still playing when you close it and open it again, the same mix
  goes on. A shape that's new in an update comes right after the circle, once,
  so you get to see it.
  At least 14 other shapes go by before one comes back. Each shape stays 14.4
  seconds and melts into the next for 8.9 - that's the golden ratio, 1.618 to
  1. The ring keeps moving while
  you can't see it, so it never jumps back when you do. It turns slowly and swells out to the bars as a circle. On every beat both rings grow a touch and settle back - not
  dancing, just keeping the song's tempo. The Milky Way turns slowly behind it, drawn
  the way it is mapped - a bright golden core and a long bar, ragged arms leaving the
  bar's ends and winding out close together, soft dust lanes, blue arms with small pink
  star-forming knots, and the song's own colours glowing along them - a backdrop that
  never outshines the ring, its light bent round the visualizer as if by a gravitational lens,
  round a narrow dark event horizon where streaks of light in the song's colours orbit slowly
  the other way. Every few minutes a supernova flares up - real kinds, each with its own colours,
  leaving a soft glowing remnant for a minute or two, at the same moment on all your devices - wherever the screen shows it, or far away
  in Andromeda or the Magellanic Clouds. **Hold the
  middle of the player** (or tap the record twice) for **galaxy only**: the
  record and the ring go, and only the galaxy stays. Every
  colour comes from the song's own picture, and the whole look fades into
  the next song's. The ring runs on a thread of its own, so taps and
  scrolling stay instant.
- **Big playlists stay quick:** thousands of songs draw in the background
  while you use the app, and songs arriving from a download never hold up a
  tap.
- **Phones and tablets:** the app turns sideways on any phone or tablet (it
  follows your auto-rotate), with a wide home page, and the widget fits any
  size, upright or sideways - the card keeps its shape and its buttons stay
  in one straight row. Sideways, the player
  splits in two - the record and the lyrics on the left, the song's name,
  the bar and the buttons on the right.
- **Play on another device (Connect):** with Carmen Musicum open on two
  devices on the same Wi-Fi - and the same songs in the same playlists on
  both - tap the **devices** button in the player and pick the other one.
  The song carries on there from the same second, and this device becomes
  the remote: play, pause, skip, the bar, shuffle, repeat, picking songs and
  even the volume keys work the other device, and a green **on Tablet** tag
  shows it. The remote's ring, notification, lock screen and widget follow
  the other device's song, and its bars move to the other device's sound.
  Pick **This phone** to bring the music back. Nothing is streamed - each
  device plays its own copy - and nothing leaves your Wi-Fi.
  You don't even have to pick: start a song on one device and any other
  that is playing nothing follows it at once, and opening the app shows
  what is playing elsewhere - or, if nothing is, the last song you were on,
  paused at the same spot (through a small file in your music folder, so it
  works with the other app closed too, when a sync app keeps the folder the
  same). The remote's ring keeps the same shape and turn as the playing
  device's. Devices show up by their own names (a "Galaxy Tab", a "moto
  edge"), so two tablets are told apart. Only the devices you paired can
  see yours.
- **Pair your devices once:** open the **devices** button > **Pair a
  device** on both (same Wi-Fi). They find each other and both show the
  same 6-digit code - tap it on both and they're paired. Pair a third one
  with either and all of them know each other. Until you pair them, another
  Carmen Musicum on the same Wi-Fi (somebody else's) can't see yours, play
  on it or take anything from it. **Unpair everything** is in the same place.
- **Your devices keep each other the same:** **Take its songs** copies the
  songs this device doesn't have from the other one. After that, a song new
  on one comes to the other by itself when they meet (a switch turns it
  off). Hearts, the last spot, playlist pictures and by-ear lyrics are the
  same on both, play counts are added up, and a song you delete, move or
  rename - or a playlist you rename, empty or delete - goes the same way on
  the other one within a second or two (a song only goes if it's the same
  file). Copies only ever add; nothing is deleted that you didn't delete.
- **Stay linked in the background:** a quiet notification keeps the link
  open with the app closed, so a song started on the other device shows on
  this one's widget and lock screen at once, and the two catch up every 15
  minutes. One switch in the devices list turns it off.
- **Away from home:** in your router's app or settings, forward port 47077
  to your phone and 47078 to your tablet, then type your home's internet
  address once under **Away from home**. Away, the buttons, what's playing,
  the last spot and your deletes and renames still go through, locked with
  a key only your devices share; the song files, pictures and lyrics wait
  until you're home.
- **Also:** a neon home-screen widget in each song's own colours, from a
  one-row strip up to a big card; controls in the notification and on the
  lock screen; shuffle and repeat; song names show big with every artist
  below ("Artist - Song" uploads, featurings and remixes sorted out, YouTube
  clutter dropped); pick your own picture for a playlist.

## Permissions

| Permission | Why |
|---|---|
| Music and audio | to read the songs on your phone |
| Notifications | player controls and download progress |
| Record audio | Android's name for letting an app read the sound it is playing itself, which the moving ring needs. Carmen Musicum never opens the microphone. Say no and the ring stays still. |
| Alarms | to carry on downloading by itself after YouTube's pause |
| Internet | downloads, lyrics and downloader updates; Connect talks to your other device over your Wi-Fi |
| Connected device, start at boot | keeps the link to your paired devices open in the background (a quiet notification shows it) and brings it back after a restart; one switch turns it off |
| Wi-Fi multicast | to find your other device on the Wi-Fi |

Folder access is asked for once, through Android's own folder picker, and
only for the folder you choose.

## Building it yourself

GitHub builds the APK on every tag (see `.github/workflows/release.yml`). On
a Linux PC with the Android SDK and JDK 17:

```
bash tools/build-ci.sh
```

The APK lands in `out/`. To sign releases with your own key, add two
repository secrets: `KEYSTORE_B64` (a PKCS12 keystore in base64, key alias
`release`) and `KEYSTORE_PASS`.

## Credits and licences

Carmen Musicum is free software under the **GNU GPL v3** (see `LICENSE`). It
includes or downloads:

- [youtubedl-android](https://github.com/JunkFood02/youtubedl-android)
  (GPL-3.0): Python and FFmpeg built for Android
- [yt-dlp](https://github.com/yt-dlp/yt-dlp) (Unlicense), [FFmpeg](https://ffmpeg.org)
  (GPL) and [Python](https://python.org) (PSF licence)
- the Cinzel and Outfit fonts from [Google Fonts](https://github.com/google/fonts)
  (SIL Open Font License 1.1)
- lyrics from [LRCLIB](https://lrclib.net)

Only download music you're allowed to keep.
