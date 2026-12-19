package ru.user.monitorplugin

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Foreground Service — держит процесс приложения живым в фоне (Android не
 * убивает его просто так, пока показан постоянный значок в шторке).
 *
 * Каждый сохранённый поиск опрашивается в СВОЕЙ отдельной корутине со
 * своим собственным интервалом — поэтому "каждые 10 сек" для одного поиска
 * не растягивается из-за того, что добавлены другие поиски.
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var storage: Storage
    private val activeJobs = mutableMapOf<String, Job>()

    private val imageClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    companion object {
        const val CHANNEL_ID = "monitor_service_channel"
        const val CHANNEL_ID_RESULTS = "monitor_results_channel"
        const val FOREGROUND_NOTIFICATION_ID = 1
        // Нижняя граница интервала опроса: чем чаще, тем выше риск, что сайт
        // начнёт отдавать капчу, плюс быстрее сядет батарея.
        const val MIN_INTERVAL_SEC = 10
    }

    override fun onCreate() {
        super.onCreate()
        storage = Storage(applicationContext)
        createChannels()
        startForeground(FOREGROUND_NOTIFICATION_ID, buildForegroundNotification())
        storage.setRunning(true)
        scope.launch { supervisorLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        storage.setRunning(false)
        for (job in activeJobs.values) job.cancel()
        activeJobs.clear()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun supervisorLoop() {
        while (true) {
            val searches = storage.getSearches()
            val currentIds = mutableSetOf<String>()
            for (i in 0 until searches.length()) {
                val id = searches.getJSONObject(i).getString("id")
                currentIds.add(id)
                if (!activeJobs.containsKey(id)) {
                    activeJobs[id] = scope.launch { searchLoop(id) }
                }
            }
            val removed = activeJobs.keys.filter { it !in currentIds }
            for (id in removed) {
                activeJobs[id]?.cancel()
                activeJobs.remove(id)
            }
            delay(10_000)
        }
    }

    private suspend fun searchLoop(searchId: String) {
        while (true) {
            val search = findSearchById(searchId) ?: return
            try {
                pollOne(search)
            } catch (_: Exception) {
                // сетевая ошибка / капча / сайт недоступен — пропускаем цикл
            }
            val intervalSec = search.optInt("intervalSec", 45).coerceAtLeast(MIN_INTERVAL_SEC)
            delay(intervalSec * 1000L)
        }
    }

    private fun findSearchById(id: String): JSONObject? {
        val searches = storage.getSearches()
        for (i in 0 until searches.length()) {
            val s = searches.getJSONObject(i)
            if (s.getString("id") == id) return s
        }
        return null
    }

    private fun pollOne(search: JSONObject) {
        val searchId = search.getString("id")
        val label = search.optString("label", "Поиск")
        val source = search.optString("source", "avito")
        val url = search.optString("url", "")
        if (url.isBlank()) return

        val listings: List<Listing> = when (source) {
            "hh" -> HhApi.fetchListings(url)
            "yula" -> YulaParser.fetchListings(url)
            else -> AvitoParser.fetchListings(url)
        }

        // Первый проход для этого поиска — просто запоминаем текущие объявления
        // как базу, БЕЗ уведомлений.
        val firstRun = !storage.isSearchInitialized(searchId)

        for (listing in listings) {
            // Точную дату публикации для Авито/Юлы можно узнать только на
            // странице самого объявления — запрашиваем её только для тех,
            // что реально новые (не для всей пачки на каждом цикле).
            var publishedAt = listing.publishedAt
            if (!firstRun && publishedAt == null) {
                publishedAt = when (source) {
                    "avito" -> runCatching { AvitoParser.fetchPublishedAt(listing.url) }.getOrNull()
                    "yula" -> runCatching { YulaParser.fetchPublishedAt(listing.url) }.getOrNull()
                    else -> null
                }
            }

            val item = JSONObject().apply {
                put("id", listing.externalId)
                put("searchId", searchId)
                put("title", listing.title)
                put("price", listing.subtitle)
                put("url", listing.url)
                put("source", source)
                put("image", listing.imageUrl ?: JSONObject.NULL)
                put("publishedAt", publishedAt ?: JSONObject.NULL)
                put("foundAt", System.currentTimeMillis())
            }
            val isNew = storage.addItemIfNew(item)
            if (isNew) {
                if (firstRun) {
                    storage.markSeen(listing.externalId)
                } else {
                    notifyNewListing(label, listing, publishedAt)
                }
            }
        }

        if (firstRun) storage.markSearchInitialized(searchId)
    }

    private fun downloadBitmap(url: String): Bitmap? {
        return try {
            val request = Request.Builder().url(url).build()
            imageClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun notifyNewListing(searchLabel: String, listing: Listing, publishedAt: String?) {
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(listing.url))
        openIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val pendingIntent = PendingIntent.getActivity(
            this, listing.externalId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val whenText = publishedAt?.let { " · $it" } ?: ""
        val contentText = "${listing.title} — ${listing.subtitle}$whenText"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID_RESULTS)
            .setContentTitle("$searchLabel: новое объявление")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        // Фото — только одно, если есть; нет фото — обычное текстовое уведомление.
        val bitmap = listing.imageUrl?.let { downloadBitmap(it) }
        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(bitmap)
                    .setSummaryText(contentText)
            )
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(listing.externalId.hashCode(), builder.build())
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val serviceChannel = NotificationChannel(
                CHANNEL_ID, "Фоновый мониторинг", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Постоянный значок, пока мониторинг активен" }

            val resultsChannel = NotificationChannel(
                CHANNEL_ID_RESULTS, "Новые объявления", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Уведомления о новых объявлениях" }

            nm.createNotificationChannel(serviceChannel)
            nm.createNotificationChannel(resultsChannel)
        }
    }

    private fun buildForegroundNotification() =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Мониторинг объявлений активен")
            .setContentText("Ищу новые объявления в фоне…")
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
