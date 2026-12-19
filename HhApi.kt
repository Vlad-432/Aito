package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.regex.Pattern

/**
 * HH.ru отдаёт официальный публичный API (api.hh.ru) — его и используем,
 * вместо того чтобы разбирать HTML. Это единственный из трёх источников,
 * где есть документированный способ получать те же результаты, что видно
 * в поиске на сайте.
 *
 * На вход — обычная ссылка на поиск вакансий вида:
 * https://hh.ru/search/vacancy?text=android+разработчик&area=1&salary=...
 * Мы переносим её параметры на https://api.hh.ru/vacancies.
 */
object HhApi {
    private val client = OkHttpClient()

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

                out.add(
                    Listing(
                        externalId = "hh_$id",
                        title = name,
                        subtitle = "$employer · $salaryText",
                        url = url
                    )
                )
            }
            return out
        }
    }
}

data class Listing(
    val externalId: String,
    val title: String,
    val subtitle: String,
    val url: String
)
