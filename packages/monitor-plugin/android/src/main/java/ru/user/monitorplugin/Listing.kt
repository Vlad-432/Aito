package ru.user.monitorplugin

/** Объявление из результатов поиска (страница списка). */
data class Listing(
    val externalId: String,
    val title: String,
    val subtitle: String, // цена (или другая краткая метка, например зарплата для HH)
    val url: String,
    val imageUrl: String? = null,   // превью-фото (берётся прямо со страницы поиска, бесплатно)
    val publishedAt: String? = null // точные дата/время публикации, если удалось получить сразу
)
