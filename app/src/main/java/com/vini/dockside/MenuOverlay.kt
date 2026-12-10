package com.vini.dockside

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

data class MenuItem(
    val label: String,
    val enabled: Boolean = true,
    val onLeft: (() -> Unit)? = null,
    val onRight: (() -> Unit)? = null,
    val progress: Int? = null,
    val tag: Any? = null,
    val action: () -> Unit,
)

data class StatusInfo(
    val clock: String,
    val thorPercent: Int?,
    val thorCharging: Boolean,
    val padPercent: Int?,
)

data class QuickGridItem(
    val id: Int,
    val title: String,
    val isActive: Boolean = false,
    val action: () -> Unit
)

data class MediaCardData(
    val appName: String,
    val sessionTime: String,
    val trackTitle: String?,
    val trackArtist: String?,
    val isPlaying: Boolean
)

data class ModalDialogData(
    val title: String,
    val options: List<MenuItem>,
    val selectedIndex: Int
)

data class TelemetryData(
    val socTemp: Float,
    val fanName: String,
    val thorBattery: Int?,
    val isCharging: Boolean,
    val bypass: Boolean,
    val limit80: Boolean,
    val padBattery: Int?
)

private fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

private class RowViews(
    val container: LinearLayout,
    val accent: View,
    val label: TextView,
    val track: LinearLayout?,
    val fill: View?,
    val rest: View?,
    val valueLabel: TextView?
)

private class TileViews(
    val container: LinearLayout,
    val titleTv: TextView
)

/**
 * Janela de overlay (TYPE_ACCESSIBILITY_OVERLAY) na tela externa.
 * Steam Big Picture side-panel + Glassmorphism UI + Sub-List + Media Card + Modais + Telemetria.
 */
class MenuOverlay(private val service: AccessibilityService) {
    private val ui = Handler(Looper.getMainLooper())

    private var manager: WindowManager? = null
    private var root: FrameLayout? = null
    private var sidePanel: View? = null
    private var card: View? = null
    private var clockView: TextView? = null
    private var thorView: TextView? = null
    private var padView: TextView? = null
    private var gridContainer: LinearLayout? = null
    private var tabsRow: LinearLayout? = null
    private var headingView: TextView? = null
    private var listScrollView: ScrollView? = null
    private var rowsBox: LinearLayout? = null
    private var cursor: MouseCursorView? = null
    private var shownDisplay: Display? = null
    private val rows = mutableListOf<RowViews>()
    private val tiles = mutableListOf<TileViews>()

    // Sub-List (Quick Apps)
    private var subPanelFrame: FrameLayout? = null
    private var subRowsBox: LinearLayout? = null
    private val subRows = mutableListOf<RowViews>()

    // Floating Media Card
    private var mediaCardView: LinearLayout? = null
    private var mediaAppNameTv: TextView? = null
    private var mediaSessionTimeTv: TextView? = null
    private var mediaTrackTitleTv: TextView? = null
    private var mediaTrackArtistTv: TextView? = null
    private var mediaPlayBtnTv: TextView? = null

    // Telemetry HUD (Bottom-Right)
    private var telemetryFrame: LinearLayout? = null
    private var telemetryTv: TextView? = null

    // Centered Modal Dialog
    private var modalOverlay: FrameLayout? = null
    private var modalTitleTv: TextView? = null
    private var modalScrollView: ScrollView? = null
    private var modalBox: LinearLayout? = null
    private val modalRows = mutableListOf<RowViews>()

    var onKey: ((KeyEvent) -> Boolean)? = null
    var onMotion: ((MotionEvent) -> Boolean)? = null
    var statusProvider: (() -> StatusInfo)? = null

    val isShown: Boolean get() = root != null
    val displayId: Int get() = shownDisplay?.displayId ?: Display.DEFAULT_DISPLAY

    fun hasWindowFocus(): Boolean = root?.hasWindowFocus() ?: false

    private val statusTick = object : Runnable {
        override fun run() {
            if (root == null) return
            refreshStatus()
            ui.postDelayed(this, 10_000L)
        }
    }

