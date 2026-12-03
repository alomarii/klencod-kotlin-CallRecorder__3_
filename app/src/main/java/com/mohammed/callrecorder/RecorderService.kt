package com.mohammed.callrecorder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.CallLog
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File

/**
 * خدمة أمامية تعمل طوال الوقت: تراقب حالة المكالمات وتسجّل تلقائيًا.
 * تُشغَّل من الشاشة الرئيسية (والتطبيق ظاهر) لتكون متوافقة مع قيود أندرويد 12-17.
 */
class RecorderService : Service() {

    companion object {
        @Volatile var isRecording = false
    }

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var incoming = false
    private var startTime = 0L
    private var wasSpeaker = false
    private var speakerChanged = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    private var sources: List<Int> = emptyList()
    private var srcIdx = 0
    private var ampSum = 0
    private var ticks = 0

    private var lastState = TelephonyManager.CALL_STATE_IDLE
    private var registered = false
    private var legacyListener: Any? = null
    private var modernCallback: Any? = null

    private val watchdog = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            try { ampSum += r.maxAmplitude } catch (_: Exception) {}
            ticks++
            if (ticks >= 8) {
                if (ampSum == 0 && srcIdx + 1 < sources.size) {
                    releaseRecorder()
                    startFrom(srcIdx + 1)
                    ticks = 0
                    ampSum = 0
                } else return
            }
            if (recorder != null) handler.postDelayed(this, 500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            goForeground("جاهز لتسجيل المكالمات")
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        registerCallState()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { stopRecording() } catch (_: Exception) {}
        unregisterCallState()
        super.onDestroy()
    }

    // ---------- مراقبة حالة المكالمة ----------
    private fun handleState(state: Int) {
        try {
            when (state) {
                TelephonyManager.CALL_STATE_RINGING -> incoming = true
                TelephonyManager.CALL_STATE_OFFHOOK -> if (lastState != TelephonyManager.CALL_STATE_OFFHOOK) {
                    if (lastState != TelephonyManager.CALL_STATE_RINGING) incoming = false
                    if (Prefs.autoRecord(this)) startRecording()
                }
                else -> {
                    if (lastState == TelephonyManager.CALL_STATE_OFFHOOK) stopRecording()
                    incoming = false
                }
            }
        } catch (_: Exception) {
        }
        lastState = state
    }

    @RequiresApi(31)
    private inner class ModernCb : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = handleState(state)
    }

    @Suppress("DEPRECATION")
    private fun registerCallState() {
        if (registered) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = ModernCb()
                tm.registerTelephonyCallback(mainExecutor, cb)
                modernCallback = cb
            } else {
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) = handleState(state)
                }
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                legacyListener = l
            }
            registered = true
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterCallState() {
        if (!registered) return
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            if (Build.VERSION.SDK_INT >= 31) {
                (modernCallback as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
            } else {
                (legacyListener as? PhoneStateListener)?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Exception) {
        }
        registered = false
    }

    // ---------- الإشعار ----------
    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, "rec")
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("مسجل المكالمات")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun goForeground(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("rec", "تسجيل المكالمات", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
    }

    private fun updateNotification(text: String) {
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(1, buildNotification(text))
        } catch (_: Exception) {}
    }

    // ---------- التسجيل ----------
    private fun startRecording() {
        if (recorder != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) return
        startTime = System.currentTimeMillis()
        val dirTag = if (incoming) "in" else "out"
        file = File(RecStore.dir(this), "call_${startTime}_${dirTag}_unknown.m4a")

        sources = when (Prefs.source(this)) {
            1 -> listOf(MediaRecorder.AudioSource.VOICE_CALL, MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            2 -> listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            3 -> listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            4 -> listOf(MediaRecorder.AudioSource.MIC)
            else -> listOf(MediaRecorder.AudioSource.VOICE_CALL,
                MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        }

        setupSpeaker()

        if (startFrom(0)) {
            ticks = 0
            ampSum = 0
            handler.postDelayed(watchdog, 500)
            isRecording = true
            updateNotification("جارٍ تسجيل المكالمة")
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "callrecorder:rec")
                wakeLock?.acquire(3 * 60 * 60 * 1000L)
            } catch (_: Exception) {}
        } else {
            file = null
        }
    }

    private fun startFrom(idx: Int): Boolean {
        var i = idx
        val f = file ?: return false
        while (i < sources.size) {
            var r: MediaRecorder? = null
            try {
                r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
                r.setAudioSource(sources[i])
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioEncodingBitRate(128000)
                r.setAudioSamplingRate(44100)
                r.setAudioChannels(1)
                r.setOutputFile(f.absolutePath)
                r.prepare()
                r.start()
                recorder = r
                srcIdx = i
                return true
            } catch (e: Throwable) {
                try { r?.release() } catch (_: Throwable) {}
                i++
            }
        }
        return false
    }

    private fun releaseRecorder() {
        recorder?.let {
            try { it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        recorder = null
    }

    private fun setupSpeaker() {
        if (!Prefs.speaker(this)) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            wasSpeaker = am.isSpeakerphoneOn
            speakerChanged = true
            handler.postDelayed({
                try {
                    am.isSpeakerphoneOn = true
                } catch (_: Exception) {}
            }, 1200)
        } catch (_: Exception) {}
    }

    private fun stopRecording() {
        isRecording = false
        handler.removeCallbacksAndMessages(null)
        releaseRecorder()
        if (speakerChanged) {
            try {
                (getSystemService(Context.AUDIO_SERVICE) as AudioManager).isSpeakerphoneOn = wasSpeaker
            } catch (_: Exception) {}
            speakerChanged = false
        }
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null

        val f = file
        file = null
        if (f != null && f.exists()) {
            if (f.length() < 3000) f.delete()
            else {
                val inc = incoming
                val st = startTime
                Thread { finalizeFile(f, inc, st) }.start()
            }
            updateNotification("جاهز لتسجيل المكالمات")
        }
    }

    // يأخذ الرقم واتجاه المكالمة من سجل المكالمات ثم يعيد تسمية الملف
    private fun finalizeFile(f: File, inc0: Boolean, st: Long) {
        var num = ""
        var inc = inc0
        try {
            Thread.sleep(2500)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
                == PackageManager.PERMISSION_GRANTED
            ) {
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
                    null, null, CallLog.Calls.DATE + " DESC"
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val n = c.getString(0) ?: ""
                        val t = c.getInt(1)
                        val d = c.getLong(2)
                        if (d >= st - 60_000) {
                            num = n
                            if (t == CallLog.Calls.OUTGOING_TYPE) inc = false
                            else if (t == CallLog.Calls.INCOMING_TYPE) inc = true
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        try {
            val dirTag = if (inc) "in" else "out"
            val clean = cleanNumber(num).ifEmpty { "unknown" }
            val target = File(f.parentFile, "call_${st}_${dirTag}_$clean.m4a")
            if (target.path != f.path && !target.exists()) f.renameTo(target)
        } catch (_: Throwable) {}
    }
}
