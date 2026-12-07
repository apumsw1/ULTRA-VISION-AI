package com.example.network

import android.util.Log
import com.example.model.OnlineMatchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "ImageMatchingService"

class ImageMatchingService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {

    suspend fun searchOnlineReferences(
        query: String,
        preferBotanical: Boolean = false
    ): List<OnlineMatchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()

        val results = mutableListOf<OnlineMatchResult>()

        if (preferBotanical) {
            results.addAll(queryINaturalistTaxa(cleanQuery))
        }

        results.addAll(queryWikipediaReferences(cleanQuery))

        if (!preferBotanical && results.isEmpty()) {
            results.addAll(queryINaturalistTaxa(cleanQuery))
        }

        results.distinctBy { it.sourceUrl }
    }

    private fun queryINaturalistTaxa(query: String): List<OnlineMatchResult> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://api.inaturalist.org/v1/taxa?q=$encoded&per_page=4"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "UltraVisionAI-Android/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string().orEmpty()
                val root = JSONObject(body)
                val array = root.optJSONArray("results") ?: return emptyList()

                (0 until array.length()).mapNotNull { idx ->
                    val item = array.optJSONObject(idx) ?: return@mapNotNull null
                    val sciName = item.optString("name").trim()
                    val commonName = item.optString("preferred_common_name").trim()
                    val rank = item.optString("rank").trim()
                    val defaultPhoto = item.optJSONObject("default_photo")
                    val thumb = defaultPhoto?.optString("medium_url")?.takeIf { it.isNotBlank() }
                        ?: defaultPhoto?.optString("square_url")?.takeIf { it.isNotBlank() }
                    val wikiUrl = item.optString("wikipedia_url").takeIf { it.isNotBlank() }
                        ?: "https://www.inaturalist.org/taxa/${item.optInt("id")}"

                    val title = commonName.ifBlank { sciName }
                    if (title.isBlank()) return@mapNotNull null

                    OnlineMatchResult(
                        title = title,
                        subtitle = if (rank.isNotBlank()) "Taxon rank: $rank" else "Naturalist species record",
                        scientificName = sciName,
                        family = item.optString("iconic_taxon_name"),
                        description = item.optString("wikipedia_summary")
                            .replace(Regex("<[^>]*>"), "")
                            .ifBlank { "Species reference match from iNaturalist taxonomic database." },
                        thumbnailUrl = thumb,
                        sourceUrl = wikiUrl,
                        sourceName = "iNaturalist",
                        similarityNote = "Taxonomic candidate match"
                    )
                }
            }
        }.onFailure {
            Log.w(TAG, "iNaturalist lookup failed for '$query'", it)
        }.getOrDefault(emptyList())
    }

    private fun queryWikipediaReferences(query: String): List<OnlineMatchResult> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val searchUrl =
                "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=4&format=json"
            val searchReq = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "UltraVisionAI-Android/1.0")
                .build()

            val titles = client.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val json = JSONObject(resp.body?.string().orEmpty())
                val searchArr = json.optJSONObject("query")?.optJSONArray("search")
                    ?: return emptyList()
                (0 until searchArr.length()).mapNotNull { idx ->
                    searchArr.optJSONObject(idx)?.optString("title")?.takeIf { it.isNotBlank() }
                }
            }

            titles.mapNotNull { title ->
                fetchWikipediaSummary(title)
            }
        }.onFailure {
            Log.w(TAG, "Wikipedia reference search failed for '$query'", it)
        }.getOrDefault(emptyList())
    }

    private fun fetchWikipediaSummary(title: String): OnlineMatchResult? {
        return runCatching {
            val slug = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
            val url = "https://en.wikipedia.org/api/rest_v1/page/summary/$slug"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "UltraVisionAI-Android/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val pageTitle = obj.optString("title").ifBlank { title }
                val description = obj.optString("description")
                val extract = obj.optString("extract")
                val thumb = obj.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() }
                val pageUrl = obj.optJSONObject("content_urls")
                    ?.optJSONObject("desktop")
                    ?.optString("page")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://en.wikipedia.org/wiki/$slug"

                OnlineMatchResult(
                    title = pageTitle,
                    subtitle = description.ifBlank { "Online reference article" },
                    description = extract.ifBlank { "Encyclopedia reference entry." },
                    thumbnailUrl = thumb,
                    sourceUrl = pageUrl,
                    sourceName = "Wikipedia",
                    similarityNote = "Reference encyclopedia match"
                )
            }
        }.getOrNull()
    }
}
