# Subtitle Finder

A free, open-source Android app that finds subtitles for movies, series and anime in **more than 100 languages**, and translates a video's own subtitles into any of them.

Pick a language with the globe button (top right). Search by title, or scan a whole folder of videos and let the app find or make a subtitle for each one, named like the video (`Movie.fr.srt`).

> This app is a search tool. It hosts no subtitles and downloads files only from the original sites. Follow each site's terms and your local law.

## Screenshots

Rendered from the real app screens (headless, with live search results).

| | | |
|---|---|---|
| ![Main](docs/screenshots/01-main.png) | ![Language picker](docs/screenshots/02-language-picker.png) | ![French results](docs/screenshots/03-results-french.png) |
| Search | Pick any of 110+ languages | Results in French |
| ![Filters](docs/screenshots/04-filters.png) | ![Filters applied](docs/screenshots/05-filters-applied.png) | ![Updates](docs/screenshots/06-updates.png) |
| Filter chips | Season 1, episode 1 only | Check for updates |

## Download

Get the latest APK from the **[Releases page](../../releases/latest)** and install it. Android will ask you to allow installing apps from your browser or file manager. You only need to allow it once.

Needs Android 8.0 or newer. The app has no ads and no account. Everything you type (API keys, passwords) stays on your phone.

## What you need to set up (all free)

The app works with no setup for two sources (Subf2m and YIFY). For many more results, add free API keys in the **Sources** tab. Each takes a minute and needs only a free account.

| What | Why | Where to get it |
|---|---|---|
| SubDL key | many movies and series | <https://subdl.com> , sign up, then open your account's API page |
| OpenSubtitles key | the biggest catalog | <https://www.opensubtitles.com/consumers> , create an API consumer. Free keys allow only a few downloads a day, add your login in the app for more |
| SubSource key | more movies and series | <https://subsource.net> , sign up, then open the API page |
| Wyzie Subs key | search across several sites | <https://sub.wyzie.io> , get a free key |
| Gemini key | the best free machine translation | <https://aistudio.google.com/apikey> , sign in with a Google account and create a key |

No key is needed for Subf2m, YIFY, AnimeTosho, or the fallback Google translation (lower quality, may stop working at any time). Not sure where else to look? <https://fmhy.net> lists free tools of every kind.

## Features

- **Search** by title with IMDb suggestions (posters, year). Results from all enabled sites appear as each site answers; one broken site never stops the others.
- **Filters** on the results: subtitle type (SRT, ASS...), season, episode, site, language, hearing impaired, forced. Season and episode are read from the release names.
- **Check for updates** in the Sources tab: looks up the latest GitHub release and opens its page.
- **Language**: search in any of 110+ languages and translate into any of them. Right-to-left languages (Arabic, Hebrew, Persian, Urdu and more) are handled.
- **Scan a folder**: for every video it finds a subtitle online, or reads the subtitle track inside an `.mkv` and translates it (Gemini, with a free Google fallback), and saves `video.<lang>.srt` next to the video.
- **Accuracy check** (optional): builds a glossary of names, then a second Gemini pass fixes mistakes.
- **Timing fix**: aligns a subtitle to another subtitle, to a track inside the mkv, or to the video's audio.
- **Egyptian dialect** option when translating into Arabic.
- Favorites, history, batch download, choose your download folder.

## Build from source

Needs JDK 17 and the Android SDK (platform 34, build-tools 34).

```
./gradlew :core:test           # offline tests
./gradlew :app:assembleDebug   # APK in app/build/outputs/apk/debug
```

The repository contains no keys. For your own build you can put keys in `local.properties` (never committed):

```
key.subdl=...
key.opensubtitles=...
key.subsource=...
key.wyzie=...
key.gemini=...
```

## Project layout

- `core/` pure Kotlin: models, one class per website (`SubtitleSource`), the parallel aggregator, language table (`model/Languages.kt`), translation (Gemini and Google), timing sync, mkv reader.
- `app/` Android: Jetpack Compose UI, Hilt, Room, file saving.

To add a website see [CONTRIBUTING.md](CONTRIBUTING.md). To add a language, add one line to `Languages.kt`.

## Notes

- Machine translation is machine quality. Names and slang can be wrong; use the accuracy check and review important files.
- Subtitle sites change their pages. If a source stops working, open an issue.
- Original Subscene is gone; Subf2m serves its catalog.

MIT licensed. See [LICENSE](LICENSE).
