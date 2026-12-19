package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * HH.ru отдаёт официальный публичный API (api.hh.ru) — его и используем,
 * вместо того чтобы разбирать HTML. Это единственный из трёх источников,
 * где есть документированный способ получать те же результаты, что видно
 * в поиске на сайте, включая точную дату публикации — без доп. запросов.
 */
object HhApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
    private val displayFormat = SimpleDateFormat("dd.MM, HH:mm", Locale.US)

    fun fetchListings(searchUrl: String): List<Listing> {
        val query = searchUrl.substringAfter("?", "")
        val apiUrl = "https://api.hh.ru/vacancies?$query&per_page=50"

        val request = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "AvitoMonitorApp/1.0 (personal use)")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val json = JSONObject(body)
            val items: JSONArray = json.optJSONArray("items") ?: return emptyList()
            val out = mutableListOf<Listing>()
            for (i in 0 until items.length()) {
                val v = items.getJSONObject(i)
                val id = v.getString("id")
                val name = v.optString("name", "Вакансия")
                val employer = v.optJSONObject("employer")?.optString("name") ?: ""
                val salary = v.optJSONObject("salary")
                val salaryText = if (salary != null) {
                    val from = salary.optInt("from", -1)
                    val to = salary.optInt("to", -1)
                    val cur = salary.optString("currency", "")
                    when {
                        from > 0 && to > 0 -> "$from–$to $cur"
                        from > 0 -> "от $from $cur"
                        to > 0 -> "до $to $cur"
                        else -> "не указана"
                    }
                } else "не указана"
                val url = v.optString("alternate_url", "https://hh.ru/vacancy/$id")

                val publishedAt = try {
                    val raw = v.optString("published_at", "")
                    if (raw.isNotBlank()) displayFormat.format(isoFormat.parse(raw)!!) else null
                } catch (_: Exception) { null }

                val logo = v.optJSONObject("employer")?.optJSONObject("logo_urls")?.optString("original")

                out.add(
                    Listing(
                        externalId = "hh_$id",
                        title = name,
                        subtitle = "$employer · $salaryText",
                        url = url,
                        imageUrl = logo?.ifBlank { null },
                        publishedAt = publishedAt
                    )
                )
            }
            return out
        }
    }
}
