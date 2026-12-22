package cn.rommel.runscore

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val REPO = "rommel-jz/-app"
const val RELEASES = "https://github.com/$REPO/releases"

data class Release(val version: String, val notes: String, val apk: String)

private fun versionParts(text: String): List<Int> {
    require(Regex("""\d+\.\d+\.\d+""").matches(text))
    return text.split('.').map(String::toInt)
}

fun parseRelease(json: String, current: String): Release? {
    val release = JSONObject(json)
    require(!release.getBoolean("draft") && !release.getBoolean("prerelease"))
    val tag = release.getString("tag_name")
    require(tag.startsWith("v"))
    val version = tag.drop(1)
    val comparison = versionParts(version).zip(versionParts(current))
        .firstOrNull { (a, b) -> a != b } ?: return null
    if (comparison.first < comparison.second) return null

    val apk = "$RELEASES/download/$tag/RunScore-$tag.apk"
    val assets = release.getJSONArray("assets")
    require((0 until assets.length()).any {
        val asset = assets.getJSONObject(it)
        asset.optString("browser_download_url") == apk && asset.optLong("size") > 0
    })
    return Release(version, release.optString("body").take(1200), apk)
}

fun checkRelease(): Release? {
    val request = URL("https://api.github.com/repos/$REPO/releases/latest")
        .openConnection() as HttpURLConnection
    return try {
        request.connectTimeout = 8000
        request.readTimeout = 10000
        request.setRequestProperty("User-Agent", "RunScore/" + BuildConfig.VERSION_NAME)
        check(request.responseCode == 200)
        parseRelease(request.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_NAME)
    } finally {
        request.disconnect()
    }
}
