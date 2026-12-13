package me.weishu.kernelsu.ui.util.module

import me.weishu.kernelsu.ksuApp
import me.weishu.kernelsu.ui.util.isNetworkAvailable
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class ModuleDetail(
    val readme: String,
    val readmeHtml: String,
    val latestTag: String,
    val latestTime: String,
    val latestAssetName: String?,
    val latestAssetUrl: String?,
    val releases: List<ReleaseInfo>,
    val homepageUrl: String,
    val sourceUrl: String,
    val url: String
)

data class ReleaseInfo(
    val name: String,
    val tagName: String,
    val publishedAt: String,
    val descriptionHTML: String,
    val assets: List<ReleaseAssetInfo>
)

data class ReleaseAssetInfo(
    val name: String,
    val downloadUrl: String,
    val size: Long,
    val downloadCount: Int
)

fun sanitizeVersionString(version: String): String {
    return version.replace(Regex("[^a-zA-Z0-9._-]"), "_")
}

fun stripTicks(s: String): String {
    val t = s.trim()
    return if (t.startsWith("`") && t.endsWith("`") && t.length >= 2) t.substring(1, t.length - 1) else t
}

private const val BASE_URL = "https://modules.kernelsu.org"

fun fetchReleaseDescriptionHtml(moduleId: String, latestTag: String): String? {
    if (!isNetworkAvailable(ksuApp)) return null
    val url = "$BASE_URL/api/v1/modules/$moduleId.json"
    return runCatching {
        ksuApp.okhttpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) null else {
                val body = resp.body.string()
                val obj = JSONObject(body)
                val releasesArray = obj.optJSONArray("releases") ?: return@use null
                var fallbackHtml: String? = null
                for (i in 0 until releasesArray.length()) {
                    val r = releasesArray.optJSONObject(i) ?: continue
                    val descHtml = r.optString("changelogHtml", r.optString("descriptionHTML", ""))
                    if (fallbackHtml == null && descHtml.isNotBlank()) {
                        fallbackHtml = descHtml
                    }
                    val rname = r.optString("name", r.optString("tag", r.optString("tagName", r.optString("version", ""))))
                    if (rname == latestTag && descHtml.isNotBlank()) {
                        return@use descHtml
                    }
                }
                fallbackHtml
            }
        }
    }.getOrNull()
}


fun fetchModuleDetail(moduleId: String): ModuleDetail? {
    if (!isNetworkAvailable(ksuApp)) return null
    val url = "$BASE_URL/api/v1/modules/$moduleId.json"
    return runCatching {
        ksuApp.okhttpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body.string()
            val obj = JSONObject(body)

            val readmeRel = obj.optString("readme", "")
            val readmeHtml = fetchReadmeHtml(readmeRel) ?: obj.optString("readmeHTML", "")
            val readme = readmeHtml

            val homepageUrl = stripTicks(obj.optString("homepage", obj.optString("homepageUrl", "")))
            val sourceObj = obj.optJSONObject("source")
            val sourceUrl = stripTicks(
                sourceObj?.optString("url", "") ?: obj.optString("sourceUrl", "")
            )
            val url = stripTicks(obj.optString("url", homepageUrl))

            val stable = obj.optJSONObject("stable")
            var latestTag: String
            var latestTime = ""
            var latestAssetName: String? = null
            var latestAssetUrl: String? = null
            if (stable != null) {
                latestTag = stable.optString("version", "")
                latestTime = stable.optString("publishedAt", "")
                val releasesArray = obj.optJSONArray("releases")
                if (releasesArray != null) {
                    for (i in 0 until releasesArray.length()) {
                        val r = releasesArray.optJSONObject(i) ?: continue
                        if (r.optString("version", "") == latestTag || r.optString("tag", "") == latestTag) {
                            val zip = r.optJSONObject("zip")
                            if (zip != null) {
                                latestAssetUrl = stripTicks(zip.optString("url", ""))
                                latestAssetName = zip.optString("name", latestAssetUrl?.substringAfterLast('/') ?: "")
                            }
                            break
                        }
                    }
                }
            } else {
                val lr = obj.optJSONObject("latestRelease")
                if (lr != null) {
                    latestTag = lr.optString("name", lr.optString("version", ""))
                    latestTime = lr.optString("time", "")
                    latestAssetUrl = stripTicks(lr.optString("downloadUrl", ""))
                    latestAssetName = latestAssetUrl?.substringAfterLast('/')
                } else {
                    latestTag = obj.optString("latestRelease", "")
                }
            }

            val releasesArray = obj.optJSONArray("releases")
            val releases = if (releasesArray != null) {
                (0 until releasesArray.length()).mapNotNull { rIdx ->
                    val r = releasesArray.optJSONObject(rIdx) ?: return@mapNotNull null
                    val rname = r.optString("name", r.optString("tag", r.optString("tagName", r.optString("version", ""))))
                    val publishedAt = r.optString("publishedAt", "")
                    val descHtml = r.optString("changelogHtml", r.optString("descriptionHTML", ""))

                    val zip = r.optJSONObject("zip")
                    val assets = if (zip != null) {
                        val zurl = stripTicks(zip.optString("url", ""))
                        val zname = zip.optString("name", zurl.substringAfterLast('/'))
                        val zsize = zip.optLong("size", 0L)
                        if (zurl.isEmpty()) emptyList() else listOf(
                            ReleaseAssetInfo(zname, zurl, zsize, 0)
                        )
                    } else {
                        val assetsArray = r.optJSONArray("releaseAssets") ?: JSONArray()
                        (0 until assetsArray.length()).mapNotNull { aIdx ->
                            val a = assetsArray.optJSONObject(aIdx) ?: return@mapNotNull null
                            val aname = a.optString("name", "")
                            val adl = stripTicks(a.optString("downloadUrl", ""))
                            val asz = a.optLong("size", 0L)
                            val dcnt = a.optInt("downloadCount", 0)
                            if (aname.isEmpty() || adl.isEmpty()) null else ReleaseAssetInfo(aname, adl, asz, dcnt)
                        }
                    }
                    ReleaseInfo(
                        name = rname,
                        tagName = r.optString("tag", r.optString("tagName", rname)),
                        publishedAt = publishedAt,
                        descriptionHTML = descHtml,
                        assets = assets
                    )
                }
            } else emptyList()

            return@use ModuleDetail(
                readme = readme,
                readmeHtml = readmeHtml,
                latestTag = latestTag,
                latestTime = latestTime,
                latestAssetName = latestAssetName,
                latestAssetUrl = latestAssetUrl,
                releases = releases,
                homepageUrl = homepageUrl,
                sourceUrl = sourceUrl,
                url = url
            )
        }
    }.getOrNull()
}

private fun fetchReadmeHtml(rel: String): String? {
    if (rel.isEmpty()) return null
    val full = when {
        rel.startsWith("http") -> rel
        rel.startsWith("/") -> BASE_URL + rel
        rel.startsWith("api/") -> "$BASE_URL/$rel"
        else -> "$BASE_URL/$rel"
    }
    return runCatching {
        ksuApp.okhttpClient.newCall(Request.Builder().url(full).build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body.string()
        }
    }.getOrNull()
}