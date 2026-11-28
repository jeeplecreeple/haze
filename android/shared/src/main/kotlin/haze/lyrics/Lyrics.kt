package haze.lyrics

import androidx.compose.runtime.Immutable
import haze.model.HazeJson
import haze.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Immutable
data class Word(val text: String, val startMs: Long, val endMs: Long)

@Immutable
data class Line(val startMs: Long, val endMs: Long, val words: List<Word>) {
    val text: String get() = words.joinToString(" ") { it.text }
}

@Immutable
data class Lyrics(val trackId: String, val lines: List<Line>, val synced: Boolean, val source: String) {
    /** The line being sung at [ms], or -1 before the first. */
    fun activeLine(ms: Long): Int {
        if (!synced) return -1
        var found = -1
        for (i in lines.indices) {
            if (lines[i].startMs <= ms) found = i else break
        }
        return found
    }
}

/** Lines only light up this long; a line before a long instrumental break shouldn't glow through it. */
private const val MAX_LINE_MS = 8_000L

private fun buildLines(raw: List<Pair<Long, String>>, trackMs: Long): List<Line> = raw.mapIndexed { i, (start, text) ->
    val next = raw.getOrNull(i + 1)?.first ?: max(trackMs, start + 4_000)
    val end = max(min(next, start + MAX_LINE_MS), start + 1)
    Line(start, end, estimateWords(text, start, end))
}

/** Spreads a line's words over its time by length, as the desktop does when there are no word times. */
fun estimateWords(text: String, start: Long, end: Long): List<Word> {
    val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val total = parts.sumOf { it.length + 1 }
    val sung = total * 95f + 500f
    val span = min((end - start) * 0.9f, sung)
    var t = start.toFloat()
    return parts.map { p ->
        val d = span * (p.length + 1) / max(total, 1)
        Word(p, t.toLong(), (t + d).toLong()).also { t += d }
    }
}

/** Spotify's own lyrics (the "color-lyrics" JSON the playback engine fetches). */
fun parseSpotify(track: Track, json: String): Lyrics? {
    val root = runCatching { HazeJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    val lyrics = root["lyrics"]?.jsonObject ?: return null
    val synced = lyrics["syncType"]?.jsonPrimitive?.content != "UNSYNCED"
    val raw = lyrics["lines"]?.jsonArray.orEmpty().mapNotNull { el ->
        val o = el.jsonObject
        val start = o["startTimeMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        val words = o["words"]?.jsonPrimitive?.content?.replace("♪", "")?.trim().orEmpty()
        if (words.isEmpty()) null else start to words
    }
    if (raw.isEmpty()) return null
    return Lyrics(track.id, if (synced) buildLines(raw, track.durationMs) else raw.map { Line(0, 0, estimateWords(it.second, 0, 0)) }, synced, "Spotify")
}

private fun parseStamp(s: String): Long? {
    val colon = s.indexOf(':')
    if (colon < 0) return null
    val minutes = s.substring(0, colon).trim().toLongOrNull() ?: return null
    val secs = s.substring(colon + 1).trim().toDoubleOrNull() ?: return null
    return minutes * 60_000 + (secs * 1000).toLong()
}

/** LRC, including the "enhanced" kind with a time before each word (<00:12.34>). */
fun parseLrc(track: Track, lrc: String, source: String): Lyrics? {
    val raw = mutableListOf<Pair<Long, String>>()
    val enhanced = mutableMapOf<Long, List<Pair<Long, String>>>()
    for (line in lrc.lines()) {
        var rest = line.trim()
        val stamps = mutableListOf<Long>()
        while (rest.startsWith("[")) {
            val close = rest.indexOf(']')
            if (close < 0) break
            val ms = parseStamp(rest.substring(1, close)) ?: break // metadata like [ar:...]
            stamps += ms
            rest = rest.substring(close + 1)
        }
        if (stamps.isEmpty()) continue
        val words = mutableListOf<Pair<Long, String>>()
        if ('<' in rest) {
            for (chunk in rest.split('<').filter { it.isNotEmpty() }) {
                val close = chunk.indexOf('>')
                if (close < 0) continue
                val ms = parseStamp(chunk.substring(0, close)) ?: continue
                val text = chunk.substring(close + 1).trim()
                if (text.isNotEmpty()) words += ms to text
            }
        }
        val plain = (if (words.isEmpty()) rest.trim() else words.joinToString(" ") { it.second }).replace("♪", "").trim()
        if (plain.isEmpty()) continue
        for (ms in stamps) {
            raw += ms to plain
            if (words.isNotEmpty()) enhanced[ms] = words
        }
    }
    if (raw.isEmpty()) return null
    raw.sortBy { it.first }
    val lines = buildLines(raw, track.durationMs).map { line ->
        val words = enhanced[line.startMs] ?: return@map line
        line.copy(words = words.mapIndexed { i, (ms, text) -> Word(text, ms, words.getOrNull(i + 1)?.first ?: line.endMs) })
    }
    return Lyrics(track.id, lines, synced = true, source = source)
}

fun parsePlain(track: Track, text: String, source: String): Lyrics? {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { Line(0, 0, estimateWords(it, 0, 0)) }
    return if (lines.isEmpty()) null else Lyrics(track.id, lines, synced = false, source = source)
}

@Serializable
private data class LrclibHit(val syncedLyrics: String? = null, val plainLyrics: String? = null, val duration: Double? = null)

/** Community lyrics from lrclib.net; synced ones only when the song's length matches, as on the desktop. */
class Lrclib(private val http: OkHttpClient, private val userAgent: String) {
    fun fetch(track: Track): Lyrics? {
        val artist = track.artists.firstOrNull().orEmpty()
        val secs = track.durationMs / 1000.0
        val get = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", track.name)
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("album_name", track.album)
            .addQueryParameter("duration", (track.durationMs / 1000).toString())
            .build()
        val direct = request(get.toString())?.let { runCatching { HazeJson.decodeFromString<LrclibHit>(it) }.getOrNull() }
        val hit = direct ?: run {
            val search = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", track.name)
                .addQueryParameter("artist_name", artist)
                .build()
            val hits = request(search.toString())?.let { runCatching { HazeJson.decodeFromString<List<LrclibHit>>(it) }.getOrNull() }.orEmpty()
            hits.filter { it.syncedLyrics != null && it.duration != null && abs(it.duration - secs) <= 3.0 }
                .minByOrNull { abs((it.duration ?: 0.0) - secs) }
                ?: hits.firstOrNull { it.plainLyrics != null }?.copy(syncedLyrics = null)
        } ?: return null
        if (direct != null && hit.duration != null && abs(hit.duration - secs) > 3.0) {
            return hit.plainLyrics?.let { parsePlain(track, it, "LRCLIB") }
        }
        return hit.syncedLyrics?.let { parseLrc(track, it, "LRCLIB") } ?: hit.plainLyrics?.let { parsePlain(track, it, "LRCLIB") }
    }

    private fun request(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return http.newCall(req).execute().use { resp -> if (resp.isSuccessful) resp.body.string() else null }
    }
}
