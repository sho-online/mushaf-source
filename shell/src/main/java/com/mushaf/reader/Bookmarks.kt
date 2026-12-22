package com.mushaf.reader

import android.content.Context

/** علامات الحفظ: محفوظة محلياً في SharedPreferences. */
class Bookmarks(context: Context) {
    private val prefs = context.getSharedPreferences("mushaf", Context.MODE_PRIVATE)

    fun all(): List<Int> =
        (prefs.getStringSet("bookmarks", emptySet()) ?: emptySet())
            .mapNotNull { it.toIntOrNull() }.sorted()

    fun isMarked(page: Int): Boolean = all().contains(page)

    fun toggle(page: Int): Boolean {
        val set = all().toMutableSet()
        val added = if (set.contains(page)) { set.remove(page); false } else { set.add(page); true }
        prefs.edit().putStringSet("bookmarks", set.map { it.toString() }.toSet()).apply()
        return added
    }

    fun lastPage(): Int = prefs.getInt("lastPage", 0)
    fun saveLastPage(page: Int) = prefs.edit().putInt("lastPage", page).apply()
}
