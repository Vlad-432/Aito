package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * Юла: своего публичного API для поиска нет, так же как у Авито разбираем
 * HTML страницы поиска. Селекторы ниже рассчитаны на типовую вёрстку
 * карточки объявления и могут потребовать правки, если Юла поменяет
 * разметку — в этом случае парсер просто ничего не найдёт (safe-fail).
 */
object YulaParser {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private fun baseRequest(url: String) = Request.Builder()
        .url(url)
        .header(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        )
        .header("Accept-Language", "ru-RU,ru;q=0.9")
        .build()

    fun fetchListings(searchUrl: String): List<Listing> {
        client.newCall(baseRequest(searchUrl)).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val html = response.body?.string() ?: return emptyList()
            val doc = Jsoup.parse(html)

            val links = doc.select("a[href*=\"/showproduct/\"]")
            val out = mutableListOf<Listing>()
            val seenIds = mutableSetOf<String>()
            for (linkEl in links) {
                val href = linkEl.attr("href")
                val idMatch = Regex("/showproduct/(\\d+)").find(href) ?: continue
                val id = idMatch.groupValues[1]
                if (!seenIds.add(id)) continue

                val fullUrl = if (href.startsWith("http")) href else "https://youla.ru$href"
                val card = linkEl.closest("div")

                val title = linkEl.attr("title").ifBlank { linkEl.text() }
                    .ifBlank { card?.selectFirst("h3, span, p")?.text() ?: "" }
                    .ifBlank { "Объявление" }

                val price = card?.text()?.let { text ->
                    Regex("(\\d[\\d\\s]{2,}\\s?₽)").find(text)?.value
                } ?: "цена не указана"

                val imgEl = card?.selectFirst("img")
                val image = imgEl?.let {
                    it.attr("src").ifBlank { it.attr("data-src") }
                        .ifBlank { it.attr("srcset").substringBefore(" ") }
                        .ifBlank { null }
                }

                out.add(
                    Listing(
                        externalId = "yula_$id",
                        title = title,
                        subtitle = price,
                        url = fullUrl,
                        imageUrl = image
                    )
                )
            }
            return out
        }
    }

    fun fetchPublishedAt(url: String): String? {
        return try {
            client.newCall(baseRequest(url)).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null
                val doc = Jsoup.parse(html)
                doc.selectFirst("time")?.let { it.attr("datetime").ifBlank { it.text() } }
            }
        } catch (_: Exception) {
            null
        }
    }
}
