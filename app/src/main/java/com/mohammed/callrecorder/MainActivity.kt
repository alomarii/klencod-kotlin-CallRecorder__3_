package com.mohammed.callrecorder

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.view.animation.AnimationUtils
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: RecAdapter
    private lateinit var list: RecyclerView
    private lateinit var tvRec: TextView
    private lateinit var emptyLogo: View
    private var wasRecording = false
    private var lastCount = -1
    private lateinit var seek: SeekBar
    private lateinit var tvTime: TextView
    private lateinit var tvPlayName: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvSetupDesc: TextView
    private lateinit var btnToggle: ImageButton
    private lateinit var playerCard: View
    private lateinit var cardSetup: View
    private lateinit var empty: View
    private lateinit var btnPerm: Button
    private lateinit var btnAcc: Button
    private lateinit var btnBattery: Button

    private var player: MediaPlayer? = null
    private var current: Rec? = null
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && p.isPlaying) {
                seek.progress = p.currentPosition
                tvTime.text = fmtDuration(p.currentPosition.toLong()) + " / " + fmtDuration(p.duration.toLong())
            }
            val rec = RecorderService.isRecording
            tvRec.visibility = if (rec) View.VISIBLE else View.GONE
            tvRec.alpha = if ((System.currentTimeMillis() / 500) % 2 == 0L) 1f else 0.45f
            if (wasRecording && !rec) handler.postDelayed({ loadList() }, 4000)
            wasRecording = rec
            handler.postDelayed(this, 300)
        }
    }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshSetup()
            loadList()
            startMonitor()
        }

    private fun requiredPerms(): Array<String> {
        val l = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l.toTypedArray()
    }

    private fun permsGranted() = requiredPerms().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun accEnabled(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains(packageName) && s.contains("CallAccessibilityService")
    }

    private fun batteryOk(): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // دعم الواجهة الكاملة (Edge-to-Edge) في أندرويد 15 وما فوق
        val header = findViewById<View>(R.id.header)
        val headerTop = header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            header.setPadding(header.paddingLeft, headerTop + b.top, header.paddingRight, header.paddingBottom)
            v.setPadding(b.left, 0, b.right, b.bottom)
            insets
        }

        seek = findViewById(R.id.seek)
        tvTime = findViewById(R.id.tvTime)
        tvPlayName = findViewById(R.id.tvPlayName)
        tvCount = findViewById(R.id.tvCount)
        tvSetupDesc = findViewById(R.id.tvSetupDesc)
        btnToggle = findViewById(R.id.btnToggle)
        playerCard = findViewById(R.id.player)
        cardSetup = findViewById(R.id.cardSetup)
        empty = findViewById(R.id.empty)
        btnPerm = findViewById(R.id.btnPerm)
        btnAcc = findViewById(R.id.btnAcc)
        btnBattery = findViewById(R.id.btnBattery)

        adapter = RecAdapter({ play(it) }, { r, v -> showMenu(r, v) })
        list = findViewById(R.id.list)
        tvRec = findViewById(R.id.tvRec)
        emptyLogo = findViewById(R.id.emptyLogo)
        list.layoutAnimation = AnimationUtils.loadLayoutAnimation(this, R.anim.list_anim)
        ObjectAnimator.ofFloat(emptyLogo, "translationY", 0f, -18f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        val swAuto = findViewById<SwitchMaterial>(R.id.swAuto)
        swAuto.isChecked = Prefs.autoRecord(this)
        swAuto.setOnCheckedChangeListener { _, c ->
            Prefs.setAutoRecord(this, c)
            if (c) startMonitor() else stopMonitor()
        }

        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettings() }
        findViewById<View>(R.id.btnClose).setOnClickListener { stopPlayer() }
        btnToggle.setOnClickListener { togglePlay() }

        btnPerm.setOnClickListener { permLauncher.launch(requiredPerms()) }
        btnAcc.setOnClickListener {
            Toast.makeText(this, "فعّل «مسجل المكالمات - تحسين التسجيل»", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnBattery.setOnClickListener {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) player?.seekTo(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        handler.post(ticker)
        if (!permsGranted()) permLauncher.launch(requiredPerms())
    }

    override fun onResume() {
        super.onResume()
        refreshSetup()
        loadList()
        startMonitor()
    }

    // خدمة المراقبة: تبدأ والتطبيق ظاهر (مسموح) وتبقى تنتظر المكالمات
    private fun startMonitor() {
        if (!Prefs.autoRecord(this)) return
        val ok = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_PHONE_STATE).all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!ok) return
        try {
            ContextCompat.startForegroundService(this, Intent(this, RecorderService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun stopMonitor() {
        try { stopService(Intent(this, RecorderService::class.java)) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun refreshSetup() {
        val p = permsGranted()
        val a = accEnabled()
        val b = batteryOk()
        btnPerm.visibility = if (p) View.GONE else View.VISIBLE
        btnAcc.visibility = if (a) View.GONE else View.VISIBLE
        btnBattery.visibility = if (b) View.GONE else View.VISIBLE
        cardSetup.visibility = if (p && a && b) View.GONE else View.VISIBLE
        val sb = StringBuilder()
        sb.append(if (p) "✓ الأذونات ممنوحة\n" else "✗ الأذونات مطلوبة لتسجيل المكالمات وعرض الأسماء\n")
        sb.append(if (a) "✓ خدمة تحسين التسجيل مفعّلة\n" else "✗ خدمة تحسين التسجيل (مهمة لأندرويد 10 وما فوق ليلتقط الميكروفون أثناء المكالمة)\n")
        sb.append(if (b) "✓ التطبيق مستثنى من توفير البطارية" else "✗ استثناء البطارية يمنع النظام من إيقاف التسجيل")
        tvSetupDesc.text = sb.toString()
    }

    private fun loadList() {
        Thread {
            val l = RecStore.load(this)
            runOnUiThread {
                adapter.submit(l)
                if (l.size != lastCount) {
                    lastCount = l.size
                    list.scheduleLayoutAnimation()
                }
                tvCount.text = if (l.isEmpty()) "لا توجد تسجيلات" else "${l.size} تسجيل"
                empty.visibility = if (l.isEmpty()) View.VISIBLE else View.GONE
            }
        }.start()
    }

    // ---------- التشغيل ----------
    private fun play(rec: Rec) {
        if (current?.file?.path == rec.file.path && player != null) {
            togglePlay()
            return
        }
        stopPlayer()
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(rec.file.absolutePath)
            mp.prepare()
            mp.setOnCompletionListener {
                seek.progress = 0
                updatePlayIcons()
            }
            mp.start()
            player = mp
            current = rec
            seek.max = mp.duration
            seek.progress = 0
            tvPlayName.text = rec.name
            tvTime.text = "0:00 / " + fmtDuration(mp.duration.toLong())
            playerCard.visibility = View.VISIBLE
            playerCard.alpha = 0f
            playerCard.translationY = 200f
            playerCard.animate().alpha(1f).translationY(0f).setDuration(300).start()
            updatePlayIcons()
        } catch (e: Exception) {
            Toast.makeText(this, "تعذّر تشغيل التسجيل", Toast.LENGTH_SHORT).show()
            stopPlayer()
        }
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.start()
        updatePlayIcons()
    }

    private fun updatePlayIcons() {
        val playing = player?.isPlaying == true
        btnToggle.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        adapter.setPlaying(current?.file?.path, playing)
    }

    private fun stopPlayer() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        current = null
        playerCard.visibility = View.GONE
        adapter.setPlaying(null, false)
    }

    // ---------- القائمة ----------
    private fun showMenu(rec: Rec, anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "مشاركة")
            menu.add(0, 2, 1, "حذف")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> share(rec)
                    2 -> confirmDelete(rec)
                }
                true
            }
            show()
        }
    }

    private fun share(rec: Rec) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", rec.file)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(i, "مشاركة التسجيل"))
    }

    private fun confirmDelete(rec: Rec) {
        AlertDialog.Builder(this)
            .setTitle("حذف التسجيل")
            .setMessage("هل تريد حذف تسجيل ${rec.name} نهائيًا؟")
            .setPositiveButton("حذف") { _, _ ->
                if (current?.file?.path == rec.file.path) stopPlayer()
                rec.file.delete()
                loadList()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // ---------- الإعدادات ----------
    private fun showSettings() {
        val v = layoutInflater.inflate(R.layout.dialog_settings, null)
        val names = resources.getStringArray(R.array.sources)
        val swSp = v.findViewById<SwitchMaterial>(R.id.swSpeaker)
        swSp.isChecked = Prefs.speaker(this)
        swSp.setOnCheckedChangeListener { _, c -> Prefs.setSpeaker(this, c) }
        val btnSrc = v.findViewById<Button>(R.id.btnSource)
        btnSrc.text = names[Prefs.source(this)]
        btnSrc.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("مصدر الصوت")
                .setSingleChoiceItems(names, Prefs.source(this)) { d, w ->
                    Prefs.setSource(this, w)
                    btnSrc.text = names[w]
                    d.dismiss()
                }
                .show()
        }
        AlertDialog.Builder(this)
            .setTitle("الإعدادات")
            .setView(v)
            .setPositiveButton("تم", null)
            .show()
    }
}