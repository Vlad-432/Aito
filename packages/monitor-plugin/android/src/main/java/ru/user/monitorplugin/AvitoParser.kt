package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * ВАЖНО: у Авито нет публичного API для поиска, поэтому здесь — обычный
 * разбор HTML открытой страницы поиска (той самой ссылки, которую
 * пользователь копирует из адресной строки). Это работает как "умная
 * лента RSS" по публичным результатам поиска, без обхода капчи,
 * авторизации или блокировок — если Авито вернёт капчу или изменит
 * вёрстку, парсер просто не найдёт карточки объявлений и вернёт пустой
 * список (а не попытается её обойти).
 *
 * Поэтому: держите интервал опроса разумным (30–60+ секунд), иначе
 * сайт с высокой вероятностью начнёт отдавать капчу вместо результатов.
 */
object AvitoParser {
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

            val cards = doc.select("[data-marker=\"item\"]")
            val out = mutableListOf<Listing>()
            for (card in cards) {
                val linkEl = card.selectFirst("a[data-marker=\"item-title\"]")
                    ?: card.selectFirst("a[itemprop=\"url\"]")
                    ?: continue
                val href = linkEl.attr("href")
                if (href.isBlank()) continue
                val fullUrl = if (href.startsWith("http")) href else "https://www.avito.ru$href"

                // ID объявления Авито — числовой хвост ссылки вида .../_1234567890
                val idMatch = Regex("_(\\d+)$").find(href.substringBefore("?"))
                val id = idMatch?.groupValues?.get(1) ?: href.hashCode().toString()

                val title = linkEl.text().ifBlank { card.selectFirst("[itemprop=\"name\"]")?.text() ?: "Объявление" }
                val price = card.selectFirst("[data-marker=\"item-price\"]")?.text()
                    ?: card.selectFirst("meta[itemprop=\"price\"]")?.attr("content")
                    ?: "цена не указана"

                out.add(
                    Listing(
                        externalId = "avito_$id",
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