    fun show(display: Display) {
        hide()
        val ctx: Context = if (Build.VERSION.SDK_INT >= 31) {
            service.createWindowContext(
                display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null
            )
        } else {
            service.createDisplayContext(display)
        }
        val wm = ctx.getSystemService(WindowManager::class.java)

        val metrics = ctx.resources.displayMetrics
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val defaultWmDispId = try { wm.defaultDisplay?.displayId ?: -1 } catch (_: Throwable) { -1 }
        val allDisplaysStr = dm?.displays?.joinToString { "#${it.displayId}:\"${it.name}\":st=${it.state}" } ?: "none"

        KeyLog.note("[win] DISPLAY: targetDisplay=#${display.displayId}:\"${display.name}\"(${metrics.widthPixels}x${metrics.heightPixels},dpi=${metrics.densityDpi}) wmDefaultDisp=#$defaultWmDispId allDisplays=[$allDisplaysStr]")

        val clock = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val thor = TextView(ctx).apply {
            setTextColor(0xFFB0B5BA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            visibility = View.GONE
        }
        val pad = TextView(ctx).apply {
            setTextColor(0xFFB0B5BA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            visibility = View.GONE
        }
        val statusBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(clock)
            addView(thor)
            addView(pad)
        }

        val titleTv = TextView(ctx).apply {
            text = "Dockside"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                statusBox,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val divider1 = View(ctx).apply { setBackgroundColor(0x1AFFFFFF) }

        // Top Quick-Action Grid (3x2 Tiles)
        val gridBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }

        val divider2 = View(ctx).apply { setBackgroundColor(0x1AFFFFFF) }

        // 3 Tabs Bar
        val tabs = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
            background = GradientDrawable().apply {
                setColor(0x18FFFFFF)
                cornerRadius = ctx.dp(10).toFloat()
            }
            visibility = View.GONE
        }

        val heading = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, ctx.dp(8), 0, ctx.dp(4))
            visibility = View.GONE
        }

        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val scrollBox = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                box,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        val panelWidth = (metrics.widthPixels * 0.21f).toInt().coerceIn(ctx.dp(280), ctx.dp(340))
        val panelBgColor = 0xCC0F141E.toInt()

        val panelContent = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(14))
            background = GradientDrawable().apply {
                setColor(panelBgColor)
            }
            addView(header)
            addView(
                divider1,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1)).apply {
                    topMargin = ctx.dp(8)
                    bottomMargin = ctx.dp(8)
                }
            )
            addView(
                gridBox,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            addView(
                divider2,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1)).apply {
                    topMargin = ctx.dp(8)
                    bottomMargin = ctx.dp(8)
                }
            )
            addView(
                tabs,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(36)
                )
            )
            addView(heading)
            addView(
                scrollBox,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                ).apply {
                    topMargin = ctx.dp(8)
                }
            )
        }

        val borderRight = View(ctx).apply { setBackgroundColor(0x28FFFFFF) }

        val sidePanel = FrameLayout(ctx).apply {
            addView(
                panelContent,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                borderRight,
                FrameLayout.LayoutParams(ctx.dp(1), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
            )
        }

        // Sub-Panel (Quick Apps Right-Side Sub-List)
        val sHeaderTv = TextView(ctx).apply {
            text = "Apps Rápidos"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val sDiv = View(ctx).apply { setBackgroundColor(0x1AFFFFFF) }
        val sBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val sScroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(sBox, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val subPanelCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
            background = GradientDrawable().apply {
                setColor(panelBgColor)
                setStroke(ctx.dp(1), 0x4DFFFFFF)
                cornerRadius = ctx.dp(12).toFloat()
            }
            addView(sHeaderTv)
            addView(sDiv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1)).apply {
                topMargin = ctx.dp(6)
                bottomMargin = ctx.dp(6)
            })
            addView(sScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val subPanelLayout = FrameLayout(ctx).apply {
            visibility = View.GONE
            addView(subPanelCard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // Floating "Now Playing" Media Card (Top-Right)
        val mAppTv = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val mTimerTv = TextView(ctx).apply {
            setTextColor(0xFF5CC8FF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0x265CC8FF.toInt())
                cornerRadius = ctx.dp(6).toFloat()
            }
            setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
        }
        val mHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(mAppTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(mTimerTv)
        }

        val mDiv = View(ctx).apply { setBackgroundColor(0x1AFFFFFF) }

        val mTitleTv = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val mArtistTv = TextView(ctx).apply {
            setTextColor(0xFFB0B5BA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }

        val mControlsBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val prevBtnTv = TextView(ctx).apply {
            text = "[LB] ◄◄"
            setTextColor(0xFFB0B5BA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0x1AFFFFFF)
                cornerRadius = ctx.dp(6).toFloat()
            }
            setPadding(ctx.dp(6), ctx.dp(3), ctx.dp(6), ctx.dp(3))
        }

        val playBtnTv = TextView(ctx).apply {
            text = "[A/R2] ▶"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0x33FFFFFF)
                cornerRadius = ctx.dp(6).toFloat()
            }
            setPadding(ctx.dp(8), ctx.dp(3), ctx.dp(8), ctx.dp(3))
        }

        val nextBtnTv = TextView(ctx).apply {
            text = "[RB] ►►"
            setTextColor(0xFFB0B5BA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0x1AFFFFFF)
                cornerRadius = ctx.dp(6).toFloat()
            }
            setPadding(ctx.dp(6), ctx.dp(3), ctx.dp(6), ctx.dp(3))
        }

        mControlsBox.addView(prevBtnTv)
        mControlsBox.addView(playBtnTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = ctx.dp(6)
            rightMargin = ctx.dp(6)
        })
        mControlsBox.addView(nextBtnTv)

        val mediaCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
            background = GradientDrawable().apply {
                setColor(0xE00F141E.toInt())
                setStroke(ctx.dp(1), 0x45FFFFFF)
                cornerRadius = ctx.dp(14).toFloat()
            }
            if (Build.VERSION.SDK_INT >= 21) {
                elevation = ctx.dp(6).toFloat()
            }
            addView(mHeader)
            addView(
                mDiv,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1)).apply {
                    topMargin = ctx.dp(8)
                    bottomMargin = ctx.dp(8)
                }
            )
            addView(mTitleTv)
            addView(mArtistTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ctx.dp(2)
            })
            addView(mControlsBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ctx.dp(8)
            })
        }

        // Telemetry HUD Pill (Bottom-Right)
        val telemTextTv = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val telemBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(8))
            background = GradientDrawable().apply {
                setColor(0xE00F141E.toInt())
                setStroke(ctx.dp(1), 0x45FFFFFF)
                cornerRadius = ctx.dp(12).toFloat()
            }
            if (Build.VERSION.SDK_INT >= 21) {
                elevation = ctx.dp(6).toFloat()
            }
            visibility = View.GONE
            addView(telemTextTv)
        }

        // Centered Modal Dialog (Power, App Picker, Confirmation)
        val mDlgTitle = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val mDlgBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val mDlgScroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(mDlgBox, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val modalCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(18), ctx.dp(20), ctx.dp(18))
            background = GradientDrawable().apply {
                setColor(0xF014181F.toInt())
                setStroke(ctx.dp(1), 0x4DFFFFFF)
                cornerRadius = ctx.dp(16).toFloat()
            }
            addView(mDlgTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ctx.dp(14)
            })
            addView(mDlgScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        val modalOverlayFrame = FrameLayout(ctx).apply {
            setBackgroundColor(0x80000000.toInt())
            visibility = View.GONE
            addView(
                modalCard,
                FrameLayout.LayoutParams(ctx.dp(400), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )
        }

        // Mouse Cursor ~1% of screen width
        val cursorWidth = (metrics.widthPixels * 0.01f).toInt().coerceIn(ctx.dp(12), ctx.dp(24))
        val cursorHeight = (cursorWidth * 1.5f).toInt()
        val cursorView = MouseCursorView(ctx).apply { visibility = View.GONE }

        val frame = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val handled = this@MenuOverlay.onKey?.invoke(event) ?: false
                if (handled) return true
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                val handled = this@MenuOverlay.onMotion?.invoke(event) ?: false
                if (handled) return true
                return super.dispatchGenericMotionEvent(event)
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                KeyLog.note("[win] onWindowFocusChanged: hasWindowFocus=$hasWindowFocus isAttached=$isAttachedToWindow isFocused=$isFocused findFocus=${findFocus()?.javaClass?.simpleName}")
            }
        }.apply {
            isFocusable = true
            isFocusableInTouchMode = true
            addView(
                sidePanel,
                FrameLayout.LayoutParams(
                    panelWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START or Gravity.TOP
                )
            )
            addView(
                subPanelLayout,
                FrameLayout.LayoutParams(
                    ctx.dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.TOP
                ).apply {
                    leftMargin = panelWidth + ctx.dp(8)
                    topMargin = ctx.dp(90)
                }
            )
            addView(
                mediaCard,
                FrameLayout.LayoutParams(
                    ctx.dp(260), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP
                ).apply {
                    topMargin = ctx.dp(18)
                    rightMargin = ctx.dp(18)
                }
            )
            addView(
                telemBox,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM
                ).apply {
                    bottomMargin = ctx.dp(18)
                    rightMargin = ctx.dp(18)
                }
            )
            addView(
                modalOverlayFrame,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(cursorView, FrameLayout.LayoutParams(cursorWidth, cursorHeight))
        }

        val isExternal = display.displayId != Display.DEFAULT_DISPLAY
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            if (isExternal) {
                dimAmount = 0.0f
            } else {
                dimAmount = 0.38f
                if (Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled) {
                    this.flags = this.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    setBlurBehindRadius(ctx.dp(12))
                }
            }
        }

        val blurRadius = if (!isExternal && Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled) ctx.dp(12) else 0
        val crossBlurEnabled = if (Build.VERSION.SDK_INT >= 31) wm.isCrossWindowBlurEnabled else false

        KeyLog.note("[win] PARAMS: type=${lp.type} size=${lp.width}x${lp.height} gravity=${lp.gravity} format=${lp.format} flags=0x${Integer.toHexString(lp.flags)} dimAmount=${lp.dimAmount} blurRadius=$blurRadius crossBlurEnabled=$crossBlurEnabled")

        try {
            wm.addView(frame, lp)
            manager = wm
            root = frame
            this.sidePanel = sidePanel
            card = panelContent
            clockView = clock
            thorView = thor
            padView = pad
            gridContainer = gridBox
            tabsRow = tabs
            headingView = heading
            listScrollView = scrollBox
            rowsBox = box

            subPanelFrame = subPanelLayout
            subRowsBox = sBox

            mediaCardView = mediaCard
            mediaAppNameTv = mAppTv
            mediaSessionTimeTv = mTimerTv
            mediaTrackTitleTv = mTitleTv
            mediaTrackArtistTv = mArtistTv
            mediaPlayBtnTv = playBtnTv

            telemetryFrame = telemBox
            telemetryTv = telemTextTv

            modalOverlay = modalOverlayFrame
            modalTitleTv = mDlgTitle
            modalScrollView = mDlgScroll
            modalBox = mDlgBox

            cursor = cursorView
            shownDisplay = display

            frame.post { frame.requestFocus() }

            KeyLog.note("[win] addView done: isAttached=${frame.isAttachedToWindow} hasWindowFocus=${frame.hasWindowFocus()} isFocused=${frame.isFocused} findFocus=${frame.findFocus()?.javaClass?.simpleName}")
            ui.postDelayed({
                KeyLog.note("[win] postCheck 200ms: isAttached=${frame.isAttachedToWindow} hasWindowFocus=${frame.hasWindowFocus()} isFocused=${frame.isFocused} findFocus=${frame.findFocus()?.javaClass?.simpleName}")
            }, 200L)

            refreshStatus()
            ui.postDelayed(statusTick, 10_000L)
        } catch (e: Exception) {
            KeyLog.note("overlay falhou: ${e.message}")
        }
    }

    fun setPage(
        heading: String?,
        tabs: List<String>?,
        activeTab: Int,
        gridItems: List<QuickGridItem>?,
        gridSelected: Int?,
        items: List<MenuItem>,
        listSelected: Int?,
        subListItems: List<MenuItem>?,
        subListSelected: Int?,
        mediaData: MediaCardData?,
        mediaFocused: Boolean,
        modalData: ModalDialogData?,
        telemetryData: TelemetryData?
    ) {
        val ctx = root?.context ?: return

        // 1. Grid 3x2
        val gBox = gridContainer
        if (gBox != null) {
            gBox.removeAllViews()
            tiles.clear()
            if (gridItems != null && gridItems.size == 6) {
                gBox.visibility = View.VISIBLE
                val row0 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                val row1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

                for (i in 0..5) {
                    val gItem = gridItems[i]
                    val isFocused = (gridSelected == i)
                    val tile = createTile(ctx, gItem, isFocused)
                    tiles += tile
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = if (i % 3 == 0) 0 else ctx.dp(3)
                        rightMargin = if (i % 3 == 2) 0 else ctx.dp(3)
                    }
                    if (i < 3) row0.addView(tile.container, lp) else row1.addView(tile.container, lp)
                }

                gBox.addView(row0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                gBox.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ctx.dp(4)
                })
            } else {
                gBox.visibility = View.GONE
            }
        }

        // 2. Tabs Row
        val strip = tabsRow
        if (strip != null) {
            strip.removeAllViews()
            if (tabs == null) {
                strip.visibility = View.GONE
            } else {
                strip.visibility = View.VISIBLE
                tabs.forEachIndexed { i, label ->
                    val active = i == activeTab
                    val tv = TextView(ctx).apply {
                        text = label
                        gravity = Gravity.CENTER
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        setTextColor(if (active) Color.WHITE else 0x99FFFFFF.toInt())
                        setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                        background = if (active) GradientDrawable().apply {
                            setColor(0x33FFFFFF)
                            cornerRadius = ctx.dp(8).toFloat()
                        } else null
                    }
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    lp.leftMargin = ctx.dp(2)
                    lp.rightMargin = ctx.dp(2)
                    strip.addView(tv, lp)
                }
            }
        }

        // 3. Heading
        headingView?.apply {
            text = heading ?: ""
            visibility = if (heading == null) View.GONE else View.VISIBLE
        }

        // 4. List Items Box
        val box = rowsBox
        if (box != null) {
            box.removeAllViews()
            rows.clear()
            items.forEach { item -> addRow(box, ctx, item, isModal = false, isSub = false) }
        }

        // 5. Quick Apps Sub-List (Right-Side Sub-Panel)
        val subFrame = subPanelFrame
        val subBox = subRowsBox
        if (subFrame != null && subBox != null) {
            if (subListItems != null) {
                subFrame.visibility = View.VISIBLE
                subBox.removeAllViews()
                subRows.clear()
                subListItems.forEach { item -> addRow(subBox, ctx, item, isModal = false, isSub = true) }
                renderSubList(subListItems, subListSelected)
            } else {
                subFrame.visibility = View.GONE
            }
        }

        // 6. Floating Media Card
        if (mediaData != null) {
            mediaAppNameTv?.text = mediaData.appName
            mediaSessionTimeTv?.text = mediaData.sessionTime
            mediaTrackTitleTv?.text = mediaData.trackTitle ?: "Nenhuma mídia em reprodução"
            mediaTrackArtistTv?.text = mediaData.trackArtist ?: ""
            mediaPlayBtnTv?.text = if (mediaData.isPlaying) "[A/R2] ❚❚" else "[A/R2] ▶"

            mediaCardView?.background = GradientDrawable().apply {
                setColor(if (mediaFocused) 0xF0162030.toInt() else 0xE00F141E.toInt())
                setStroke(ctx.dp(if (mediaFocused) 2 else 1), if (mediaFocused) 0xFF5CC8FF.toInt() else 0x45FFFFFF)
                cornerRadius = ctx.dp(14).toFloat()
            }
            if (Build.VERSION.SDK_INT >= 21) {
                mediaCardView?.elevation = ctx.dp(6).toFloat()
            }
        }

        // 7. Telemetry HUD
        val tFrame = telemetryFrame
        val tTv = telemetryTv
        if (tFrame != null && tTv != null) {
            if (telemetryData != null) {
                tFrame.visibility = View.VISIBLE
                val tempStr = "${telemetryData.socTemp.toInt()}°C"
                val thorStr = if (telemetryData.thorBattery != null) "Thor ${telemetryData.thorBattery}%" + (if (telemetryData.isCharging) " ⚡" else "") + (if (telemetryData.bypass) " [Bypass]" else if (telemetryData.limit80) " [80%]" else "") else ""
                val padStr = if (telemetryData.padBattery != null) " · Controle ${telemetryData.padBattery}%" else ""
                tTv.text = "🌡️ $tempStr  ·  Cooler ${telemetryData.fanName}  ·  $thorStr$padStr"
            } else {
                tFrame.visibility = View.GONE
            }
        }

        // 8. Modal Dialog
        val mOverlay = modalOverlay
        val mBox = modalBox
        if (mOverlay != null && mBox != null) {
            if (modalData != null) {
                mOverlay.visibility = View.VISIBLE
                modalTitleTv?.text = modalData.title
                mBox.removeAllViews()
                modalRows.clear()
                modalData.options.forEach { item -> addRow(mBox, ctx, item, isModal = true, isSub = false) }
                renderModal(modalData.options, modalData.selectedIndex)
            } else {
                mOverlay.visibility = View.GONE
            }
        }

        render(items, listSelected)
    }

    private fun createTile(ctx: Context, item: QuickGridItem, focused: Boolean): TileViews {
        val tTv = TextView(ctx).apply {
            text = item.title
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(if (focused || item.isActive) Color.WHITE else 0xCCFFFFFF.toInt())
            setTypeface(typeface, if (focused || item.isActive) Typeface.BOLD else Typeface.NORMAL)
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(3), ctx.dp(4), ctx.dp(3), ctx.dp(4))
            minimumHeight = ctx.dp(38)
            background = GradientDrawable().apply {
                val bgCol = when {
                    focused -> 0x33FFFFFF
                    item.isActive -> 0x265CC8FF.toInt()
                    else -> 0x1AFFFFFF
                }
                setColor(bgCol)
                setStroke(
                    ctx.dp(if (focused || item.isActive) 2 else 1),
                    if (focused || item.isActive) 0xFF5CC8FF.toInt() else 0x28FFFFFF
                )
                cornerRadius = ctx.dp(8).toFloat()
            }
            addView(tTv)
        }

        return TileViews(container, tTv)
    }

    private fun addRow(box: LinearLayout, ctx: Context, item: MenuItem, isModal: Boolean, isSub: Boolean) {
        val accent = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(0xFF5CC8FF.toInt())
                cornerRadius = ctx.dp(2).toFloat()
            }
            visibility = View.INVISIBLE
        }

        val label = TextView(ctx).apply {
            text = item.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }

        var track: LinearLayout? = null
        var fill: View? = null
        var rest: View? = null
        var valueLabel: TextView? = null

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(10), ctx.dp(6))
            minimumHeight = ctx.dp(38)

            addView(
                accent,
                LinearLayout.LayoutParams(ctx.dp(4), ctx.dp(16)).apply {
                    rightMargin = ctx.dp(6)
                }
            )
            addView(
                label,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        if (item.progress != null) {
            val vTv = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF5CC8FF.toInt())
            }
            val f = View(ctx)
            val r = View(ctx)
            val t = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 100f
                addView(f, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f))
                addView(r, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100f))
            }

            container.addView(
                vTv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    rightMargin = ctx.dp(6)
                }
            )
            container.addView(
                t,
                LinearLayout.LayoutParams(ctx.dp(80), ctx.dp(7))
            )

            track = t
            fill = f
            rest = r
            valueLabel = vTv
        }

        box.addView(
            container,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = ctx.dp(4)
            }
        )

        val rowObj = RowViews(container, accent, label, track, fill, rest, valueLabel)
        when {
            isModal -> modalRows += rowObj
            isSub -> subRows += rowObj
            else -> rows += rowObj
        }
    }

    fun render(items: List<MenuItem>, selected: Int?) {
        val ctx = root?.context ?: return
        val rowRadius = ctx.dp(8).toFloat()
        val barRadius = ctx.dp(4).toFloat()

        rows.forEachIndexed { i, r ->
            val item = items.getOrNull(i) ?: return@forEachIndexed
            val focused = (selected != null && i == selected)

            r.label.text = item.label
            r.label.setTextColor(
                when {
                    !item.enabled -> 0xFF6B7075.toInt()
                    focused -> Color.WHITE
                    else -> 0xCCFFFFFF.toInt()
                }
            )
            r.label.setTypeface(null, if (focused) Typeface.BOLD else Typeface.NORMAL)

            r.container.background = if (focused) GradientDrawable().apply {
                setColor(0x26FFFFFF)
                setStroke(ctx.dp(1), 0x4DFFFFFF)
                cornerRadius = rowRadius
            } else null

            r.accent.visibility = if (focused && item.enabled) View.VISIBLE else View.INVISIBLE

            val pct = item.progress?.coerceIn(0, 100)
            val fill = r.fill
            val rest = r.rest
            val track = r.track
            val vLabel = r.valueLabel

            if (pct != null && fill != null && rest != null && track != null) {
                setWeight(fill, pct.toFloat())
                setWeight(rest, (100 - pct).toFloat())

                if (vLabel != null) {
                    vLabel.text = if (pct == 0) "Mudo" else "$pct%"
                    vLabel.setTextColor(if (focused) 0xFF5CC8FF.toInt() else 0x99FFFFFF.toInt())
                }

                track.background = GradientDrawable().apply {
                    setColor(if (focused) 0x33FFFFFF else 0x24FFFFFF)
                    cornerRadius = barRadius
                }
                fill.background = GradientDrawable().apply {
                    setColor(if (focused) 0xFF5CC8FF.toInt() else 0xCC5CC8FF.toInt())
                    cornerRadius = barRadius
                }
            }
        }

        if (selected != null && selected in rows.indices) {
            val selContainer = rows[selected].container
            listScrollView?.post {
                val y = selContainer.top
                listScrollView?.smoothScrollTo(0, y)
            }
        }
    }

    private fun renderSubList(options: List<MenuItem>, selected: Int?) {
        val ctx = root?.context ?: return
        val rowRadius = ctx.dp(8).toFloat()

        subRows.forEachIndexed { i, r ->
            val item = options.getOrNull(i) ?: return@forEachIndexed
            val focused = (selected != null && i == selected)

            r.label.text = item.label
            r.label.setTextColor(if (focused) Color.WHITE else 0xCCFFFFFF.toInt())
            r.label.setTypeface(null, if (focused) Typeface.BOLD else Typeface.NORMAL)

            r.container.background = if (focused) GradientDrawable().apply {
                setColor(0x33FFFFFF)
                setStroke(ctx.dp(1), 0xFF5CC8FF.toInt())
                cornerRadius = rowRadius
            } else null

            r.accent.visibility = if (focused && item.enabled) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun renderModal(options: List<MenuItem>, selected: Int) {
        val ctx = root?.context ?: return
        val rowRadius = ctx.dp(8).toFloat()

        modalRows.forEachIndexed { i, r ->
            val item = options.getOrNull(i) ?: return@forEachIndexed
            val focused = (i == selected)

            r.label.text = item.label
            r.label.setTextColor(if (focused) Color.WHITE else 0xCCFFFFFF.toInt())
            r.label.setTypeface(null, if (focused) Typeface.BOLD else Typeface.NORMAL)

            r.container.background = if (focused) GradientDrawable().apply {
                setColor(0x33FFFFFF)
                setStroke(ctx.dp(1), 0xFF5CC8FF.toInt())
                cornerRadius = rowRadius
            } else null

            r.accent.visibility = if (focused && item.enabled) View.VISIBLE else View.INVISIBLE
        }

        if (selected in modalRows.indices) {
            val selContainer = modalRows[selected].container
            modalScrollView?.post {
                val y = selContainer.top
                modalScrollView?.smoothScrollTo(0, y)
            }
        }
    }

    private fun setWeight(v: View, weight: Float) {
        val lp = v.layoutParams as LinearLayout.LayoutParams
        lp.weight = weight
        v.layoutParams = lp
    }

    fun refreshStatus() {
        val s = statusProvider?.invoke() ?: return
        clockView?.text = s.clock
        thorView?.apply {
            if (s.thorPercent == null) {
                visibility = View.GONE
            } else {
                text = "Thor ${s.thorPercent}%" + if (s.thorCharging) " \u26A1" else ""
                visibility = View.VISIBLE
            }
        }
        padView?.apply {
            if (s.padPercent == null) {
                visibility = View.GONE
            } else {
                text = "Controle ${s.padPercent}%"
                visibility = View.VISIBLE
            }
        }
    }

    fun enterMouseMode() {
        val r = root ?: return
        sidePanel?.visibility = View.GONE
        subPanelFrame?.visibility = View.GONE
        mediaCardView?.visibility = View.GONE
        telemetryFrame?.visibility = View.GONE
        cursor?.visibility = View.VISIBLE

        val lp = r.layoutParams as? WindowManager.LayoutParams
        if (lp != null) {
            lp.flags = (lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv() and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()) or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            lp.dimAmount = 0f
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    lp.setBlurBehindRadius(0)
                } catch (_: Throwable) {}
            }
            try {
                manager?.updateViewLayout(r, lp)
            } catch (_: Exception) {}
        }
        r.requestFocus()
    }

    fun exitMouseMode() {
        val r = root ?: return
        cursor?.visibility = View.GONE
        sidePanel?.visibility = View.VISIBLE
        mediaCardView?.visibility = View.VISIBLE

        val lp = r.layoutParams as? WindowManager.LayoutParams
        if (lp != null) {
            val wm = manager
            val ctx = r.context
            val isExternal = shownDisplay?.displayId != Display.DEFAULT_DISPLAY
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            if (isExternal) {
                lp.dimAmount = 0.0f
            } else {
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
                lp.dimAmount = 0.38f
                if (Build.VERSION.SDK_INT >= 31 && wm != null && wm.isCrossWindowBlurEnabled) {
                    lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    lp.setBlurBehindRadius(ctx.dp(12))
                }
            }
            try {
                manager?.updateViewLayout(r, lp)
            } catch (_: Exception) {}
        }
        r.requestFocus()
    }

    fun screenSize(): Pair<Int, Int> {
        val r = root ?: return Pair(1920, 1080)
        val m = r.context.resources.displayMetrics
        return Pair(m.widthPixels, m.heightPixels)
    }

    fun setCursor(x: Float, y: Float) {
        cursor?.translationX = x
        cursor?.translationY = y
    }

    fun cursorOnScreen(x: Float, y: Float): PointF {
        val loc = IntArray(2)
        root?.getLocationOnScreen(loc)
        return PointF(loc[0] + x, loc[1] + y)
    }

    fun hide() {
        ui.removeCallbacks(statusTick)
        val r = root
        if (r != null) {
            try { manager?.removeView(r) } catch (_: Exception) { }
        }
        root = null
        sidePanel = null
        card = null
        clockView = null
        thorView = null
        padView = null
        gridContainer = null
        tabsRow = null
        headingView = null
        listScrollView = null
        rowsBox = null
        subPanelFrame = null
        subRowsBox = null
        mediaCardView = null
        mediaAppNameTv = null
        mediaSessionTimeTv = null
        mediaTrackTitleTv = null
        mediaTrackArtistTv = null
        mediaPlayBtnTv = null
        telemetryFrame = null
        telemetryTv = null
        modalOverlay = null
        modalTitleTv = null
        modalScrollView = null
        modalBox = null
        cursor = null
        shownDisplay = null
        manager = null
        rows.clear()
        tiles.clear()
        subRows.clear()
        modalRows.clear()
    }
}
