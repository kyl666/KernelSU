package me.weishu.kernelsu.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.data.model.Author
import me.weishu.kernelsu.data.model.ReleaseAsset
import me.weishu.kernelsu.data.model.RepoModule
import me.weishu.kernelsu.ksuApp
import me.weishu.kernelsu.ui.util.isNetworkAvailable
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class ModuleRepoRepositoryImpl : ModuleRepoRepository {

    companion object {
        private const val MODULES_URL = "https://modules.kernelsu.org/api/v1/modules.json"
        private const val BASE_URL = "https://modules.kernelsu.org"
    }

    override suspend fun fetchModules(): Result<List<RepoModule>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isNetworkAvailable(ksuApp)) {
                throw Exception("Network unavailable")
            }

            val request = Request.Builder().url(MODULES_URL).build()
            ksuApp.okhttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw Exception("Fetch failed: ${response.code}")
                }

                val body = response.body.string()
                // New API returns {schemaVersion, buildId, modules:[...]}; keep a fallback
                // for the old top-level JSONArray just in case.
                val root = JSONObject(body)
                val json = root.optJSONArray("modules") ?: JSONArray(body)
                (0 until json.length()).mapNotNull { idx ->
                    val item = json.optJSONObject(idx) ?: return@mapNotNull null
                    parseRepoModule(item)
                }
            }
        }
    }

    private fun parseRepoModule(item: JSONObject): RepoModule? {
        val moduleId = item.optString("id", item.optString("moduleId", ""))
        if (moduleId.isEmpty()) return null
        val moduleName = item.optString("name", item.optString("moduleName", ""))

        // New API: authors: [{name, url}]; old API: authors: [{name, link}]
        val authorsArray = item.optJSONArray("authors")
        val authorList = if (authorsArray != null) {
            (0 until authorsArray.length())
                .mapNotNull { idx ->
                    val authorObj = authorsArray.optJSONObject(idx) ?: return@mapNotNull null
                    val name = authorObj.optString("name", "").trim()
                    var link = authorObj.optString("url", authorObj.optString("link", "")).trim()
                    link = stripTicks(link)
                    if (name.isEmpty()) null else Author(name = name, link = link)
                }
        } else {
            emptyList()
        }
        val authors = if (authorList.isNotEmpty()) authorList.joinToString(", ") { it.name } else item.optString("authors", "")
        val summary = item.optString("summary", "")
        val metamodule = item.optBoolean("metamodule", false)
        val stargazerCount = item.optInt("stars", item.optInt("stargazerCount", 0))
        val updatedAt = item.optString("updatedAt", "")
        val createdAt = item.optString("createdAt", "")

        var latestRelease = ""
        var latestReleaseTime = ""
        var latestVersionCode = 0
        var latestAsset: ReleaseAsset? = null

        // New API: stable:{version, versionCode, publishedAt}; old API: latestRelease:{name, version, time, downloadUrl}
        val stable = item.optJSONObject("stable")
        val lr = stable ?: item.optJSONObject("latestRelease")
        if (lr != null) {
            latestVersionCode = lr.optInt("versionCode", 0)
            latestRelease = lr.optString("version", lr.optString("name", lr.optString("version", "")))
            latestReleaseTime = lr.optString("publishedAt", lr.optString("time", ""))
            var lrUrl = stripTicks(lr.optString("downloadUrl", ""))
            if (lrUrl.isNotEmpty()) {
                val fileName = lrUrl.substringAfterLast('/')
                latestAsset = ReleaseAsset(name = fileName, downloadUrl = lrUrl, size = 0L)
            }
        }

        return RepoModule(
            moduleId = moduleId,
            moduleName = moduleName,
            authors = authors,
            authorList = authorList,
            summary = summary,
            metamodule = metamodule,
            stargazerCount = stargazerCount,
            updatedAt = updatedAt,
            createdAt = createdAt,
            latestRelease = latestRelease,
            latestReleaseTime = latestReleaseTime,
            latestVersionCode = latestVersionCode,
            latestAsset = latestAsset,
        )
    }

    private fun stripTicks(s: String): String {
        val t = s.trim()
        return if (t.startsWith("`") && t.endsWith("`") && t.length >= 2) t.substring(1, t.length - 1) else t
    }
}