package cn.rommel.runscore

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class RunDraft(
    val date: LocalDate?,
    val clock: LocalTime?,
    val kilometers: String?,
    val seconds: Int?,
    val treadmill: Boolean
)

private val datePattern = Regex("""(20\d{2})\s*[/年.\-]\s*(\d{1,2})\s*[/月.\-]\s*(\d{1,2})日?""")
private val startPattern = Regex("""^\s*(\d{1,2})\s*:\s*([0-5]\d)(?!\s*:)""")
private val durationPattern = Regex("""(?<![\d:])(\d{1,2})\s*:\s*([0-5]\d)\s*:\s*([0-5]\d)(?!\d)""")
// Large numerals can pick up a stray dot from the smaller adjacent unit.
private val kmPattern = Regex("""(?<![\d.:/])(\d{1,3}(?:[.,]\d{1,3})?)[.,·]?\s*(?:公里|千米|km)(?!\s*/\s*h)""", RegexOption.IGNORE_CASE)
private val standaloneDistance = Regex("""(\d{1,3}[.,]\d{1,3})[.,·]?""")

fun parseScreenshot(text: String): RunDraft? {
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .replace(Regex("""(?<=[\u4e00-\u9fff])[ \t]+(?=[\u4e00-\u9fff])"""), "")
        .replace('。', '.')
    if (listOf("步行", "骑行", "健走", "游泳", "徒步").any { it in normalized }) return null
    val header = Regex("户外跑步|室内跑步|跑步机|户外跑|室内跑").find(normalized)
    // A phone clock in the status bar must never be used as a workout start.
    val stamp = datePattern.find(normalized)
    val date = stamp?.destructured?.let { (year, month, day) ->
        runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
    }
    val time = stamp?.let { startPattern.find(normalized.substring(it.range.last + 1)) }
        ?.destructured?.let { (h, m) -> runCatching { LocalTime.of(h.toInt(), m.toInt()) }.getOrNull() }
    val seconds = durationPattern.find(normalized)?.destructured?.let { (h, m, s) ->
        (h.toInt() * 3600 + m.toInt() * 60 + s.toInt()).takeIf { it in 1..86400 }
    }
    val distance = kmPattern.find(normalized)?.groupValues?.get(1)
        ?: normalized.lineSequence().mapNotNull {
            standaloneDistance.matchEntire(it.trim())?.groupValues?.get(1)
        }.singleOrNull()
    val km = distance?.replace(',', '.')?.takeIf { it.toDouble() in 0.001..999.999 }
    if (header == null && ("跑步" !in normalized || seconds == null || km == null)) return null
    if (km == null && seconds == null) return null
    return RunDraft(date, time, km, seconds, "室内" in normalized || "跑步机" in normalized)
}

private fun decodeScreenshot(context: Context, uri: Uri): Bitmap {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        inSampleSize = 1
    }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth in 1..20000 && options.outHeight in 1..20000)
    options.inJustDecodeBounds = false
    while (options.outWidth.toLong() * options.outHeight / options.inSampleSize / options.inSampleSize > 5_000_000L) {
        options.inSampleSize *= 2
    }
    return requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
}

suspend fun readScreenshot(context: Context, uri: Uri): RunDraft? {
    val bitmap = decodeScreenshot(context, uri)
    val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    return try {
        val text = suspendCancellableCoroutine<String> { continuation ->
            reader.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    val lines = result.textBlocks.flatMap { it.lines }
                        .sortedBy { it.boundingBox?.top }
                    continuation.resume(lines.joinToString("\n") { it.text })
                }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }
        parseScreenshot(text)
    } finally {
        reader.close()
    }
}
