package io.github.itzaeksia.daedalus.data

import android.content.Context
import io.github.itzaeksia.daedalus.theme.Palette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ReadingFont(val label: String) { PHONE("Phone font"), LITERATA("Literata"), ATKINSON("Atkinson Hyperlegible"), JETBRAINS("JetBrains Mono") }

data class Settings(
    /** On: [day], always a light theme, and [night], always a dark one, follow the phone. Off: [single] all the time. */
    val followPhone: Boolean = true,
    val day: Palette = Palette.LIGHT,
    val night: Palette = Palette.NIGHT,
    val single: Palette = Palette.NIGHT,
    val font: ReadingFont = ReadingFont.PHONE,
    val textScale: Float = 1f,
) {
    fun palette(phoneIsDark: Boolean): Palette = if (!followPhone) single else if (phoneIsDark) night else day
}

/** How the app looks. Nothing about your PDFs is kept here. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val settings: StateFlow<Settings> = state

    fun change(edit: (Settings) -> Settings) {
        val new = edit(state.value)
        state.value = new
        prefs.edit()
            .putBoolean("followPhone", new.followPhone)
            .putString("day", new.day.name)
            .putString("night", new.night.name)
            .putString("single", new.single.name)
            .putString("font", new.font.name)
            .putFloat("textScale", new.textScale)
            .apply()
    }

    private fun load(): Settings {
        val base = Settings()
        return Settings(
            followPhone = prefs.getBoolean("followPhone", base.followPhone),
            day = Palette.named(prefs.getString("day", null), base.day).takeIf { !it.dark } ?: base.day,
            night = Palette.named(prefs.getString("night", null), base.night).takeIf { it.dark } ?: base.night,
            single = Palette.named(prefs.getString("single", null), base.single),
            font = ReadingFont.entries.firstOrNull { it.name == prefs.getString("font", null) } ?: base.font,
            textScale = prefs.getFloat("textScale", base.textScale).coerceIn(0.8f, 1.6f),
        )
    }
}
