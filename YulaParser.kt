package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Юла: своего публичного API для поиска нет, так же как у Авито разбираем
 * HTML страницы поиска. Селекторы ниже рассчитаны на типовую вёрстку
 * карточки объявления и могут потребовать правки, если Юла поменяет
 * разметку — в этом случае парсер просто ничего не найдёт (safe-fail),
 * ничего ломать не будет.
 */
object YulaParser {
    private val client = OkHttpClient()

    fun fetchListings(searchUrl: String): List<Listing> {
        val request = Request.Builder()
            .url(searchUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
            )
            .header("Accept-Language", "ru-RU,ru;q=0.9")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val html = response.body?.string() ?: return emptyList()
            val doc = Jsoup.parse(html)

            // Карточки объявлений обычно ссылки на /showproduct/<id>
            val links = doc.select("a[href*=\"/showproduct/\"]")
            val out = mutableListOf<Listing>()
            val seenIds = mutableSetOf<String>()
            for (linkEl in links) {
                val href = linkEl.attr("href")
                val idMatch = Regex("/showproduct/(\\d+)").find(href) ?: continue
                val id = idMatch.groupValues[1]
                if (!seenIds.add(id)) continue // на странице ссылка на карточку может встретиться дважды

                val fullUrl = if (href.startsWith("http")) href else "https://youla.ru$href"
                val card = linkEl.closest("div")
                val title = linkEl.attr("title").ifBlank {
                    card?.selectFirst("span, p, div")?.text() ?: "Объявление"
                }
                val price = card?.text()?.let { text ->
                    Regex("(\\d[\\d\\s]{2,}\\s?₽)").find(text)?.value
                } ?: "цена не указана"

                out.add(
                    Listing(
                        externalId = "yula_$id",
                        title = title,
                        subtitle = price,
                        url = fullUrl
                    )
                )
            }
            return out
        }
    }
}
