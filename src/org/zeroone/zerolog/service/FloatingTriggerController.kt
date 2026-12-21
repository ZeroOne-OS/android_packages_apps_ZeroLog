/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Lightweight, draggable floating mini pill overlay for reproducing bugs in any app/game:
 * - Rec / Stop recording
 * - ★ Drop Marker (writes searchable ZEROLOG MARKER #N into logcat & active recording)
 * - ⏱ Dump Blackbox rolling buffer (or save last 2m instantly)
 * - × Dismiss overlay
 *
 * Uses native Android Views (no Compose / no blur) so it costs negligible RAM and never
 * interferes with 120Hz games or SurfaceFlinger blur surfaces.
 */
object FloatingTriggerController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _isVisible = MutableStateFlow(false)
    val isVisible: StateFlow<Boolean> = _isVisible.asStateFlow()

    @Volatile
    private var rootView: View? = null
    @Volatile
    private var recButton: TextView? = null
    @Volatile
    private var windowManager: WindowManager? = null

    fun toggle(context: Context) {
        if (_isVisible.value) hide() else show(context)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            if (rootView != null) {
                refreshRecBadge()
                return@post
            }
            val wm = appCtx.getSystemService(WindowManager::class.java) ?: return@post
            val density = appCtx.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            val container = LinearLayout(appCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#E614191D"))
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
                elevation = dp(8).toFloat()
            }

            fun makePillButton(text: String, textColor: Int, bgColor: Int): TextView {
                return TextView(appCtx).apply {
                    this.text = text
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(16).toFloat()
                        setColor(bgColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginEnd = dp(5)
                    }
                }
            }

            val recBtn = makePillButton(
                text = if (LogRecorderService.status.value.isRecording) "■ STOP" else "● REC",
                textColor = Color.parseColor("#FFF87171"),
                bgColor = Color.parseColor("#2EF87171"),
            )
            recBtn.setOnClickListener {
                if (LogRecorderService.status.value.isRecording) {
                    LogRecorderService.stop(appCtx)
                    recBtn.text = "● REC"
                    Toast.makeText(appCtx, "ZeroLog recording saved", Toast.LENGTH_SHORT).show()
                } else {
                    LogRecorderService.start(appCtx, sourceTag = "overlay")
                    recBtn.text = "■ STOP"
                    Toast.makeText(appCtx, "ZeroLog recording started", Toast.LENGTH_SHORT).show()
                }
            }

            val markBtn = makePillButton(
                text = "★ MARK",
                textColor = Color.parseColor("#FFFBBF24"),
                bgColor = Color.parseColor("#2EFBBF24"),
            )
            markBtn.setOnClickListener {
                val n = LogRecorderService.dropMarker("overlay")
                markBtn.text = "★ #$n"
                Toast.makeText(appCtx, "Dropped ZeroLog Marker #$n", Toast.LENGTH_SHORT).show()
                mainHandler.postDelayed({ markBtn.text = "★ MARK" }, 1200L)
            }

            val bbBtn = makePillButton(
                text = "⏱ DUMP",
                textColor = Color.parseColor("#FF5EEAD4"),
                bgColor = Color.parseColor("#295EEAD4"),
            )
            bbBtn.setOnClickListener {
                ZeroLogAutomationService.dumpBlackboxNow(appCtx)
                Toast.makeText(appCtx, "Dumping rolling buffer + dmesg…", Toast.LENGTH_SHORT).show()
            }

            val closeBtn = TextView(appCtx).apply {
                text = "✕"
                setTextColor(Color.parseColor("#FFB0BEC5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { hide() }
            }

            container.addView(recBtn)
            container.addView(markBtn)
            container.addView(bbBtn)
            container.addView(closeBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(16)
                y = dp(140)
            }

            // Smooth drag gesture across the entire pill
            var startX = 0
            var startY = 0
            var touchX = 0f
            var touchY = 0f
            var dragging = false
            container.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = ev.rawX
                        touchY = ev.rawY
                        dragging = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - touchX).toInt()
                        val dy = (ev.rawY - touchY).toInt()
                        if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                            dragging = true
                            params.x = startX + dx
                            params.y = startY + dy
                            runCatching { wm.updateViewLayout(container, params) }
                            true
                        } else {
                            false
                        }
                    }
                    MotionEvent.ACTION_UP -> dragging
                    else -> false
                }
            }

            runCatching {
                wm.addView(container, params)
                windowManager = wm
                rootView = container
                recButton = recBtn
                _isVisible.value = true
            }.onFailure {
                Toast.makeText(appCtx, "Overlay unavailable: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun refreshRecBadge() {
        mainHandler.post {
            recButton?.text = if (LogRecorderService.status.value.isRecording) "■ STOP" else "● REC"
        }
    }

    fun hide() {
        mainHandler.post {
            val view = rootView
            val wm = windowManager
            if (view != null && wm != null) {
                runCatching { wm.removeView(view) }
            }
            rootView = null
            recButton = null
            windowManager = null
            _isVisible.value = false
        }
    }
}
