package com.mohammed.callrecorder

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun autoRecord(c: Context) = sp(c).getBoolean("auto", true)
    fun setAutoRecord(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto", v).apply()

    fun speaker(c: Context) = sp(c).getBoolean("speaker", false)
    fun setSpeaker(c: Context, v: Boolean) = sp(c).edit().putBoolean("speaker", v).apply()

    // 0 تلقائي, 1 VOICE_CALL, 2 VOICE_COMMUNICATION, 3 VOICE_RECOGNITION, 4 MIC
    fun source(c: Context) = sp(c).getInt("source", 0)
    fun setSource(c: Context, v: Int) = sp(c).edit().putInt("source", v).apply()
}
