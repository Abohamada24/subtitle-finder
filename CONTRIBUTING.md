# Contributing

Adding a website = adding one file.

1. Create `core/src/main/kotlin/com/arabsubs/core/source/MySiteSource.kt` implementing `SubtitleSource` (see `Subf2mSource` for scraping, `SubdlSource` for an API).
2. `search()` must return subtitles in `query.lang` only. Throw on errors; the aggregator isolates failures per source.
3. Register it in `SourceRegistry.all(...)`.
4. Save a real page or JSON sample under `core/src/test/resources` and add a parser test in `ParsersTest.kt`.
5. Run `./gradlew :core:test` and the live harness `./gradlew :core:run --args="$PWD/TEST_REPORT.md mysite"`.

Rules: subtitles only (no video, no torrents), no hosting of subtitle files, no API keys in commits (keys are entered in the app or passed as env vars).
