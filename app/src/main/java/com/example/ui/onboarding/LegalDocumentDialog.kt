package com.example.ui.onboarding

import android.content.Intent
import android.net.Uri
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.text.HtmlCompat
import com.example.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

const val SOUNDDECK_TERMS_URL = "https://iamjesusadrian1-cloud.github.io/Terminos-de-uso-SoundDeck/"
const val SOUNDDECK_PRIVACY_URL = "https://iamjesusadrian1-cloud.github.io/Pol-tica-de-privacidad-SoundDeck/"
private const val ALLOWED_LEGAL_HOST = "iamjesusadrian1-cloud.github.io"
private const val MAX_DOCUMENT_BYTES = 1024 * 1024 // 1 MB safety cap

data class LegalDocumentRequest(
    val title: String,
    val url: String,
)

private sealed interface LegalDocUiState {
    data object Loading : LegalDocUiState
    data class Loaded(val blocks: List<LegalDocBlock>) : LegalDocUiState
    data object Error : LegalDocUiState
}

private data class LegalDocBlock(
    val id: Int,
    val text: AnnotatedString,
    val isHeading: Boolean,
)

private val LegalHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

private val NON_CONTENT_TAG_REGEX = Regex(
    pattern = "<(head|script|style|noscript|svg|template)\\b[^>]*>.*?</\\1>",
    options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val COMMENT_REGEX = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
private val BODY_EXTRACT_REGEX = Regex(
    pattern = "<body\\b[^>]*>(.*?)</body>",
    options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val BLOCK_SPLIT_REGEX = Regex(
    pattern = "(?=<(?:h[1-6]|p|li|blockquote|div|section|article|header)\\b)",
    options = setOf(RegexOption.IGNORE_CASE),
)
private val HEADING_PREFIX_REGEX = Regex("^<h[1-6]\\b", setOf(RegexOption.IGNORE_CASE))
private val LIST_ITEM_PREFIX_REGEX = Regex("^<li\\b", setOf(RegexOption.IGNORE_CASE))

/**
 * Displays SoundDeck's Terms of Service or Privacy Policy inside a native Jetpack Compose
 * dialog fetched safely over HTTPS, avoiding Chromium WebView renderer process crashes.
 */
@Composable
fun LegalDocumentDialog(
    request: LegalDocumentRequest,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var uiState by remember(request.url) { mutableStateOf<LegalDocUiState>(LegalDocUiState.Loading) }
    var retryTrigger by remember(request.url) { mutableIntStateOf(0) }

    LaunchedEffect(request.url, retryTrigger) {
        uiState = LegalDocUiState.Loading
        uiState = fetchAndParseLegalDocument(request.url)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f)
                .testTag("legal_document_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF121418),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = request.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(request.url)),
                                )
                            }
                        },
                        modifier = Modifier.testTag("legal_dialog_open_external"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = stringResource(R.string.cd_legal_open_browser),
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("legal_dialog_close"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_legal_close),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                when (val state = uiState) {
                    LegalDocUiState.Loading -> {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF60A5FA),
                            trackColor = Color.White.copy(alpha = 0.12f),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }

                    LegalDocUiState.Error -> {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.10f)),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = Color(0xFF9EA5B2),
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.onboarding_legal_load_error),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFC0C6D0),
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = { retryTrigger++ },
                                modifier = Modifier.testTag("legal_dialog_retry"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.onboarding_legal_retry))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(request.url)),
                                        )
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.onboarding_legal_open_browser))
                            }
                        }
                    }

                    is LegalDocUiState.Loaded -> {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.10f)),
                        )
                        SelectionContainer(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("legal_document_content"),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(
                                    items = state.blocks,
                                    key = { it.id },
                                ) { block ->
                                    Text(
                                        text = block.text,
                                        style = if (block.isHeading) {
                                            MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 17.sp,
                                                lineHeight = 23.sp,
                                            )
                                        } else {
                                            MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 14.5.sp,
                                                lineHeight = 22.sp,
                                            )
                                        },
                                        fontWeight = if (block.isHeading) FontWeight.Bold else FontWeight.Normal,
                                        color = if (block.isHeading) Color.White else Color(0xFFD0D5DD),
                                    )
                                }

                                item(key = "legal_open_browser_footer") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(request.url)),
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(stringResource(R.string.onboarding_legal_open_browser))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun fetchAndParseLegalDocument(url: String): LegalDocUiState = withContext(Dispatchers.IO) {
    val parsedUri = runCatching { Uri.parse(url) }.getOrNull() ?: return@withContext LegalDocUiState.Error
    if (!parsedUri.scheme.equals("https", ignoreCase = true) ||
        !parsedUri.host.equals(ALLOWED_LEGAL_HOST, ignoreCase = true)
    ) {
        return@withContext LegalDocUiState.Error
    }

    val html = runCatching {
        val httpRequest = Request.Builder()
            .url(url)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        LegalHttpClient.newCall(httpRequest).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val finalHost = response.request.url.host
            if (!response.request.url.isHttps || !finalHost.equals(ALLOWED_LEGAL_HOST, ignoreCase = true)) {
                return@runCatching null
            }
            val body = response.body ?: return@runCatching null
            val bytes = body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOCUMENT_BYTES) return@runCatching null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
            String(bytes, Charsets.UTF_8)
        }
    }.getOrNull() ?: return@withContext LegalDocUiState.Error

    val blocks = parseHtmlToBlocks(html)
    if (blocks.isEmpty()) {
        LegalDocUiState.Error
    } else {
        LegalDocUiState.Loaded(blocks)
    }
}

