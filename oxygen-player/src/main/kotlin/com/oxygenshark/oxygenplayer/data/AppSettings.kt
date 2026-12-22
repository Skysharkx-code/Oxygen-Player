package com.oxygenshark.oxygenplayer.data

import java.util.prefs.Preferences

/**
 * Настройки хранятся в системных Preferences (на Linux это ~/.java/.userPrefs).
 * Каждая запись сразу сохраняется на диск.
 */
object AppSettings {
    private val prefs: Preferences = Preferences.userRoot().node("com/oxygenshark/oxygenplayer")

    fun getTintId(): String = prefs.get(KEY_TINT, "mint")

    fun setTintId(id: String) {
        prefs.put(KEY_TINT, id)
        prefs.flush()
    }

    /** Последний выбранный вручную оттенок: к нему возвращаемся, когда выключают тему из обложки. */
    fun getManualTintId(): String = prefs.get(KEY_TINT_MANUAL, null)
        ?: getTintId().takeIf { it != "cover" }
        ?: "mint"

    fun setManualTintId(id: String) {
        prefs.put(KEY_TINT_MANUAL, id)
        prefs.flush()
    }

    fun getWallpaper(): String? = prefs.get(KEY_WALLPAPER, null)

    fun setWallpaper(value: String) {
        prefs.put(KEY_WALLPAPER, value)
        prefs.flush()
    }

    /** Язык интерфейса: "en" по умолчанию, или "ru". */
    fun getLang(): String = prefs.get(KEY_LANG, "en")

    fun setLang(code: String) {
        prefs.put(KEY_LANG, code)
        prefs.flush()
    }

    /** Упрощённые анимации: без переливания фона полного плеера. */
    fun getCalm(): Boolean = prefs.getBoolean(KEY_CALM, false)

    fun setCalm(on: Boolean) {
        prefs.putBoolean(KEY_CALM, on)
        prefs.flush()
    }

    /** Динамичный визуалайзер в полном плеере (по умолчанию включён). */
    fun getDynamicVisualizer(): Boolean = prefs.getBoolean(KEY_DYNAMIC_VISUALIZER, true)

    fun setDynamicVisualizer(on: Boolean) {
        prefs.putBoolean(KEY_DYNAMIC_VISUALIZER, on)
        prefs.flush()
    }

    fun getFloat(key: String, default: Float): Float = prefs.getFloat(key, default)

    fun setFloat(key: String, value: Float) {
        prefs.putFloat(key, value)
        prefs.flush()
    }

    fun getString(key: String, default: String): String = prefs.get(key, default)

    fun setString(key: String, value: String) {
        prefs.put(key, value)
        prefs.flush()
    }

    /** Режим отрисовки окна: "auto", "software" или "opengl". Применяется при следующем запуске. */
    fun getRender(): String = prefs.get(KEY_RENDER, "auto")

    fun setRender(mode: String) {
        prefs.put(KEY_RENDER, mode)
        prefs.flush()
    }

    /** Вертикальная синхронизация окна (по умолчанию выключена для плавной работы высокой герцовки на XWayland). Применяется при следующем запуске. */
    fun getVsync(): Boolean = prefs.getBoolean(KEY_VSYNC, false)

    fun setVsync(on: Boolean) {
        prefs.putBoolean(KEY_VSYNC, on)
        prefs.flush()
    }

    /** Частота кадров интерфейса в Гц: 60, 90, 120, 144, 165 или 240. */
    fun getFpsLimit(): Int = prefs.getInt(KEY_FPS_LIMIT, 144).let {
        if (it in FPS_OPTIONS) it else 144
    }

    fun setFpsLimit(hz: Int) {
        val safe = if (hz in FPS_OPTIONS) hz else 144
        prefs.putInt(KEY_FPS_LIMIT, safe)
        prefs.flush()
    }

    /** Длительность плавного кроссфейда (0 = выкл, 2..8 секунд). */
    fun getCrossfadeSec(): Int = prefs.getInt(KEY_CROSSFADE_SEC, 0).coerceIn(0, 8)

    fun setCrossfadeSec(sec: Int) {
        prefs.putInt(KEY_CROSSFADE_SEC, sec.coerceIn(0, 8))
        prefs.flush()
    }

    /** Автоматическая нормализация громкости между треками. */
    fun getNormalizeVolume(): Boolean = prefs.getBoolean(KEY_NORMALIZE_VOL, false)

    fun setNormalizeVolume(on: Boolean) {
        prefs.putBoolean(KEY_NORMALIZE_VOL, on)
        prefs.flush()
    }

    /** Устройство вывода звука mpv: "auto" или имя вида "pipewire/alsa_output...". */
    fun getAudioDevice(): String = prefs.get(KEY_AUDIO_DEVICE, "auto").ifBlank { "auto" }

    fun setAudioDevice(name: String) {
        prefs.put(KEY_AUDIO_DEVICE, name.ifBlank { "auto" })
        prefs.flush()
    }

    val FPS_OPTIONS = listOf(60, 90, 120, 144, 165, 240)

    private const val KEY_FPS_LIMIT = "fps_limit"
    private const val KEY_VSYNC = "vsync"
    private const val KEY_RENDER = "render"
    private const val KEY_CALM = "calm"
    private const val KEY_DYNAMIC_VISUALIZER = "dynamic_visualizer"
    private const val KEY_LANG = "lang"
    private const val KEY_TINT = "tint"
    private const val KEY_TINT_MANUAL = "tint_manual"
    private const val KEY_WALLPAPER = "wallpaper"
    private const val KEY_CROSSFADE_SEC = "crossfade_sec"
    private const val KEY_NORMALIZE_VOL = "normalize_vol"
    private const val KEY_AUDIO_DEVICE = "audio_device"
}
