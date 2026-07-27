package ir.sectstream.core.model

import ir.sectstream.core.common.JsonValue
import ir.sectstream.core.common.MiniJson

/**
 * A single playable/downloadable rendition of an episode or movie.
 *
 * [url] is treated as a temporary, possibly signed secret: it is never logged, never placed on
 * the clipboard automatically, and never included in diagnostics. See [ir.sectstream.core.common.Redaction].
 */
public data class QualityOption(
    /** User-facing label exactly as the source provides it, e.g. "1080p". */
    public val label: String,
    /** Opaque, temporary media URL. */
    public val url: String,
    /** Whether the source marked this rendition as its default. */
    public val isDefault: Boolean,
    /** MIME type when the source supplied one; null otherwise. Never guessed. */
    public val mimeType: String?,
    /** Size in bytes when the source supplied one; null otherwise. Never guessed. */
    public val sizeBytes: Long?,
    /** Normalised vertical resolution parsed from the label, or null when not derivable. */
    public val heightPx: Int?,
) {
    /** Redacted rendering; [toString] is overridden so an accidental log call cannot leak the URL. */
    override fun toString(): String =
        "QualityOption(label=$label, isDefault=$isDefault, mime=$mimeType, size=$sizeBytes, url=«حذف‌شده»)"
}

/** Outcome of decoding a player payload. Failure is typed, never an empty list. */
public sealed interface QualityDecodeResult {
    public data class Success(val options: List<QualityOption>) : QualityDecodeResult

    /** The payload was well-formed but advertised no playable rendition. */
    public data object NoQualities : QualityDecodeResult

    /** The source demanded authorization. Distinct from a parse failure. */
    public data object AuthorizationRequired : QualityDecodeResult

    public data class Failure(val reason: Reason) : QualityDecodeResult {
        public enum class Reason {
            EXPRESSION_NOT_FOUND,
            INVALID_BASE64,
            INVALID_JSON,
            NOT_A_JSON_ARRAY,
            NO_VALID_ENTRY,
        }
    }
}

/**
 * Decodes the player payload described in docs/SOURCE_CONTRACT.md section 5.
 *
 * NOTE ON VERIFICATION: the success-shape of this payload is CONTRACT-ONLY. The live source
 * gates it behind a login and the app must not bypass that gate, so these code paths are tested
 * against fixtures that are explicitly labelled synthetic. The authorization-gate path below is
 * tested against the real captured response string.
 */
public object QualityPayloadDecoder {

