package com.mohammed.callrecorder

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val animators = mutableListOf<Animator>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.splashRoot)) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        val badge = findViewById<View>(R.id.badge)
        val dot = findViewById<View>(R.id.dot)
        val title = findViewById<View>(R.id.title)
        val tagline = findViewById<View>(R.id.tagline)
        val dev = findViewById<View>(R.id.dev)
        val rings = listOf<View>(
            findViewById(R.id.ring1), findViewById(R.id.ring2), findViewById(R.id.ring3)
        )

        // الشعار: يكبر بحركة ارتدادية
        badge.scaleX = 0f
        badge.scaleY = 0f
        badge.alpha = 0f
        badge.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(800).setInterpolator(OvershootInterpolator(1.7f)).start()

        // نقطة التسجيل الحمراء تومض
        dot.scaleX = 0f
        dot.scaleY = 0f
        dot.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(600).setDuration(400)
            .setInterpolator(OvershootInterpolator(2.5f)).start()
        animators.add(ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.15f).apply {
            duration = 600
            startDelay = 1200
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        })

        // موجات صوتية تنتشر حول الشعار
        rings.forEachIndexed { i, r ->
            animators.add(
                ObjectAnimator.ofPropertyValuesHolder(
                    r,
                    PropertyValuesHolder.ofFloat("scaleX", 1f, 2.3f),
                    PropertyValuesHolder.ofFloat("scaleY", 1f, 2.3f),
                    PropertyValuesHolder.ofFloat("alpha", 0.55f, 0f)
                ).apply {
                    duration = 1900
                    startDelay = 600L + i * 600L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = DecelerateInterpolator()
                    start()
                }
            )
        }

        fun fadeUp(v: View, delay: Long) {
            v.translationY = 40f
            v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(600)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        fadeUp(title, 600)
        fadeUp(tagline, 900)
        fadeUp(dev, 1200)

        handler.postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }, 2800)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        animators.forEach { it.cancel() }
        super.onDestroy()
    }
}