private fun parseHtmlToBlocks(rawHtml: String): List<LegalDocBlock> {
    val cleaned = rawHtml
        .replace(COMMENT_REGEX, " ")
        .replace(NON_CONTENT_TAG_REGEX, " ")
    val bodyHtml = BODY_EXTRACT_REGEX.find(cleaned)?.groupValues?.getOrNull(1) ?: cleaned

    val rawChunks = bodyHtml.split(BLOCK_SPLIT_REGEX)
    val result = ArrayList<LegalDocBlock>(rawChunks.size)
    var previousNormalized = ""

    rawChunks.forEach { chunk ->
        val trimmedChunk = chunk.trim()
        if (trimmedChunk.isEmpty()) return@forEach

        val isHeading = HEADING_PREFIX_REGEX.containsMatchIn(trimmedChunk)
        val isListItem = LIST_ITEM_PREFIX_REGEX.containsMatchIn(trimmedChunk)
        val spanned = HtmlCompat.fromHtml(trimmedChunk, HtmlCompat.FROM_HTML_MODE_COMPACT)
        val plain = spanned.toString().replace('\u00A0', ' ').trim()
        if (plain.isEmpty()) return@forEach

        // Avoid duplicate blocks created by nested wrapper tags (e.g. <div><p>...)
        if (plain == previousNormalized) return@forEach
        // Skip empty container chunks that only carry the text of subsequent children
        if (plain.length > 600 && !isHeading && !trimmedChunk.lowercase().startsWith("<p")) {
            return@forEach
        }
        previousNormalized = plain

        val annotated = spannedToAnnotatedString(spanned, isListItem)
        result.add(
            LegalDocBlock(
                id = result.size,
                text = annotated,
                isHeading = isHeading,
            ),
        )
    }

    if (result.isEmpty()) {
        val fallbackSpanned = HtmlCompat.fromHtml(bodyHtml, HtmlCompat.FROM_HTML_MODE_COMPACT)
        val fallbackText = fallbackSpanned.toString().replace('\u00A0', ' ').trim()
        if (fallbackText.isNotEmpty()) {
            result.add(
                LegalDocBlock(
                    id = 0,
                    text = AnnotatedString(fallbackText),
                    isHeading = false,
                ),
            )
        }
    }

    return result
}

private fun spannedToAnnotatedString(spanned: Spanned, isListItem: Boolean): AnnotatedString {
    val raw = spanned.toString().replace('\u00A0', ' ')
    val leadingTrim = raw.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 } ?: 0
    val trailingTrim = raw.indexOfLast { !it.isWhitespace() }.takeIf { it >= 0 }?.plus(1) ?: raw.length
    if (leadingTrim >= trailingTrim) return AnnotatedString("")

    val trimmed = raw.substring(leadingTrim, trailingTrim)
    val prefix = if (isListItem && !trimmed.startsWith("•")) "• " else ""

    return buildAnnotatedString {
        append(prefix)
        append(trimmed)
        val offset = prefix.length - leadingTrim
        spanned.getSpans(0, spanned.length, Any::class.java).forEach { span ->
            val start = (spanned.getSpanStart(span) + offset).coerceIn(prefix.length, prefix.length + trimmed.length)
            val end = (spanned.getSpanEnd(span) + offset).coerceIn(start, prefix.length + trimmed.length)
            if (start >= end) return@forEach

            when (span) {
                is StyleSpan -> when (span.style) {
                    Typeface.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
                    Typeface.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                    Typeface.BOLD_ITALIC -> addStyle(
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
                        start,
                        end,
                    )
                }
                is URLSpan -> addStyle(
                    SpanStyle(
                        color = Color(0xFF60A5FA),
                        textDecoration = TextDecoration.Underline,
                    ),
                    start,
                    end,
                )
            }
        }
    }
}
