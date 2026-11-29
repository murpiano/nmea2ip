package com.fixpipe.nmeabroadcaster

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object ConsumerStore {
    private const val PREFS = "consumers"
    private const val KEY = "list"

    fun load(context: Context): MutableList<Consumer> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        val arr = JSONArray(raw)
        val result = mutableListOf<Consumer>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            result.add(
                Consumer(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    ip = o.getString("ip"),
                    port = o.getInt("port"),
                    tcp = o.getBoolean("tcp"),
                    enabled = o.getBoolean("enabled"),
                    listen = o.optBoolean("listen", false)
                )
            )
        }
        return result
    }

    fun save(context: Context, consumers: List<Consumer>) {
        val arr = JSONArray()
        for (c in consumers) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("name", c.name)
            o.put("ip", c.ip)
            o.put("port", c.port)
            o.put("tcp", c.tcp)
            o.put("enabled", c.enabled)
            o.put("listen", c.listen)
            arr.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString())
            .apply()
    }
}
