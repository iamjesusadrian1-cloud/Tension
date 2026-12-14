package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.media.ExifInterface
import android.media.FaceDetector
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class FetchedArtistMedia(
    val avatarBytes: ByteArray?,
    val bannerBytes: ByteArray?,
    val bannerUrl: String? = null,
)

data class ExcludedBannerSignature(
    val sha256: String?,
    val hashes: List<Long>,
)

class ArtistMediaFetcher(private val context: Context) {

    private val cookieStore = ConcurrentHashMap<String, List<Cookie>>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(
                object : CookieJar {
                    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                        if (cookies.isNotEmpty()) {
                            val existing = cookieStore[url.host].orEmpty().associateBy { it.name }.toMutableMap()
                            cookies.forEach { existing[it.name] = it }
                            cookieStore[url.host] = existing.values.toList()
                        }
                    }

                    override fun loadForRequest(url: HttpUrl): List<Cookie> {
                        val now = System.currentTimeMillis()
                        return cookieStore[url.host].orEmpty().filter { it.expiresAt >= now }
                    }
                },
            )
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun fetchArtistMedia(
        artistName: String,
        needAvatar: Boolean,
        needBanner: Boolean,
        existingAvatarBytes: ByteArray? = null,
        bannerSearchHint: String? = null,
        excludedBannerUrls: Set<String> = emptySet(),
        excludedBannerSignatures: List<ExcludedBannerSignature> = emptyList(),
    ): FetchedArtistMedia = withContext(Dispatchers.IO) {
        val cleanName = cleanArtistQuery(artistName)
        val cleanHint = bannerSearchHint?.trim()?.takeIf { it.isNotBlank() }
        if (cleanName.isBlank() && cleanHint == null) {
            return@withContext FetchedArtistMedia(null, null, null)
        }

        val portraitUrls = LinkedHashSet<String>()
        val tier4SeedBannerUrls = LinkedHashSet<String>()

        // 1. Dedicated artist portrait + optional Tier-4 seed fanart/wikipedia URLs if avatar is needed
        if (cleanName.isNotBlank()) {
            if (needAvatar) {
                collectTheAudioDbUrls(cleanName, portraitUrls, tier4SeedBannerUrls)
                collectWikipediaImageUrls(cleanName, portraitUrls, tier4SeedBannerUrls)
                collectDeezerPortraitUrls(cleanName, portraitUrls)
                collectBingImageUrls("$cleanName cantante cara rostro", portraitUrls, limit = 6)
                collectGoogleImageUrls("$cleanName cantante cara rostro", portraitUrls, limit = 6)
            }
        }

        var chosenAvatarBytes: ByteArray? = null
        var chosenAvatarRawBytes: ByteArray? = null
        var chosenAvatarUrl: String? = null

        if (needAvatar) {
            var fallbackAvatar: Triple<String, ByteArray, ByteArray>? = null
            for (url in portraitUrls.take(10)) {
                val raw = downloadBoundedImage(url) ?: continue
                val processed = processAvatarWithFaceDetection(raw) ?: continue
                if (processed.second) {
                    chosenAvatarBytes = processed.first
                    chosenAvatarRawBytes = raw
                    chosenAvatarUrl = url
                    break
                } else if (fallbackAvatar == null) {
                    fallbackAvatar = Triple(url, raw, processed.first)
                }
            }
            if (chosenAvatarBytes == null && fallbackAvatar != null) {
                chosenAvatarUrl = fallbackAvatar.first
                chosenAvatarRawBytes = fallbackAvatar.second
                chosenAvatarBytes = fallbackAvatar.third
            }
        }

        val referenceAvatarForComparison = chosenAvatarBytes ?: existingAvatarBytes
        val chosenAvatarUrlKey = chosenAvatarUrl?.let(::normalizeUrlKey)
        val excludedUrlKeys = excludedBannerUrls.map(::normalizeUrlKey).toSet()
        val triedUrlKeys = HashSet<String>()

        var chosenBannerBytes: ByteArray? = null
        var chosenBannerUrl: String? = null
        if (needBanner) {
            val hasExclusions = excludedBannerUrls.isNotEmpty() || excludedBannerSignatures.isNotEmpty()
            val primaryBannerQuery: String
            val fallbackHintQuery: String?
            val artistFilter: String?
            if (cleanHint != null) {
                val hintIncludesArtist = cleanName.isBlank() || containsArtistToken(cleanHint, cleanName)
                primaryBannerQuery = if (hintIncludesArtist) cleanHint else "$cleanName $cleanHint"
                fallbackHintQuery = if (hintIncludesArtist) null else cleanHint
                artistFilter = cleanName.takeIf { it.isNotBlank() && hintIncludesArtist }
            } else {
                primaryBannerQuery = cleanName
                fallbackHintQuery = null
                artistFilter = cleanName.takeIf { it.isNotBlank() }
            }

            fun pickFromTier(
                urls: Collection<String>,
                maxToTry: Int,
            ): Pair<ByteArray, String>? {
                return pickHorizontalBannerFromUrls(
                    candidateUrls = urls,
                    chosenAvatarUrl = chosenAvatarUrl,
                    chosenAvatarUrlKey = chosenAvatarUrlKey,
                    portraitUrls = portraitUrls,
                    chosenAvatarRawBytes = chosenAvatarRawBytes,
                    referenceAvatarForComparison = referenceAvatarForComparison,
                    excludedBannerUrls = excludedBannerUrls,
                    excludedUrlKeys = excludedUrlKeys,
                    excludedBannerSignatures = excludedBannerSignatures,
                    triedUrlKeys = triedUrlKeys,
                    maxCandidatesToTry = maxToTry,
                )
            }

            fun acceptTierResult(pick: Pair<ByteArray, String>?): Boolean {
                if (pick == null) return false
                chosenBannerBytes = pick.first
                chosenBannerUrl = pick.second
                return true
            }

            // TIER 1 (Priority): https://wallpaperaccess.com/nombre-del-artista
            val tier1Urls = LinkedHashSet<String>()
            collectWallpaperAccessBannerUrls(
                query = primaryBannerQuery,
                target = tier1Urls,
                limit = if (hasExclusions) 30 else 20,
                artistFilter = artistFilter,
            )
            if (fallbackHintQuery != null && tier1Urls.size < 8) {
                collectWallpaperAccessBannerUrls(
                    query = fallbackHintQuery,
                    target = tier1Urls,
                    limit = 14,
                )
            }
            if (cleanHint != null && cleanName.isNotBlank() && tier1Urls.size < if (hasExclusions) 12 else 6) {
                collectWallpaperAccessBannerUrls(
                    query = cleanName,
                    target = tier1Urls,
                    limit = 16,
                    artistFilter = cleanName,
                )
            }
            if (tier1Urls.isEmpty()) {
                collectBingImageUrls(
                    query = "site:wallpaperaccess.com $primaryBannerQuery",
                    target = tier1Urls,
                    limit = 12,
                    wideOnly = true,
                    artistFilter = artistFilter,
                )
            }
            val tier1Result = pickFromTier(tier1Urls, maxToTry = if (hasExclusions) 30 else 22)
            if (!acceptTierResult(tier1Result)) {
                // TIER 2: Pinterest "fotos horizontal" (only if Tier 1 yielded no valid horizontal banner)
                val tier2Urls = LinkedHashSet<String>()
                collectPinterestHorizontalBannerUrls(
                    query = primaryBannerQuery,
                    target = tier2Urls,
                    limit = if (hasExclusions) 26 else 18,
                    artistFilter = artistFilter,
                )
                if (fallbackHintQuery != null && tier2Urls.size < 8) {
                    collectPinterestHorizontalBannerUrls(
                        query = fallbackHintQuery,
                        target = tier2Urls,
                        limit = 12,
                    )
                }
                val tier2Result = pickFromTier(tier2Urls, maxToTry = if (hasExclusions) 26 else 20)
                if (!acceptTierResult(tier2Result)) {
                    // TIER 3: Google Images "horizontal photos" (backup if Tier 1 and Tier 2 failed)
                    val tier3Urls = LinkedHashSet<String>()
                    collectGoogleImageUrls(
                        query = "horizontal photos \"$primaryBannerQuery\"",
                        target = tier3Urls,
                        limit = if (hasExclusions) 18 else 14,
                        wideOnly = true,
                        artistFilter = artistFilter,
                    )
                    if (tier3Urls.size < if (hasExclusions) 14 else 10) {
                        collectGoogleImageUrls(
                            query = "horizontal photos $primaryBannerQuery",
                            target = tier3Urls,
                            limit = if (hasExclusions) 18 else 14,
                            wideOnly = true,
                            artistFilter = artistFilter,
                        )
                    }
                    if (fallbackHintQuery != null && tier3Urls.size < 10) {
                        collectGoogleImageUrls(
                            query = "horizontal photos $fallbackHintQuery",
                            target = tier3Urls,
                            limit = 12,
                            wideOnly = true,
                        )
                    }
                    if (tier3Urls.size < 6) {
                        collectGoogleImageUrls(
                            query = "horizontal photos $primaryBannerQuery",
                            target = tier3Urls,
                            limit = 12,
                            wideOnly = false,
                            artistFilter = artistFilter,
                        )
                    }
                    val tier3Result = pickFromTier(tier3Urls, maxToTry = if (hasExclusions) 26 else 20)
                    if (!acceptTierResult(tier3Result)) {
                        // TIER 4: Additional backup horizontal websites (strictly horizontal)
                        val tier4Urls = LinkedHashSet<String>()
                        if (cleanHint == null && cleanName.isNotBlank()) {
                            if (tier4SeedBannerUrls.isEmpty() && !needAvatar) {
                                collectTheAudioDbUrls(cleanName, LinkedHashSet(), tier4SeedBannerUrls)
                                collectWikipediaImageUrls(cleanName, LinkedHashSet(), tier4SeedBannerUrls)
                            }
                            tier4Urls.addAll(tier4SeedBannerUrls)
                        }
                        collectWallhavenBannerUrls(
                            query = primaryBannerQuery,
                            target = tier4Urls,
                            limit = 14,
                            artistFilter = artistFilter,
                        )
                        collectWikimediaCommonsHorizontalUrls(
                            query = primaryBannerQuery,
                            target = tier4Urls,
                            limit = 10,
                            artistFilter = artistFilter,
                        )
                        collectBingImageUrls(
                            query = "Horizontal photo \"$primaryBannerQuery\"",
                            target = tier4Urls,
                            limit = if (hasExclusions) 18 else 14,
                            wideOnly = true,
                            artistFilter = artistFilter,
                        )
                        collectDuckDuckGoImageUrls(
                            query = "Horizontal photo \"$primaryBannerQuery\"",
                            target = tier4Urls,
                            limit = if (hasExclusions) 16 else 12,
                            preferLandscape = true,
                            artistFilter = artistFilter,
                        )
                        collectBingImageUrls(
                            query = "Horizontal photo $primaryBannerQuery",
                            target = tier4Urls,
                            limit = 12,
                            wideOnly = true,
                            artistFilter = artistFilter,
                        )
                        if (fallbackHintQuery != null) {
                            collectBingImageUrls(
                                query = "Horizontal photo $fallbackHintQuery",
                                target = tier4Urls,
                                limit = 10,
                                wideOnly = true,
                            )
                            collectDuckDuckGoImageUrls(
                                query = "Horizontal photo $fallbackHintQuery",
                                target = tier4Urls,
                                limit = 10,
                                preferLandscape = true,
                            )
                        }
                        val tier4Result = pickFromTier(tier4Urls, maxToTry = if (hasExclusions) 36 else 26)
                        acceptTierResult(tier4Result)
                    }
                }
            }
        }

        FetchedArtistMedia(
            avatarBytes = chosenAvatarBytes,
            bannerBytes = chosenBannerBytes,
            bannerUrl = chosenBannerUrl,
        )
    }

    private fun pickHorizontalBannerFromUrls(
        candidateUrls: Collection<String>,
        chosenAvatarUrl: String?,
        chosenAvatarUrlKey: String?,
        portraitUrls: Set<String>,
        chosenAvatarRawBytes: ByteArray?,
        referenceAvatarForComparison: ByteArray?,
        excludedBannerUrls: Set<String>,
        excludedUrlKeys: Set<String>,
        excludedBannerSignatures: List<ExcludedBannerSignature>,
        triedUrlKeys: MutableSet<String>,
        maxCandidatesToTry: Int,
    ): Pair<ByteArray, String>? {
        val filtered = candidateUrls.filter { url ->
            val urlKey = normalizeUrlKey(url)
            url != chosenAvatarUrl &&
                (chosenAvatarUrlKey == null || urlKey != chosenAvatarUrlKey) &&
                !portraitUrls.contains(url) &&
                url !in excludedBannerUrls &&
                urlKey !in excludedUrlKeys &&
                triedUrlKeys.add(urlKey)
        }
        var smallLandscapeFallback: Pair<ByteArray, String>? = null
        for (url in filtered.take(maxCandidatesToTry)) {
            val raw = downloadBoundedImage(url) ?: continue
            if (chosenAvatarRawBytes != null && areVisuallySimilar(chosenAvatarRawBytes, raw)) {
                continue
            }
            if (referenceAvatarForComparison != null &&
                areVisuallySimilar(referenceAvatarForComparison, raw)
            ) {
                continue
            }
            if (matchesExcludedSignature(raw, excludedBannerSignatures)) {
                continue
            }
            // Strictly require horizontal aspect ratio (w >= h * 1.15f)
            val result = processBannerImage(raw, allowAnyAspect = false) ?: continue
            if (referenceAvatarForComparison != null &&
                areVisuallySimilar(referenceAvatarForComparison, result.bytes)
            ) {
                continue
            }
            if (matchesExcludedSignature(result.bytes, excludedBannerSignatures)) {
                continue
            }
            if (result.isLandscape && result.width >= 500) {
                return result.bytes to url
            } else if (result.isLandscape && smallLandscapeFallback == null) {
                smallLandscapeFallback = result.bytes to url
            }
        }
        return smallLandscapeFallback
    }

    suspend fun processCustomBannerUri(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readBoundedStream(stream, MAX_CUSTOM_GALLERY_READ_BYTES)
            }
        }.getOrNull() ?: return@withContext null

        processBannerImage(raw, allowAnyAspect = true)?.bytes
    }

    fun areVisuallySimilar(bytesA: ByteArray?, bytesB: ByteArray?): Boolean {
        if (bytesA == null || bytesB == null || bytesA.isEmpty() || bytesB.isEmpty()) return false
        if (bytesA.contentEquals(bytesB)) return true
        val hashesA = computeComparisonHashes(bytesA) ?: return false
        val hashesB = computeComparisonHashes(bytesB) ?: return false
        for (hA in hashesA) {
            for (hB in hashesB) {
                if (java.lang.Long.bitCount(hA xor hB) <= VISUAL_SIMILARITY_MAX_HAMMING) {
                    return true
                }
            }
        }
        return false
    }

    fun buildBannerExclusionSignature(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val sha256 = computeSha256Hex(bytes)
        val dHashes = computeComparisonHashes(bytes).orEmpty()
        val hashesPart = dHashes.joinToString(",") { it.toString(16) }
        return "$sha256|$hashesPart"
    }

    fun parseExclusionSignatures(csv: String): List<ExcludedBannerSignature> {
        if (csv.isBlank()) return emptyList()
        return csv.split(';')
            .mapNotNull { entry ->
                val trimmed = entry.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val parts = trimmed.split('|')
                val sha = parts.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() }
                val hashes = parts.getOrNull(1)
                    ?.split(',')
                    ?.mapNotNull { it.trim().toLongOrNull(16) }
                    .orEmpty()
                if (sha == null && hashes.isEmpty()) null else ExcludedBannerSignature(sha, hashes)
            }
    }

    private fun matchesExcludedSignature(
        bytes: ByteArray,
        excluded: List<ExcludedBannerSignature>,
    ): Boolean {
        if (excluded.isEmpty() || bytes.isEmpty()) return false
        val sha = computeSha256Hex(bytes)
        if (excluded.any { it.sha256 != null && it.sha256 == sha }) {
            return true
        }
        val candidateHashes = computeComparisonHashes(bytes) ?: return false
        for (sig in excluded) {
            for (hA in candidateHashes) {
                for (hB in sig.hashes) {
                    if (java.lang.Long.bitCount(hA xor hB) <= VISUAL_SIMILARITY_MAX_HAMMING) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun computeSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun containsArtistToken(haystack: String, artistName: String): Boolean {
        val normH = stripAccents(haystack).lowercase()
        val normA = stripAccents(artistName).lowercase().trim()
        return normA.isNotEmpty() && normH.contains(normA)
    }

    private fun stripAccents(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun cleanArtistQuery(raw: String): String {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        if (lower.isBlank() ||
            lower == "artista desconocido" ||
            lower == "unknown artist" ||
            lower == "unknown" ||
            lower == "<unknown>" ||
            lower == "varios artistas" ||
            lower == "various artists"
        ) {
            return ""
        }
        return trimmed
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(feat\\.|ft\\.|with|con)\\s+.*$", RegexOption.IGNORE_CASE), "")
            .split(",", "&", "/")
            .firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: trimmed
    }

    private fun collectTheAudioDbUrls(
        artistName: String,
        portraitUrls: MutableSet<String>,
        bannerUrls: MutableSet<String>,
    ) {
        runCatching {
            val encoded = URLEncoder.encode(artistName, "UTF-8")
            val req = Request.Builder()
                .url("https://www.theaudiodb.com/api/v1/json/2/search.php?s=$encoded")
                .header("User-Agent", DESKTOP_UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val body = resp.body?.string() ?: return
                val artists = JSONObject(body).optJSONArray("artists") ?: return
                val targetNorm = normalizeArtistForMatch(artistName)
                val matchedObj = (0 until artists.length())
                    .asSequence()
                    .mapNotNull { artists.optJSONObject(it) }
                    .firstOrNull { candidate ->
                        val nameNorm = normalizeArtistForMatch(candidate.optString("strArtist"))
                        val altNorm = normalizeArtistForMatch(candidate.optString("strArtistAlternate"))
                        (targetNorm.isNotEmpty() && nameNorm == targetNorm) ||
                            (targetNorm.isNotEmpty() && altNorm == targetNorm)
                    }
                    ?: return
                listOf("strArtistThumb", "strArtistCutout").forEach { key ->
                    matchedObj.optString(key).trim().takeIf { it.startsWith("http") }?.let {
                        portraitUrls.add(it)
                    }
                }
                listOf(
                    "strArtistFanart",
                    "strArtistFanart2",
                    "strArtistFanart3",
                    "strArtistWideThumb",
                    "strArtistBanner",
                ).forEach { key ->
                    matchedObj.optString(key).trim().takeIf { it.startsWith("http") }?.let {
                        bannerUrls.add(it)
                    }
                }
            }
        }
    }

    private fun collectDeezerPortraitUrls(
        artistName: String,
        portraitUrls: MutableSet<String>,
    ) {
        runCatching {
            val encoded = URLEncoder.encode(artistName, "UTF-8")
            val req = Request.Builder()
                .url("https://api.deezer.com/search/artist?q=$encoded&limit=5")
                .header("User-Agent", DESKTOP_UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val body = resp.body?.string() ?: return
                val data = JSONObject(body).optJSONArray("data") ?: return
                val normalizedTarget = artistName.lowercase().trim()
                val candidates = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
                val best = candidates.firstOrNull {
                    it.optString("name").lowercase().trim() == normalizedTarget
                } ?: candidates.firstOrNull {
                    val n = it.optString("name").lowercase().trim()
                    n.contains(normalizedTarget) || normalizedTarget.contains(n)
                } ?: candidates.firstOrNull()
                if (best != null) {
                    listOf("picture_xl", "picture_big", "picture_medium").forEach { key ->
                        best.optString(key).trim()
                            .takeIf { it.startsWith("http") && !it.contains("/artist//") }
                            ?.let { portraitUrls.add(it) }
                    }
                }
            }
        }
    }

    private fun toWallpaperAccessSlug(raw: String): String {
        return stripAccents(raw)
            .lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), " ")
            .trim()
            .replace(Regex("[\\s-]+"), "-")
            .trim('-')
    }

    private fun collectWallpaperAccessBannerUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        artistFilter: String? = null,
    ) {
        val slug = toWallpaperAccessSlug(query)
        if (slug.isBlank()) return

        val horizontalHits = LinkedHashSet<String>()
        val unknownAspectHits = LinkedHashSet<String>()

        fun parseWallpaperAccessPage(pageUrl: String) {
            runCatching {
                val req = Request.Builder()
                    .url(pageUrl)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9,es;q=0.8")
                    .header("Referer", "https://wallpaperaccess.com/")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string() ?: return@use
                    val fullImgRegex = Regex(
                        """(?:https?:)?(?://wallpaperaccess\.com)?(/full/[a-zA-Z0-9._-]+?\.(?:jpg|jpeg|png|webp))""",
                        RegexOption.IGNORE_CASE,
                    )
                    val dimRegex = Regex("""(\d{3,4})\s*[x×]\s*(\d{3,4})""", RegexOption.IGNORE_CASE)

                    for (match in fullImgRegex.findAll(html)) {
                        if (horizontalHits.size + unknownAspectHits.size >= limit * 2) break
                        val path = match.groupValues[1]
                        val fullUrl = "https://wallpaperaccess.com$path"
                        if (isJunkImageUrl(fullUrl)) continue

                        val start = (match.range.first - 180).coerceAtLeast(0)
                        val end = (match.range.last + 220).coerceAtMost(html.length)
                        val snippet = html.substring(start, end)
                        val dimMatch = dimRegex.find(snippet)
                        if (dimMatch != null) {
                            val w = dimMatch.groupValues[1].toIntOrNull() ?: 0
                            val h = dimMatch.groupValues[2].toIntOrNull() ?: 0
                            if (w > 0 && h > 0) {
                                if (w >= h * 1.15f && w >= 480) {
                                    horizontalHits.add(fullUrl)
                                }
                                // Skip explicitly vertical phone wallpapers (h > w)
                                continue
                            }
                        }
                        unknownAspectHits.add(fullUrl)
                    }
                }
            }
        }

        // 1) Direct slug URL requested: https://wallpaperaccess.com/nombre-del-artista
        parseWallpaperAccessPage("https://wallpaperaccess.com/$slug")

        // 2) If direct slug didn't yield horizontal hits, try desktop suffix or WallpaperAccess search
        if (horizontalHits.isEmpty() && unknownAspectHits.size < 4) {
            parseWallpaperAccessPage("https://wallpaperaccess.com/$slug-desktop")
        }
        if (horizontalHits.isEmpty() && unknownAspectHits.size < 4) {
            runCatching {
                val searchUrl = "https://wallpaperaccess.com/search?q=${URLEncoder.encode(query, "UTF-8")}"
                val req = Request.Builder()
                    .url(searchUrl)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Referer", "https://wallpaperaccess.com/")
                    .get()
                    .build()
                val candidateSlugs = LinkedHashSet<String>()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string() ?: return@use
                    val linkRegex = Regex("""href=["'](/[a-z0-9-]+)["']""", RegexOption.IGNORE_CASE)
                    val blockedPaths = setOf(
                        "/search", "/about", "/contact", "/privacy", "/terms",
                        "/dmca", "/login", "/register", "/cat",
                    )
                    for (m in linkRegex.findAll(html)) {
                        val rel = m.groupValues[1].lowercase()
                        if (rel in blockedPaths || rel.startsWith("/cat/") || rel.startsWith("/full/")) continue
                        val slugName = rel.removePrefix("/").replace('-', ' ')
                        if (artistFilter == null || matchesAllArtistTokens(slugName, artistFilter)) {
                            candidateSlugs.add("https://wallpaperaccess.com$rel")
                            if (candidateSlugs.size >= 2) break
                        }
                    }
                }
                candidateSlugs.forEach { pageUrl ->
                    if (horizontalHits.size + unknownAspectHits.size < limit) {
                        parseWallpaperAccessPage(pageUrl)
                    }
                }
            }
        }

        var added = 0
        for (url in horizontalHits) {
            if (added >= limit) break
            if (target.add(url)) added++
        }
        for (url in unknownAspectHits) {
            if (added >= limit) break
            if (target.add(url)) added++
        }
    }

    private fun collectPinterestHorizontalBannerUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        artistFilter: String? = null,
    ) {
        val searchQueries = listOf(
            "$query fotos horizontal",
            "fotos horizontal $query",
        )
        val landscapeHits = LinkedHashSet<String>()
        val unknownAspectHits = LinkedHashSet<String>()

        val pinImgRegex = Regex(
            """https?(?::|%3A)(?://|\\/|\\u002f|\\x2f)i\.pinimg\.com(?:/|\\/|\\u002f|\\x2f)[^"'\s<>\\]+?\.(?:jpg|jpeg|png|webp)""",
            RegexOption.IGNORE_CASE,
        )
        val widthRegex = Regex(""""width"\s*:\s*(\d{2,5})""")
        val heightRegex = Regex(""""height"\s*:\s*(\d{2,5})""")

        fun collectPinUrlsFromPayload(payload: String) {
            for (match in pinImgRegex.findAll(payload)) {
                if (landscapeHits.size + unknownAspectHits.size >= limit * 2) break
                val rawUrl = unescapeMatchedUrl(match.value)
                if (isJunkImageUrl(rawUrl)) continue
                val start = (match.range.first - 140).coerceAtLeast(0)
                val end = (match.range.last + 180).coerceAtMost(payload.length)
                val snippet = payload.substring(start, end)
                val w = widthRegex.find(snippet)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val h = heightRegex.find(snippet)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                if (w > 0 && h > 0) {
                    if (w >= h * 1.15f && w >= 400) {
                        addPinterestImageWithUpgrades(rawUrl, landscapeHits)
                    }
                    // Skip vertical/square pins upfront when dimensions are known
                    continue
                }
                addPinterestImageWithUpgrades(rawUrl, unknownAspectHits)
            }
        }

        // 1) Direct Pinterest search resource JSON & HTML search page
        for (searchQuery in searchQueries) {
            if (landscapeHits.size + unknownAspectHits.size >= limit) break
            val encoded = URLEncoder.encode(searchQuery, "UTF-8")
            runCatching {
                val dataParam = JSONObject()
                    .put(
                        "options",
                        JSONObject()
                            .put("query", searchQuery)
                            .put("scope", "pins")
                            .put("page_size", 25),
                    )
                    .put("context", JSONObject())
                    .toString()
                val ajaxUrl =
                    "https://www.pinterest.com/resource/BaseSearchResource/get/?source_url=${
                        URLEncoder.encode("/search/pins/?q=$encoded", "UTF-8")
                    }&data=${URLEncoder.encode(dataParam, "UTF-8")}"
                val req = Request.Builder()
                    .url(ajaxUrl)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "application/json, text/javascript, */*; q=0.01")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Referer", "https://www.pinterest.com/")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    collectPinUrlsFromPayload(body)
                }
            }
            if (landscapeHits.size < 4) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://www.pinterest.com/search/pins/?q=$encoded&rs=typed")
                        .header("User-Agent", DESKTOP_UA)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                        .header("Referer", "https://www.pinterest.com/")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val html = resp.body?.string() ?: return@use
                        collectPinUrlsFromPayload(html)
                    }
                }
            }
        }

        // 2) Wide-filtered search scoped specifically to Pinterest when direct scraping needs backup
        if (landscapeHits.size + unknownAspectHits.size < limit) {
            collectBingImageUrls(
                query = "site:pinterest.com \"fotos horizontal\" $query",
                target = unknownAspectHits,
                limit = limit,
                wideOnly = true,
                artistFilter = artistFilter,
            )
            if (unknownAspectHits.size < 6) {
                collectDuckDuckGoImageUrls(
                    query = "site:pinterest.com fotos horizontal $query",
                    target = unknownAspectHits,
                    limit = limit,
                    preferLandscape = true,
                    artistFilter = artistFilter,
                )
            }
        }

        var added = 0
        for (url in landscapeHits) {
            if (added >= limit) break
            if (target.add(url)) added++
        }
        for (url in unknownAspectHits) {
            if (added >= limit) break
            if (target.add(url)) added++
        }
    }

    private fun collectWallhavenBannerUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        artistFilter: String? = null,
    ) {
        runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val apiUrl =
                "https://wallhaven.cc/api/v1/search?q=$encoded&ratios=16x9,16x10,21x9&purity=100&sorting=relevance"
            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string() ?: return@use
                val data = JSONObject(body).optJSONArray("data") ?: return@use
                var added = 0
                for (i in 0 until data.length()) {
                    if (added >= limit) break
                    val item = data.optJSONObject(i) ?: continue
                    val w = item.optInt("dimension_x", 0)
                    val h = item.optInt("dimension_y", 0)
                    if (w <= 0 || h <= 0 || w < h * 1.15f) continue
                    val path = item.optString("path").trim()
                    if (!path.startsWith("http") || isJunkImageUrl(path)) continue
                    val categoryUrl = item.optString("url")
                    if (artistFilter != null &&
                        !matchesAllArtistTokens("$path $categoryUrl", artistFilter) &&
                        i > 5
                    ) {
                        continue
                    }
                    if (target.add(path)) added++
                }
            }
        }
    }

    private fun collectWikimediaCommonsHorizontalUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        artistFilter: String? = null,
    ) {
        runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val apiUrl =
                "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=12&prop=imageinfo&iiprop=url|size|mime&format=json"
            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", DESKTOP_UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val pages = JSONObject(resp.body?.string().orEmpty())
                    .optJSONObject("query")
                    ?.optJSONObject("pages")
                    ?: return@use
                var added = 0
                val keys = pages.keys()
                while (keys.hasNext() && added < limit) {
                    val page = pages.optJSONObject(keys.next()) ?: continue
                    val title = page.optString("title")
                    if (artistFilter != null && !matchesAllArtistTokens(title, artistFilter)) continue
                    val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                    val mime = info.optString("mime").lowercase()
                    if (!mime.startsWith("image/") || mime.contains("svg") || mime.contains("gif")) continue
                    val w = info.optInt("width", 0)
                    val h = info.optInt("height", 0)
                    if (w < 600 || h <= 0 || w < h * 1.15f) continue
                    val url = info.optString("url").trim()
                    if (url.startsWith("http") && !isJunkImageUrl(url) && target.add(url)) {
                        added++
                    }
                }
            }
        }
    }

    private fun normalizeArtistForMatch(raw: String): String {
        return stripAccents(raw)
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun matchesAllArtistTokens(haystack: String, artistName: String?): Boolean {
        val cleanArtist = artistName?.let(::normalizeArtistForMatch).orEmpty()
        if (cleanArtist.isEmpty()) return true
        val normHaystack = normalizeArtistForMatch(haystack)
        if (normHaystack.contains(cleanArtist)) return true
        val tokens = cleanArtist.split(" ").filter { it.length >= 2 }
        return tokens.isNotEmpty() && tokens.all { token ->
            Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(normHaystack)
        }
    }

    private fun collectBingImageUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        wideOnly: Boolean = false,
        artistFilter: String? = null,
    ) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val wideFilter = if (wideOnly) "&qft=+filterui:aspect-wide" else ""
        val endpoints = listOf(
            "https://www.bing.com/images/async?q=$encoded$wideFilter&first=1&count=28&adlt=moderate",
            "https://www.bing.com/images/search?q=$encoded$wideFilter&form=HDRSC2&first=1",
        )
        val murlWithTitleRegex = Regex(
            """(?:murl|mediaurl)(?:&quot;|"|\\")?\s*[:=]\s*(?:&quot;|"|\\")?(https?://(?:(?!&quot;)[^"\\\s<>])+)(?:&quot;|"|\\")?([^}]{0,260})""",
            RegexOption.IGNORE_CASE,
        )

        val matchedArtist = LinkedHashSet<String>()
        val otherResults = LinkedHashSet<String>()
        for (endpoint in endpoints) {
            if (matchedArtist.size + otherResults.size >= limit * 2) break
            runCatching {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string() ?: return@use
                    for (match in murlWithTitleRegex.findAll(html)) {
                        if (matchedArtist.size + otherResults.size >= limit * 3) break
                        val url = unescapeMatchedUrl(match.groupValues[1])
                        if (isJunkImageUrl(url)) continue
                        val contextSnippet = unescapeMatchedUrl(match.groupValues[2])
                        if (artistFilter != null &&
                            matchesAllArtistTokens("$url $contextSnippet", artistFilter)
                        ) {
                            matchedArtist.add(url)
                        } else {
                            otherResults.add(url)
                        }
                    }
                }
            }
        }

        val ordered = if (artistFilter != null) {
            matchedArtist.toList() + otherResults.toList()
        } else {
            otherResults.toList()
        }

        var added = 0
        for (url in ordered) {
            if (added >= limit) break
            if (url.contains("pinimg.com", ignoreCase = true)) {
                if (addPinterestImageWithUpgrades(url, target)) added++
            } else if (target.add(url)) {
                added++
            }
        }
    }

    private fun collectDuckDuckGoImageUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        preferLandscape: Boolean = false,
        artistFilter: String? = null,
    ) {
        runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val initReq = Request.Builder()
                .url("https://duckduckgo.com/?q=$encoded&iax=images&ia=images")
                .header("User-Agent", DESKTOP_UA)
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .get()
                .build()
            val html = client.newCall(initReq).execute().use { resp ->
                if (!resp.isSuccessful) return
                resp.body?.string() ?: return
            }
            val vqdMatch = Regex("""vqd=['"]?([0-9-]+)['"]?""").find(html) ?: return
            val vqd = vqdMatch.groupValues[1]
            val jsonUrl = "https://duckduckgo.com/i.js?l=wt-wt&o=json&q=$encoded&vqd=$vqd&f=,,,,,&p=1"
            val jsonReq = Request.Builder()
                .url(jsonUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://duckduckgo.com/")
                .header("Accept", "application/json")
                .get()
                .build()
            val body = client.newCall(jsonReq).execute().use { resp ->
                if (!resp.isSuccessful) return
                resp.body?.string() ?: return
            }
            val results = JSONObject(body).optJSONArray("results") ?: return
            data class DdgCandidate(
                val url: String,
                val width: Int,
                val height: Int,
                val artistMatched: Boolean,
            )
            val candidates = (0 until results.length()).mapNotNull { i ->
                val obj = results.optJSONObject(i) ?: return@mapNotNull null
                val imgUrl = obj.optString("image").trim()
                if (!imgUrl.startsWith("http") || isJunkImageUrl(imgUrl)) return@mapNotNull null
                val title = obj.optString("title")
                val pageUrl = obj.optString("url")
                val isArtistMatch = artistFilter == null ||
                    matchesAllArtistTokens("$title $pageUrl $imgUrl", artistFilter)
                DdgCandidate(
                    url = imgUrl,
                    width = obj.optInt("width", 0),
                    height = obj.optInt("height", 0),
                    artistMatched = isArtistMatch,
                )
            }
            val ordered = if (preferLandscape) {
                val wideHighResMatched = candidates.filter {
                    it.artistMatched && it.width >= 480 && it.height > 0 && it.width >= it.height * 1.15f
                }
                val wideHighResOther = candidates.filter {
                    !it.artistMatched && it.width >= 480 && it.height > 0 && it.width >= it.height * 1.15f
                }
                val wideOtherMatched = candidates.filter {
                    it.artistMatched && it.width > 0 && it.height > 0 && it.width >= it.height * 1.15f && it.width < 480
                }
                val unknownDimMatched = candidates.filter {
                    it.artistMatched && (it.width <= 0 || it.height <= 0)
                }
                val remaining = candidates.filterNot {
                    it in wideHighResMatched || it in wideHighResOther || it in wideOtherMatched || it in unknownDimMatched
                }
                (wideHighResMatched + wideOtherMatched + unknownDimMatched + wideHighResOther + remaining)
                    .map { it.url }
            } else {
                candidates.sortedByDescending { it.artistMatched }.map { it.url }
            }
            var added = 0
            for (url in ordered) {
                if (added >= limit) break
                if (url.contains("pinimg.com", ignoreCase = true)) {
                    if (addPinterestImageWithUpgrades(url, target)) added++
                } else if (target.add(url)) {
                    added++
                }
            }
        }
    }

    private fun addPinterestImageWithUpgrades(
        rawUrl: String,
        target: MutableSet<String>,
    ): Boolean {
        if (isJunkImageUrl(rawUrl)) return false
        val httpsUrl = if (rawUrl.startsWith("http://", ignoreCase = true)) {
            "https://${rawUrl.substring(7)}"
        } else {
            rawUrl
        }
        val upgraded736 = httpsUrl
            .replace("/236x/", "/736x/")
            .replace("/474x/", "/736x/")
            .replace("/564x/", "/736x/")
        var addedAny = target.add(upgraded736)
        if (upgraded736 != httpsUrl) {
            addedAny = target.add(httpsUrl) || addedAny
        }
        return addedAny
    }

    private fun unescapeMatchedUrl(raw: String): String {
        return raw
            .replace("\\u003d", "=", ignoreCase = true)
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("\\u002f", "/", ignoreCase = true)
            .replace("\\x3d", "=", ignoreCase = true)
            .replace("\\x26", "&", ignoreCase = true)
            .replace("\\x2f", "/", ignoreCase = true)
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()
    }

    private fun isJunkImageUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        return lower.contains("google.com") ||
            lower.contains("gstatic.com") ||
            lower.contains("googleusercontent.com") ||
            lower.contains("ggpht.com") ||
            lower.contains("bing.com/th?") ||
            lower.contains("favicon") ||
            lower.contains("logo") ||
            lower.contains("placeholder") ||
            lower.contains("default_profile") ||
            lower.contains("/75x75") ||
            lower.contains("/30x30") ||
            lower.contains("/avatars/")
    }

    private fun collectWikipediaImageUrls(
        artistName: String,
        portraitUrls: MutableSet<String>,
        bannerUrls: MutableSet<String>,
    ) {
        val tokens = artistName.lowercase().split(" ").filter { it.length >= 3 }
        val queries = listOf(
            "https://es.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${URLEncoder.encode("$artistName cantante", "UTF-8")}&gsrlimit=3&prop=pageimages&piprop=thumbnail|original&pithumbsize=1200&format=json",
            "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${URLEncoder.encode("$artistName musician", "UTF-8")}&gsrlimit=3&prop=pageimages&piprop=thumbnail|original&pithumbsize=1200&format=json",
        )
        queries.forEach { apiUrl ->
            runCatching {
                val req = Request.Builder()
                    .url(apiUrl)
                    .header("User-Agent", DESKTOP_UA)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val pages = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("query")
                        ?.optJSONObject("pages")
                        ?: return@use
                    val keys = pages.keys()
                    while (keys.hasNext()) {
                        val page = pages.optJSONObject(keys.next()) ?: continue
                        val title = page.optString("title")
                        if (!matchesAllArtistTokens(title, artistName)) continue
                        val thumb = page.optJSONObject("thumbnail")
                        val original = page.optJSONObject("original")
                        val thumbSrc = thumb?.optString("source")?.takeIf { it.startsWith("http") }
                        val origSrc = original?.optString("source")?.takeIf { it.startsWith("http") }
                        val w = original?.optInt("width") ?: thumb?.optInt("width") ?: 0
                        val h = original?.optInt("height") ?: thumb?.optInt("height") ?: 0
                        val chosen = thumbSrc ?: origSrc ?: continue
                        if (chosen.endsWith(".svg", ignoreCase = true)) continue
                        if (w > 0 && h > 0 && w >= h * 1.15f) {
                            bannerUrls.add(chosen)
                        } else {
                            portraitUrls.add(chosen)
                        }
                    }
                }
            }
        }
    }

    private fun collectGoogleImageUrls(
        query: String,
        target: MutableSet<String>,
        limit: Int,
        wideOnly: Boolean = false,
        artistFilter: String? = null,
    ) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val wideParam = if (wideOnly) "&tbs=iar:w" else ""
        val endpoints = listOf(
            "https://www.google.com/search?q=$encoded&udm=2$wideParam&hl=es",
            "https://www.google.com/search?q=$encoded&tbm=isch$wideParam&hl=es",
        )
        val urlRegex = Regex(
            """https?(?::|%3A)(?://|\\/|\\u002f|\\x2f)[^"'\s<>]+?\.(?:jpg|jpeg|png|webp)(?:\?[^"'\s<>]*)?""",
            RegexOption.IGNORE_CASE,
        )
        val matchedArtist = LinkedHashSet<String>()
        val otherResults = LinkedHashSet<String>()
        for (endpoint in endpoints) {
            if (matchedArtist.size + otherResults.size >= limit * 2) break
            runCatching {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string() ?: return@use
                    for (match in urlRegex.findAll(html)) {
                        if (matchedArtist.size + otherResults.size >= limit * 3) break
                        val rawUrl = unescapeMatchedUrl(match.value)
                        if (isJunkImageUrl(rawUrl)) continue
                        val start = (match.range.first - 140).coerceAtLeast(0)
                        val end = (match.range.last + 220).coerceAtMost(html.length)
                        val snippet = unescapeMatchedUrl(html.substring(start, end))
                        if (artistFilter != null &&
                            matchesAllArtistTokens("$rawUrl $snippet", artistFilter)
                        ) {
                            matchedArtist.add(rawUrl)
                        } else {
                            otherResults.add(rawUrl)
                        }
                    }
                }
            }
        }
        val ordered = if (artistFilter != null) {
            matchedArtist.toList() + otherResults.toList()
        } else {
            otherResults.toList()
        }
        var added = 0
        for (rawUrl in ordered) {
            if (added >= limit) break
            if (rawUrl.contains("pinimg.com", ignoreCase = true)) {
                if (addPinterestImageWithUpgrades(rawUrl, target)) added++
            } else if (target.add(rawUrl)) {
                added++
            }
        }
    }

    private fun downloadBoundedImage(url: String): ByteArray? {
        return runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "image/jpeg,image/png,image/webp,image/*;q=0.8")
            if (url.contains("pinimg.com", ignoreCase = true)) {
                reqBuilder.header("Referer", "https://www.pinterest.com/")
            } else if (url.contains("wallpaperaccess.com", ignoreCase = true)) {
                reqBuilder.header("Referer", "https://wallpaperaccess.com/")
            }
            val req = reqBuilder
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.startsWith("text/") ||
                    contentType.contains("json") ||
                    contentType.contains("javascript") ||
                    contentType.contains("svg")
                ) {
                    return@runCatching null
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > MAX_SOURCE_IMAGE_BYTES) return@runCatching null
                val stream = resp.body?.byteStream() ?: return@runCatching null
                readBoundedStream(stream, MAX_SOURCE_IMAGE_BYTES)
            }
        }.getOrNull()
    }

    private fun readBoundedStream(stream: java.io.InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16_384)
        var total = 0L
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return null
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray().takeIf { it.size >= 1024 }
    }

    /**
     * Returns (compressedJpegBytes, faceDetected).
     */
    private fun processAvatarWithFaceDetection(rawBytes: ByteArray): Pair<ByteArray, Boolean>? {
        val bitmap = decodeSampledBitmap(rawBytes, maxDim = 640) ?: return null
        return try {
            val oriented = applyExifOrientation(rawBytes, bitmap)
            val w = oriented.width
            val h = oriented.height
            if (w < 140 || h < 140) {
                if (oriented !== bitmap) oriented.recycle()
                return null
            }

            // FaceDetector requires RGB_565 bitmap with even width
            val evenW = (w / 2) * 2
            val faceScanBmp = if (evenW >= 2) {
                val scaledMax = 400f
                val scale = min(1f, scaledMax / max(w, h).toFloat())
                val sw = ((w * scale).roundToInt() / 2) * 2
                val sh = (h * scale).roundToInt().coerceAtLeast(2)
                if (sw >= 2) {
                    val resized = Bitmap.createScaledBitmap(oriented, sw, sh, true)
                    val rgb565 = resized.copy(Bitmap.Config.RGB_565, false)
                    if (resized !== oriented) resized.recycle()
                    rgb565
                } else {
                    null
                }
            } else {
                null
            }

            var faceCenterX: Float? = null
            var faceCenterY: Float? = null
            var faceDetected = false

            if (faceScanBmp != null) {
                val faces = arrayOfNulls<FaceDetector.Face>(3)
                val count = runCatching {
                    FaceDetector(faceScanBmp.width, faceScanBmp.height, 3).findFaces(faceScanBmp, faces)
                }.getOrDefault(0)
                if (count > 0) {
                    val bestFace = faces.take(count).filterNotNull().maxByOrNull { it.eyesDistance() }
                    if (bestFace != null && bestFace.confidence() >= 0.35f) {
                        val pt = PointF()
                        bestFace.getMidPoint(pt)
                        faceCenterX = (pt.x / faceScanBmp.width) * w
                        faceCenterY = (pt.y / faceScanBmp.height) * h
                        faceDetected = true
                    }
                }
                faceScanBmp.recycle()
            }

            val cropSize = min(w, h)
            val cropLeft: Int
            val cropTop: Int
            if (faceCenterX != null && faceCenterY != null) {
                cropLeft = (faceCenterX - cropSize / 2f).roundToInt().coerceIn(0, w - cropSize)
                cropTop = (faceCenterY - cropSize * 0.45f).roundToInt().coerceIn(0, h - cropSize)
            } else {
                cropLeft = ((w - cropSize) / 2f).roundToInt().coerceIn(0, w - cropSize)
                // Slight upper bias for portrait photos so heads aren't cropped
                cropTop = ((h - cropSize) * 0.25f).roundToInt().coerceIn(0, h - cropSize)
            }

            val cropped = Bitmap.createBitmap(oriented, cropLeft, cropTop, cropSize, cropSize)
            val targetSize = min(cropSize, 420)
            val finalBmp = if (cropped.width != targetSize) {
                Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
            } else {
                cropped
            }

            val compressed = compressBitmapToLimit(finalBmp, MAX_AVATAR_OUTPUT_BYTES)
            if (finalBmp !== cropped) finalBmp.recycle()
            if (cropped !== oriented) cropped.recycle()
            if (oriented !== bitmap) oriented.recycle()

            compressed?.let { it to faceDetected }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private data class ProcessedBanner(
        val bytes: ByteArray,
        val isLandscape: Boolean,
        val width: Int,
    )

    private fun processBannerImage(
        rawBytes: ByteArray,
        allowAnyAspect: Boolean = true,
    ): ProcessedBanner? {
        val bitmap = decodeSampledBitmap(rawBytes, maxDim = 1440) ?: return null
        return try {
            val oriented = applyExifOrientation(rawBytes, bitmap)
            val w = oriented.width
            val h = oriented.height
            if (w < 260 || h < 160) {
                if (oriented !== bitmap) oriented.recycle()
                return null
            }

            val isLandscape = w >= h * 1.15f
            if (!allowAnyAspect && !isLandscape) {
                if (oriented !== bitmap) oriented.recycle()
                return null
            }

            // If vertical/square image is used as banner, crop a crisp 16:10 slice biased upward
            val cropped = if (w < h * 1.05f) {
                val targetH = (w / 1.45f).roundToInt().coerceIn(160, h)
                val cropTop = ((h - targetH) * 0.28f).roundToInt().coerceIn(0, h - targetH)
                Bitmap.createBitmap(oriented, 0, cropTop, w, targetH)
            } else {
                oriented
            }

            val maxBannerWidth = 1440
            val finalBmp = if (cropped.width > maxBannerWidth) {
                val scaledH = ((cropped.height.toFloat() / cropped.width) * maxBannerWidth).roundToInt().coerceAtLeast(160)
                Bitmap.createScaledBitmap(cropped, maxBannerWidth, scaledH, true)
            } else {
                cropped
            }

            val compressed = compressBitmapToLimit(finalBmp, MAX_BANNER_OUTPUT_BYTES)
            val finalWidth = finalBmp.width
            if (finalBmp !== cropped) finalBmp.recycle()
            if (cropped !== oriented) cropped.recycle()
            if (oriented !== bitmap) oriented.recycle()

            compressed?.let { ProcessedBanner(bytes = it, isLandscape = isLandscape, width = finalWidth) }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val largest = max(bounds.outWidth, bounds.outHeight)
        while (largest / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun applyExifOrientation(rawBytes: ByteArray, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun compressBitmapToLimit(bitmap: Bitmap, maxBytes: Int): ByteArray? {
        var quality = 86
        var output: ByteArray
        while (true) {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            output = baos.toByteArray()
            if (output.size <= maxBytes || quality <= 50) {
                break
            }
            quality -= 8
        }
        return output.takeIf { it.isNotEmpty() && it.size <= MAX_SOURCE_IMAGE_BYTES }
    }

    private fun normalizeUrlKey(url: String): String {
        return runCatching {
            val parsed = Uri.parse(url)
            val host = parsed.host?.lowercase().orEmpty().removePrefix("www.")
            val segments = parsed.pathSegments
            val tail = segments.takeLast(2).joinToString("/").lowercase()
            "$host/$tail"
        }.getOrElse { url.substringBefore('?').lowercase() }
    }

    private fun computeComparisonHashes(bytes: ByteArray): List<Long>? {
        val decoded = decodeSampledBitmap(bytes, maxDim = 128) ?: return null
        val oriented = applyExifOrientation(bytes, decoded)
        return try {
            val w = oriented.width
            val h = oriented.height
            if (w < 16 || h < 16) return null

            val hashes = ArrayList<Long>(5)
            computeDifferenceHash9x8(oriented)?.let { hashes.add(it) }

            if (w > h * 1.1f) {
                val cropSize = h
                val positions = listOf(0, (w - cropSize) / 2, w - cropSize)
                for (left in positions) {
                    val crop = Bitmap.createBitmap(oriented, left.coerceAtLeast(0), 0, cropSize, cropSize)
                    computeDifferenceHash9x8(crop)?.let { hashes.add(it) }
                    if (crop !== oriented) crop.recycle()
                }
            } else if (h > w * 1.1f) {
                val cropSize = w
                val positions = listOf(0, ((h - cropSize) * 0.3f).roundToInt(), (h - cropSize) / 2)
                for (top in positions) {
                    val crop = Bitmap.createBitmap(oriented, 0, top.coerceIn(0, h - cropSize), cropSize, cropSize)
                    computeDifferenceHash9x8(crop)?.let { hashes.add(it) }
                    if (crop !== oriented) crop.recycle()
                }
            }
            hashes.takeIf { it.isNotEmpty() }
        } finally {
            if (oriented !== decoded && !oriented.isRecycled) oriented.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    private fun computeDifferenceHash9x8(bitmap: Bitmap): Long? {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        return try {
            val pixels = IntArray(72)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            val luma = IntArray(72)
            var sum = 0
            for (i in 0 until 72) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val y = (299 * r + 587 * g + 114 * b) / 1000
                luma[i] = y
                sum += y
            }
            val mean = sum / 72.0
            var varianceSum = 0.0
            for (i in 0 until 72) {
                val diff = luma[i] - mean
                varianceSum += diff * diff
            }
            if (varianceSum / 72.0 < 36.0) return null

            var hash = 0L
            var bit = 0
            for (row in 0 until 8) {
                val rowOffset = row * 9
                for (col in 0 until 8) {
                    if (luma[rowOffset + col] > luma[rowOffset + col + 1]) {
                        hash = hash or (1L shl bit)
                    }
                    bit++
                }
            }
            hash
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }

    companion object {
        // 10 MB = 10 * 1024 * 1024 bytes
        private const val MAX_SOURCE_IMAGE_BYTES = 10_485_760L
        private const val MAX_CUSTOM_GALLERY_READ_BYTES = 20_971_520L // 20 MB stream safety cap before downscaling
        private const val MAX_AVATAR_OUTPUT_BYTES = 85_000
        private const val MAX_BANNER_OUTPUT_BYTES = 420_000
        private const val VISUAL_SIMILARITY_MAX_HAMMING = 6
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
