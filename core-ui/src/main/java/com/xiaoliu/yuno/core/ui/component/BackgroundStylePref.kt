package com.xiaoliu.yuno.core.ui.component

import android.content.Context
import android.content.SharedPreferences

/**
 * 歌词页背景风格（用户钦定 2026-12-03）：设置里二选一。
 * - 泼洒：封面取色 → 水墨泼墨（有机墨团 + 飞溅 + 滴痕），切歌时泼出后慢漂
 * - 流动：3.6.8 的三团 palette 渐变路线，对比度增强版
 */
enum class BackgroundStyle(val id: String, val label: String) {
    INK("ink", "泼洒"),
    FLOW("flow", "流动");

    companion object {
        val DEFAULT = INK

        fun fromId(id: String?): BackgroundStyle =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

object BackgroundStylePref {

    private const val PREFS_NAME = "yuno_settings"
    private const val KEY_STYLE = "bg_style"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    var style: BackgroundStyle = BackgroundStyle.DEFAULT
        private set

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            style = BackgroundStyle.fromId(prefs?.getString(KEY_STYLE, null))
        }
    }

    fun setStyle(next: BackgroundStyle) {
        style = next
        prefs?.edit()?.putString(KEY_STYLE, next.id)?.apply()
    }
}
