package com.vybe.player

import android.content.Context

/** Preferencias do app (iguais em espirito ao ~/.vybe_settings.json do computador). */
object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("vybe", Context.MODE_PRIVATE)

    /** Formatos que o player NAO mostra (os desmarcados em Config). */
    fun ignoredFormats(ctx: Context): Set<String> = sp(ctx).getStringSet("ignored", emptySet())?.toSet() ?: emptySet()
    fun setIgnoredFormats(ctx: Context, value: Set<String>) = sp(ctx).edit().putStringSet("ignored", value).apply()

    fun wallpaper(ctx: Context) = sp(ctx).getBoolean("wallpaper", true)
    fun setWallpaper(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean("wallpaper", value).apply()

    fun format(ctx: Context) = sp(ctx).getString("format", "mp3") ?: "mp3"
    fun setFormat(ctx: Context, value: String) = sp(ctx).edit().putString("format", value).apply()
    fun mp3Kbps(ctx: Context) = sp(ctx).getInt("mp3_kbps", 192)
    fun setMp3Kbps(ctx: Context, value: Int) = sp(ctx).edit().putInt("mp3_kbps", value).apply()
    fun mp4Height(ctx: Context) = sp(ctx).getInt("mp4_height", 720)
    fun setMp4Height(ctx: Context, value: Int) = sp(ctx).edit().putInt("mp4_height", value).apply()

    /** Ordem de cada playlist: original, az, za, recent, old, reverse ou custom. */
    fun sortMode(ctx: Context, playlist: String) = sp(ctx).getString("sort:$playlist", "original") ?: "original"
    fun setSortMode(ctx: Context, playlist: String, mode: String) = sp(ctx).edit().putString("sort:$playlist", mode).apply()

    /** Ordem personalizada: nomes de arquivo (assim sobrevive a renomear a playlist). */
    fun order(ctx: Context, playlist: String): List<String> =
        (sp(ctx).getString("order:$playlist", "") ?: "").split("\n").filter { it.isNotBlank() }
    fun setOrder(ctx: Context, playlist: String, files: List<String>) =
        sp(ctx).edit().putString("order:$playlist", files.joinToString("\n")).apply()

    fun moveKeys(ctx: Context, old: String, new: String) {
        val p = sp(ctx)
        p.edit()
            .putString("sort:$new", p.getString("sort:$old", "original"))
            .putString("order:$new", p.getString("order:$old", ""))
            .remove("sort:$old").remove("order:$old").apply()
    }
}
