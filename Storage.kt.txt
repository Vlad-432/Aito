package ru.user.monitorplugin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Простое хранилище на SharedPreferences + JSON.
 * Никакой базы данных не нужно — объёмы (десятки/сотни объявлений) небольшие.
 */
class Storage(context: Context) {
    private val prefs = context.getSharedPreferences("monitor_storage", Context.MODE_PRIVATE)

    // ---- Поисковые запросы ----

    fun getSearches(): JSONArray {
        val raw = prefs.getString("searches", "[]") ?: "[]"
        return JSONArray(raw)
    }

    fun saveSearches(searches: JSONArray) {
        prefs.edit().putString("searches", searches.toString()).apply()
    }

    fun upsertSearch(search: JSONObject) {
        val list = getSearches()
        val id = search.getString("id")
        var replaced = false
        for (i in 0 until list.length()) {
            if (list.getJSONObject(i).getString("id") == id) {
                list.put(i, search)
                replaced = true
                break
            }
        }
        if (!replaced) list.put(search)
        saveSearches(list)
    }

    fun removeSearch(id: String) {
        val list = getSearches()
        val out = JSONArray()
        for (i in 0 until list.length()) {
            val s = list.getJSONObject(i)
            if (s.getString("id") != id) out.put(s)
        }
        saveSearches(out)
    }

    // ---- Найденные объявления ----
    // Каждый item: { id, searchId, title, price, url, source, seen, foundAt }

    fun getItems(): JSONArray {
        val raw = prefs.getString("items", "[]") ?: "[]"
        return JSONArray(raw)
    }

    private fun saveItems(items: JSONArray) {
        prefs.edit().putString("items", items.toString()).apply()
    }

    /** Возвращает true, если объявление новое (ещё не видели его id раньше). */
    fun addItemIfNew(item: JSONObject): Boolean {
        val items = getItems()
        val id = item.getString("id")
        for (i in 0 until items.length()) {
            if (items.getJSONObject(i).getString("id") == id) return false
        }
        item.put("seen", false)
        item.put("favorite", false)
        items.put(item)
        // ограничиваем историю последними 500 объявлениями, чтобы не разрастаться бесконечно
        val trimmed = if (items.length() > 500) {
            val out = JSONArray()
            for (i in (items.length() - 500) until items.length()) out.put(items.getJSONObject(i))
            out
        } else items
        saveItems(trimmed)
        return true
    }

    /** ID объявлений этого поиска, которые уже встречались — чтобы парсер не делал лишнюю работу. */
    fun knownIdsForSearch(searchId: String): Set<String> {
        val items = getItems()
        val out = mutableSetOf<String>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            if (it.optString("searchId") == searchId) out.add(it.getString("id"))
        }
        return out
    }

    fun markSeen(itemId: String) {
        val items = getItems()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            if (it.getString("id") == itemId) it.put("seen", true)
        }
        saveItems(items)
    }

    fun markAllSeen(searchId: String?) {
        val items = getItems()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            if (searchId == null || it.optString("searchId") == searchId) it.put("seen", true)
        }
        saveItems(items)
    }

    fun setFavorite(itemId: String, value: Boolean) {
        val items = getItems()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            if (it.getString("id") == itemId) it.put("favorite", value)
        }
        saveItems(items)
    }

    // ---- Общие настройки ----

    fun isRunning(): Boolean = prefs.getBoolean("running", false)
    fun setRunning(v: Boolean) { prefs.edit().putBoolean("running", v).apply() }

    // ---- Флаг "первый проход уже сделан" для каждого поиска ----
    // Нужен, чтобы при добавлении нового поиска не слать уведомления на все
    // объявления, которые уже были на сайте до момента добавления — только
    // на те, что появятся после первого прохода.

    fun isSearchInitialized(searchId: String): Boolean =
        (prefs.getStringSet("initialized_searches", emptySet()) ?: emptySet()).contains(searchId)

    fun markSearchInitialized(searchId: String) {
        val set = (prefs.getStringSet("initialized_searches", emptySet()) ?: emptySet()).toMutableSet()
        set.add(searchId)
        prefs.edit().putStringSet("initialized_searches", set).apply()
    }

    fun clearSearchInitialized(searchId: String) {
        val set = (prefs.getStringSet("initialized_searches", emptySet()) ?: emptySet()).toMutableSet()
        set.remove(searchId)
        prefs.edit().putStringSet("initialized_searches", set).apply()
    }
}
