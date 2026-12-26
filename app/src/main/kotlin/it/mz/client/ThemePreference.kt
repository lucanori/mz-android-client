package it.mz.client

import android.content.Context

internal enum class ThemeMode { System, Light, Dark }

/** An app-only preference. No system-setting, account or network changes. */
internal class ThemePreference(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("mz_appearance",Context.MODE_PRIVATE)
    fun read()=ThemeMode.entries.firstOrNull{it.name==prefs.getString("theme",null)}?:ThemeMode.System
    fun write(choice:ThemeMode){prefs.edit().putString("theme",choice.name).apply()}
}
