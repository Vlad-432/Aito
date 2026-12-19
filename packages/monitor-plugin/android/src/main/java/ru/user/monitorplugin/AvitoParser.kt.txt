package ru.user.monitorplugin

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * ВАЖНО: у Авито нет публичного API для поиска, поэтому здесь — обычный
 * разбор HTML открытой страницы поиска (той самой ссылки, которую
 * пользователь копирует из адресной строки). Это работает как "умная
 * лента RSS" по публичным результатам поиска, без обхода капчи,
 * авторизации или блокировок — если Авито вернёт капчу или изменит
 * вёрстку, парсер просто не найдёт карточки объявлений и вернёт пустой
 * список (а не попытается её обойти).
 *
 * Поэтому: держите интервал опроса разумным, иначе сайт с высокой
 * вероятностью начнёт отдавать капчу вместо результатов.
 */
object AvitoParser {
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

                // Название: сначала пробуем атрибут title у ссылки (там обычно
                // полный текст для доступности, устойчивее к смене вёрстки),
                // потом видимый текст ссылки, потом заголовок карточки.
                val title = linkEl.attr("title").ifBlank { linkEl.text() }
                    .ifBlank { card.selectFirst("h3")?.text() ?: "" }
                    .ifBlank { card.selectFirst("[itemprop=\"name\"]")?.text() ?: "" }
                    .ifBlank { "Объявление" }

                val price = card.selectFirst("[data-marker=\"item-price\"]")?.text()
                    ?: card.selectFirst("meta[itemprop=\"price\"]")?.attr("content")
                    ?: Regex("(\\d[\\d\\s]{2,}\\s?₽)").find(card.text())?.value
                    ?: "цена не указана"

                // Превью-фото прямо из карточки (без доп. запроса) — пробуем
                // обычный src, затем ленивую загрузку (data-src/srcset).
                val imgEl = card.selectFirst("img")
                val image = imgEl?.let {
                    it.attr("src").ifBlank { it.attr("data-src") }
                        .ifBlank { it.attr("srcset").substringBefore(" ") }
                        .ifBlank { null }
                }

                out.add(
                    Listing(
                        externalId = "avito_$id",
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

    /**
     * Точные дата/время публикации — есть только на странице самого
     * объявления, поэтому отдельный запрос. Вызывается только для реально
     * новых находок, не для каждого объявления в выдаче.
     */
    fun fetchPublishedAt(url: String): String? {
        return try {
            client.newCall(baseRequest(url)).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null
                val doc = Jsoup.parse(html)
                doc.selectFirst("[data-marker=\"item-view/item-date\"]")?.text()
                    ?: doc.selectFirst("time")?.let { it.attr("datetime").ifBlank { it.text() } }
            }
        } catch (_: Exception) {
            null
        }
    }
}
