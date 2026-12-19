package ru.user.monitorplugin

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Foreground Service — держит процесс приложения живым в фоне (Android не
 * убивает его просто так, пока показан постоянный значок в шторке) и
 * крутит цикл: для каждого сохранённого поиска по очереди — скачать,
 * разобрать, сравнить с уже виденными id, для новых — показать
 * уведомление и сохранить в историю.
 *
 * Важно: это НЕ способ опрашивать "каждую секунду, как попросили в чате" —
 * ниже стоит нижняя граница в 15 секунд на поиск, чтобы не положить
 * сайты-источники частыми запросами и не разрядить телефон раньше времени.
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var storage: Storage

    companion object {
        const val CHANNEL_ID = "monitor_service_channel"
        const val FOREGROUND_NOTIFICATION_ID = 1
        const val MIN_INTERVAL_SEC = 15
    }

    override fun onCreate() {
        super.onCreate()
        storage = Storage(applicationContext)
        createChannels()
        startForeground(FOREGROUND_NOTIFICATION_ID, buildForegroundNotification())
        storage.setRunning(true)
        scope.launch { pollLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // START_STICKY — если систему всё же пришлось убить процесс из-за
        // нехватки памяти, Android попробует перезапустить сервис позже.
        return START_STICKY
    }

    override fun onDestroy() {
        storage.setRunning(false)
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun pollLoop() {
        while (true) {
            val searches = storage.getSearches()
            if (searches.length() == 0) {
                delay(10_000)
                continue
            }
            for (i in 0 until searches.length()) {
                val search = searches.getJSONObject(i)
                try {
                    pollOne(search)
                } catch (_: Exception) {
                    // сетевая ошибка / сайт недоступен / капча — пропускаем этот цикл,
                    // не роняем сервис целиком
                }
                val intervalSec = search.optInt("intervalSec", 45).coerceAtLeast(MIN_INTERVAL_SEC)
                delay(intervalSec * 1000L)
            }
        }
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

        for (listing in listings) {
            val item = JSONObject().apply {
                put("id", listing.externalId)
                put("searchId", searchId)
                put("title", listing.title)
                put("price", listing.subtitle)
                put("url", listing.url)
                put("source", source)
                put("foundAt", System.currentTimeMillis())
            }
            val isNew = storage.addItemIfNew(item)
            if (isNew) {
                notifyNewListing(label, listing)
            }
        }
    }

    private fun notifyNewListing(searchLabel: String, listing: Listing) {
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(listing.url))
        openIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val pendingIntent = PendingIntent.getActivity(
            this, listing.externalId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID_RESULTS)
            .setContentTitle("$searchLabel: новое объявление")
            .setContentText("${listing.title} — ${listing.subtitle}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("${listing.title} — ${listing.subtitle}"))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(listing.externalId.hashCode(), notification)
    }

    private val CHANNEL_ID_RESULTS = "monitor_results_channel"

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
