package ru.user.monitorplugin

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import org.json.JSONObject
import java.util.UUID

@CapacitorPlugin(name = "MonitorPlugin")
class MonitorPlugin : Plugin() {

    private lateinit var storage: Storage

    override fun load() {
        storage = Storage(context)
    }

    @PluginMethod
    fun requestNotificationPermission(call: PluginCall) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9001
                )
            }
        }
        val ret = JSObject()
        ret.put("granted", true)
        call.resolve(ret)
    }

    @PluginMethod
    fun addSearch(call: PluginCall) {
        val id = call.getString("id") ?: UUID.randomUUID().toString()
        val search = JSONObject().apply {
            put("id", id)
            put("label", call.getString("label") ?: "Поиск")
            put("source", call.getString("source") ?: "avito") // avito | yula | hh
            put("url", call.getString("url") ?: "")
            put("intervalSec", call.getInt("intervalSec") ?: 45)
        }
        storage.upsertSearch(search)

        // если сервис уже запущен — он сам подхватит новый список поисков на следующем цикле
        val ret = JSObject()
        ret.put("id", id)
        call.resolve(ret)
    }

    @PluginMethod
    fun removeSearch(call: PluginCall) {
        val id = call.getString("id") ?: return call.reject("id required")
        storage.removeSearch(id)
        call.resolve()
    }

    @PluginMethod
    fun listSearches(call: PluginCall) {
        val ret = JSObject()
        ret.put("searches", JSArray(storage.getSearches().toString()))
        call.resolve(ret)
    }

    @PluginMethod
    fun getResults(call: PluginCall) {
        val ret = JSObject()
        ret.put("items", JSArray(storage.getItems().toString()))
        call.resolve(ret)
    }

    @PluginMethod
    fun markSeen(call: PluginCall) {
        val itemId = call.getString("itemId") ?: return call.reject("itemId required")
        storage.markSeen(itemId)
        call.resolve()
    }

    @PluginMethod
    fun markAllSeen(call: PluginCall) {
        storage.markAllSeen(call.getString("searchId"))
        call.resolve()
    }

    @PluginMethod
    fun setFavorite(call: PluginCall) {
        val itemId = call.getString("itemId") ?: return call.reject("itemId required")
        val value = call.getBoolean("value") ?: true
        storage.setFavorite(itemId, value)
        call.resolve()
    }

    @PluginMethod
    fun start(call: PluginCall) {
        val intent = Intent(context, MonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        storage.setRunning(true)
        call.resolve()
    }

    @PluginMethod
    fun stop(call: PluginCall) {
        context.stopService(Intent(context, MonitorService::class.java))
        storage.setRunning(false)
        call.resolve()
    }

    @PluginMethod
    fun isRunning(call: PluginCall) {
        val ret = JSObject()
        ret.put("running", storage.isRunning())
        call.resolve(ret)
    }
}
