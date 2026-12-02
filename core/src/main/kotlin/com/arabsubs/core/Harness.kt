package com.arabsubs.core

import com.arabsubs.core.model.*
import com.arabsubs.core.source.*
import com.arabsubs.core.util.*
import java.io.File
import kotlinx.coroutines.runBlocking

/**
 * Live test harness: proves each source against real, lesser-known titles.
 * For each (source, title) it searches, downloads up to 2 results, and checks the file is real Arabic subtitle text.
 * Run:  ./gradlew :core:run --args="TEST_REPORT.md"      Keys (optional) via env, e.g. SUBDL_API_KEY.
 */
data class Case(val label: String, val q: SearchQuery)

val CASES = listOf(
    Case("Movie: Coherence (2013)", SearchQuery("Coherence", MediaType.MOVIE, year = 2013)),
    Case("Movie: The Man from Earth (2007)", SearchQuery("The Man from Earth", MediaType.MOVIE, year = 2007)),
    Case("Movie: Cube (1997)", SearchQuery("Cube", MediaType.MOVIE, year = 1997)),
    Case("Series: Utopia (UK) S01E01", SearchQuery("Utopia", MediaType.SERIES, season = 1, episode = 1)),
    Case("Series: Counterpart S01E01", SearchQuery("Counterpart", MediaType.SERIES, season = 1, episode = 1)),
    Case("Series: The Leftovers S01E01", SearchQuery("The Leftovers", MediaType.SERIES, season = 1, episode = 1)),
    Case("Anime: Mushishi", SearchQuery("Mushishi", MediaType.ANIME, season = 1, episode = 1)),
    Case("Anime: Ping Pong the Animation", SearchQuery("Ping Pong the Animation", MediaType.ANIME, season = 1, episode = 1)),
    Case("Anime: Kaiba", SearchQuery("Kaiba", MediaType.ANIME, season = 1, episode = 1)),
    Case("Anime: Dungeon Meshi (AnimeTosho)", SearchQuery("Dungeon Meshi", MediaType.ANIME, season = 1, episode = 1)),
)

fun envKeys() = KeyProvider { name ->
    System.getenv(name.uppercase()) ?: System.getenv("ARABSUBS_" + name.uppercase())
}

fun main(args: Array<String>) = runBlocking {
    val out = File(args.firstOrNull() ?: "TEST_REPORT.md")
    val only = args.drop(1).toSet()
    val http = Http()
    val sources = SourceRegistry.all(http, envKeys()).filter { only.isEmpty() || it.id in only }
    val agg = SubtitleAggregator(sources, Cinemeta(http))
    val md = StringBuilder("# Live test report\n\nGenerated ${java.time.Instant.now()}\n\n")
    val summary = linkedMapOf<String, MutableList<String>>()
    var okTotal = 0
    for (c in CASES) {
        println("== ${c.label}")
        val outcome = agg.search(c.q)
        md.append("## ${c.label}\n\n| Source | State | Results | ms | Download check |\n|---|---|---|---|---|\n")
        for (rep in outcome.reports) {
            val mine = outcome.results.filter { it.sourceId == rep.sourceId }
            var check = "-"
            if (mine.isNotEmpty()) {
                val tries = mine.take(3)
                val verdicts = tries.map { r ->
                    runCatching {
                        val d = agg.download(r, c.q)
                        val ratio = SubtitleFiles.arabicRatio(d.text); val cues = SubtitleFiles.cueCount(d.text)
                        val ok = ratio > 0.5 && cues >= 20
                        "${if (ok) "PASS" else "FAIL"} (${d.fileName.take(40)}, arabic=${"%.0f".format(ratio * 100)}%, cues=$cues)"
                    }.getOrElse { "ERROR ${it.message?.take(60)}" }
                }
                check = (verdicts.firstOrNull { v -> v.startsWith("PASS") } ?: verdicts.first()) + " [${tries.first().mediaTitle.take(30)}]"
                if (check.startsWith("PASS")) okTotal++
            }
            md.append("| ${rep.sourceName} | ${rep.state}${rep.message?.let { " ($it)" } ?: ""} | ${rep.count} | ${rep.millis} | $check |\n")
            summary.getOrPut(rep.sourceName) { mutableListOf() }.add(if (check.startsWith("PASS")) "PASS" else rep.state.name)
            println("  ${rep.sourceName}: ${rep.state} n=${rep.count} $check")
        }
        md.append("\n")
    }
    md.append("## Summary (per source, across ${CASES.size} titles)\n\n| Source | PASS (verified Arabic download) | Other |\n|---|---|---|\n")
    summary.forEach { (n, l) -> md.append("| $n | ${l.count { it == "PASS" }}/${l.size} | ${l.filter { it != "PASS" }.groupingBy { it }.eachCount()} |\n") }
    out.writeText(md.toString())
    println("Report -> ${out.absolutePath}")
}
