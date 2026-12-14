package com.describee.sgradiostations

import android.content.Context

/** Ordered list of favourite station ids, shared by the phone UI and the Android Auto service. */
object Favourites {
    const val KEY = "favs"
    private fun prefs(c: Context) = c.getSharedPreferences(RadioService.PREFS, Context.MODE_PRIVATE)

    fun ids(c: Context): List<String> =
        prefs(c).getString(KEY, "")!!.split(",").filter { Stations.byId(it) != null }

    fun stations(c: Context): List<Station> = ids(c).mapNotNull { Stations.byId(it) }
    fun isFav(c: Context, id: String) = id in ids(c)

    fun save(c: Context, ids: List<String>) = prefs(c).edit().putString(KEY, ids.joinToString(",")).apply()

    fun toggle(c: Context, id: String) {
        val cur = ids(c).toMutableList()
        if (!cur.remove(id)) cur.add(id)
        save(c, cur)
    }
}