    /**
     * Bounded, anchored pattern for `qualityList = dmDecodeData("BASE64")`.
     *
     * Character classes are restricted to the Base64 alphabet and the length is bounded, so the
     * expression cannot backtrack catastrophically on hostile input.
     */
    private val EXPRESSION = Regex(
        """qualityList\s*=\s*dmDecodeData\(\s*["']([A-Za-z0-9+/=\s]{0,200000})["']\s*\)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Markers the source emits when playback requires a signed-in account.
     * The first entry is the verbatim body captured from the live endpoint on 2026-07-27.
     */
    private val AUTHORIZATION_MARKERS = listOf(
        "لینک پخش یافت نشد یا دسترسی مسدود است",
        "برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید",
        "ورود / ثبت‌نام",
        "/sign-in",
    )

    /** True when the response body is the source's authorization gate rather than a payload. */
    public fun isAuthorizationGate(body: String): Boolean =
        AUTHORIZATION_MARKERS.any { body.contains(it) }

    /**
     * Full decode pipeline.
     *
     * @param allowlist hosts permitted for media transport; entries pointing elsewhere are dropped.
     */
    public fun decode(body: String, allowlist: HostAllowlist): QualityDecodeResult {
        val match = EXPRESSION.find(body)
            ?: return if (isAuthorizationGate(body)) {
                QualityDecodeResult.AuthorizationRequired
            } else {
                QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.EXPRESSION_NOT_FOUND)
            }

        val base64 = match.groupValues[1].filterNot { it.isWhitespace() }
        if (base64.isEmpty()) {
            return QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.INVALID_BASE64)
        }

        val decoded = Base64Codec.decodeToUtf8OrNull(base64)
            ?: return QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.INVALID_BASE64)

        val json = MiniJson.parseOrNull(decoded)
            ?: return QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.INVALID_JSON)

        val array = (json as? JsonValue.Arr)
            ?: return QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.NOT_A_JSON_ARRAY)

        if (array.items.isEmpty()) return QualityDecodeResult.NoQualities

        val options = array.items.mapNotNull { item -> toOption(item, allowlist) }
        return when {
            options.isNotEmpty() -> QualityDecodeResult.Success(dedupeByLabel(options))
            else -> QualityDecodeResult.Failure(QualityDecodeResult.Failure.Reason.NO_VALID_ENTRY)
        }
    }

    private fun toOption(item: JsonValue, allowlist: HostAllowlist): QualityOption? {
        val obj = (item as? JsonValue.Obj) ?: return null
        val url = obj.entries["url"]?.asString?.trim().orEmpty()
        if (url.isEmpty()) return null

        // Scheme check, then host allowlist. Both are required before the URL is ever used.
        if (!UrlPolicy.hasAllowedScheme(url)) return null
        if (!allowlist.isEmpty() && !allowlist.allowsUrl(url)) return null

        val rawLabel = obj.entries["html"]?.asString
            ?: obj.entries["label"]?.asString
            ?: obj.entries["quality"]?.asString
        val label = QualityLabel.clean(rawLabel) ?: QualityLabel.UNKNOWN

        return QualityOption(
            label = label,
            url = url,
            isDefault = obj.entries["default"]?.asBoolean ?: false,
            // Never guessed: absent means null.
            mimeType = obj.entries["mime"]?.asString?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj.entries["type"]?.asString?.trim()?.takeIf { it.isNotEmpty() },
            sizeBytes = (obj.entries["size"] ?: obj.entries["filesize"])?.asLong?.takeIf { it > 0 },
            heightPx = QualityLabel.heightOf(label),
        )
    }

    /** Keeps the first entry per label, preserving source order (which conveys preference). */
    private fun dedupeByLabel(options: List<QualityOption>): List<QualityOption> {
        val seen = LinkedHashMap<String, QualityOption>()
        for (option in options) seen.putIfAbsent(option.label, option)
        return seen.values.toList()
    }
}

/** Helpers for user-facing quality labels. */
public object QualityLabel {
    public const val UNKNOWN: String = "نامشخص"

    private val HEIGHT = Regex("""(\d{3,4})\s*[pP]""")
    private val BARE_HEIGHT = Regex("""^\s*(\d{3,4})\s*$""")
    private val TAG = Regex("""<[^>]{0,200}>""")

    /** Strips HTML tags and whitespace from a source-provided label. */
    public fun clean(raw: String?): String? {
        if (raw == null) return null
        val text = TAG.replace(raw, " ")
            .replace('\u00A0', ' ')
            .trim()
            .replace(Regex("""\s{2,}"""), " ")
        return text.ifEmpty { null }
    }

    /** Vertical resolution implied by a label, or null when it cannot be derived. Never guessed. */
    public fun heightOf(label: String?): Int? {
        if (label.isNullOrBlank()) return null
        HEIGHT.find(label)?.let { return it.groupValues[1].toIntOrNull() }
        BARE_HEIGHT.find(label)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }
}

/**
 * Strict Base64 decoder.
 *
 * `java.util.Base64` is available on API 26+, but this project decodes attacker-influenced input
 * and needs a decoder that is (a) strict about invalid input, (b) testable without Android, and
 * (c) explicit about UTF-8. This implementation rejects malformed input by returning null.
 */
public object Base64Codec {

    private val ALPHABET = intArrayOf(-1).let {
        IntArray(128) { -1 }.apply {
            val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            chars.forEachIndexed { index, c -> this[c.code] = index }
            // Accept URL-safe variants transparently.
            this['-'.code] = 62
            this['_'.code] = 63
        }
    }

    /** Decodes Base64 to a UTF-8 string, or returns null when the input is not valid Base64. */
    public fun decodeToUtf8OrNull(input: String): String? {
        val bytes = decodeOrNull(input) ?: return null
        return try {
            bytes.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    public fun decodeOrNull(input: String): ByteArray? {
        val clean = input.filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return null

        val padding = clean.takeLastWhile { it == '=' }.length
        if (padding > 2) return null
        val body = clean.dropLast(padding)
        if (body.any { it.code >= 128 || ALPHABET[it.code] < 0 }) return null

        // Length must be a valid Base64 length; a remainder of 1 is impossible.
        val remainder = body.length % 4
        if (remainder == 1) return null
        if (padding > 0 && (body.length + padding) % 4 != 0) return null

        val outputLength = body.length * 3 / 4
        val out = ByteArray(outputLength)
        var buffer = 0
        var bits = 0
        var index = 0
        for (c in body) {
            buffer = (buffer shl 6) or ALPHABET[c.code]
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[index++] = ((buffer shr bits) and 0xFF).toByte()
            }
        }
        return if (index == outputLength) out else out.copyOf(index)
    }

    /** Encoding helper, used by tests and sidecar tooling. */
    public fun encode(bytes: ByteArray): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            sb.append(chars[(n shr 18) and 63]).append(chars[(n shr 12) and 63])
                .append(chars[(n shr 6) and 63]).append(chars[n and 63])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = (bytes[i].toInt() and 0xFF) shl 16
                sb.append(chars[(n shr 18) and 63]).append(chars[(n shr 12) and 63]).append("==")
            }
            2 -> {
                val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
                sb.append(chars[(n shr 18) and 63]).append(chars[(n shr 12) and 63])
                    .append(chars[(n shr 6) and 63]).append('=')
            }
        }
        return sb.toString()
    }

    public fun encodeUtf8(text: String): String = encode(text.toByteArray(Charsets.UTF_8))
}
