package com.example.data.lyrics

import com.example.model.AudioTrack
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

sealed interface LrclibFetchResult {
    data class Found(
        val rawLyrics: String,
        val isSynced: Boolean,
    ) : LrclibFetchResult

    data object NotFound : LrclibFetchResult

    data object NetworkError : LrclibFetchResult
}

object LrclibClient {
    private const val USER_AGENT = "SoundDeck/1.0 (https://sounddeck.app)"
    private const val BASE_GET_URL = "https://lrclib.net/api/get"
    private const val BASE_SEARCH_URL = "https://lrclib.net/api/search"
    private val VOICE_NOTE_TITLE_REGEX = Regex(
        pattern = "^(?:AUD|PTT|REC|VID|VOICE|AUDIO)[-_ ]?\\d{6,}[-_ ]?(?:WA)?\\d*$",
        option = RegexOption.IGNORE_CASE,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun fetchLyrics(track: AudioTrack): LrclibFetchResult = withContext(Dispatchers.IO) {
        val rawTitle = track.title.trim()
        if (rawTitle.isBlank()) return@withContext LrclibFetchResult.NotFound

        val cleanTitle = cleanMetadataField(rawTitle)
        val rawArtist = track.artist.trim()
        val hasRealArtist = rawArtist.isNotBlank() &&
            !rawArtist.equals("Artista desconocido", ignoreCase = true) &&
            !rawArtist.equals("Unknown artist", ignoreCase = true) &&
            !rawArtist.equals("<unknown>", ignoreCase = true)
        if (!hasRealArtist && VOICE_NOTE_TITLE_REGEX.matches(rawTitle)) {
            return@withContext LrclibFetchResult.NotFound
        }
        val cleanArtist = if (hasRealArtist) cleanArtistField(rawArtist) else ""
        val targetDurationSec = if (track.durationMs > 0L) (track.durationMs / 1000.0) else null

        var sawNetworkError = false
        var bestPlainFallback: String? = null

        // 1. Direct exact lookup via /api/get?track_name=&artist_name=
        if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            when (val getResult = queryGetEndpoint(cleanTitle, cleanArtist)) {
                is EndpointResponse.Success -> {
                    val obj = runCatching { JSONObject(getResult.body) }.getOrNull()
                    if (obj != null) {
                        val synced = obj.optCleanString("syncedLyrics")
                        if (synced != null) {
                            return@withContext LrclibFetchResult.Found(synced, isSynced = true)
                        }
                        val plain = obj.optCleanString("plainLyrics")
                        if (plain != null) {
                            bestPlainFallback = plain
                        }
                    }
                }

                is EndpointResponse.HttpNotFound -> Unit
                is EndpointResponse.NetworkFailure -> sawNetworkError = true
            }
        }

        // 2. Fallback / synced-upgrade search via /api/search?q=
        val queries = linkedSetOf<String>().apply {
            if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
                add("$cleanTitle $cleanArtist")
            }
            if (cleanTitle.isNotBlank()) {
                add(cleanTitle)
            }
        }

        for (query in queries) {
            when (val searchResult = querySearchEndpoint(query)) {
                is EndpointResponse.Success -> {
                    val arr = runCatching { JSONArray(searchResult.body) }.getOrNull() ?: continue
                    val match = pickBestSearchCandidate(
                        array = arr,
                        cleanTitle = cleanTitle,
                        cleanArtist = cleanArtist,
                        targetDurationSec = targetDurationSec,
                    )
                    if (match != null) {
                        if (match.isSynced) {
                            return@withContext match
                        }
                        if (bestPlainFallback == null) {
                            bestPlainFallback = match.rawLyrics
                        }
                    }
                }

                is EndpointResponse.HttpNotFound -> Unit
                is EndpointResponse.NetworkFailure -> sawNetworkError = true
            }
        }

        bestPlainFallback?.let { plain ->
            return@withContext LrclibFetchResult.Found(plain, isSynced = false)
        }

        if (sawNetworkError) {
            LrclibFetchResult.NetworkError
        } else {
            LrclibFetchResult.NotFound
        }
    }

    private sealed interface EndpointResponse {
        data class Success(val body: String) : EndpointResponse
        data object HttpNotFound : EndpointResponse
        data object NetworkFailure : EndpointResponse
    }

    private fun queryGetEndpoint(trackName: String, artistName: String): EndpointResponse {
        val url = buildString {
            append(BASE_GET_URL)
            append("?track_name=")
            append(urlEncode(trackName))
            append("&artist_name=")
            append(urlEncode(artistName))
        }
        return executeJsonRequest(url)
    }

    private fun querySearchEndpoint(query: String): EndpointResponse {
        val url = "$BASE_SEARCH_URL?q=${urlEncode(query)}"
        return executeJsonRequest(url)
    }

    private fun executeJsonRequest(url: String): EndpointResponse {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) EndpointResponse.HttpNotFound else EndpointResponse.Success(body)
                    }

                    response.code == 404 -> EndpointResponse.HttpNotFound
                    else -> EndpointResponse.NetworkFailure
                }
            }
        } catch (_: Exception) {
            EndpointResponse.NetworkFailure
        }
    }

    private fun pickBestSearchCandidate(
        array: JSONArray,
        cleanTitle: String,
        cleanArtist: String,
        targetDurationSec: Double?,
    ): LrclibFetchResult.Found? {
        var bestScore = Int.MIN_VALUE
        var bestFound: LrclibFetchResult.Found? = null

        val normalizedTitle = cleanTitle.lowercase(Locale.ROOT)
        val normalizedArtist = cleanArtist.lowercase(Locale.ROOT)

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val synced = item.optCleanString("syncedLyrics")
            val plain = item.optCleanString("plainLyrics")
            val raw = synced ?: plain ?: continue
            val isSynced = synced != null

            val candTitle = cleanMetadataField(item.optString("trackName", item.optString("name", "")))
                .lowercase(Locale.ROOT)
            val candArtist = cleanArtistField(item.optString("artistName", ""))
                .lowercase(Locale.ROOT)
            val candDuration = item.optDouble("duration", -1.0)

            var score = if (isSynced) 1000 else 100
            if (candTitle == normalizedTitle) {
                score += 400
            } else if (candTitle.contains(normalizedTitle) || normalizedTitle.contains(candTitle)) {
                score += 180
            }

            if (normalizedArtist.isNotBlank()) {
                if (candArtist == normalizedArtist) {
                    score += 350
                } else if (candArtist.contains(normalizedArtist) || normalizedArtist.contains(candArtist)) {
                    score += 160
                } else {
                    score -= 120
                }
            }

            if (targetDurationSec != null && candDuration > 0.0) {
                val diff = abs(candDuration - targetDurationSec)
                score += when {
                    diff <= 4.0 -> 240
                    diff <= 10.0 -> 100
                    diff > 30.0 -> -250
                    else -> 0
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestFound = LrclibFetchResult.Found(rawLyrics = raw, isSynced = isSynced)
            }
        }

        return bestFound
    }

    private fun JSONObject.optCleanString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun cleanMetadataField(raw: String): String {
        return raw
            .replace(Regex("""\s*[\[(](?:official\s*(?:music\s*)?video|official\s*audio|audio|video\s*oficial|letra|lyrics?|hd|hq|remaster(?:ed)?(?:\s*\d{4})?)[\])]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun cleanArtistField(raw: String): String {
        return raw
            .replace(Regex("""\s*(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .split(',', ';', '&')
            .firstOrNull()
            .orEmpty()
            .trim()
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
