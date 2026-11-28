package com.tungsten.fcl.control

import android.os.Handler
import android.os.Looper
import com.tungsten.fclauncher.bridge.FCLBridge
import org.lwjgl.glfw.CallbackBridge
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 基岩版式「触摸交互」的瞄准引擎。
 *
 * Java 版只对屏幕中心（准星）判定方块与实体。为了做到「点哪打哪」，
 * 在点击瞬间把视角临时转向触点，按下鼠标键，松开后再按同样的量转回去。
 *
 * 换算依据（原版 MouseHandler）：
 *   f = (灵敏度 * 0.6 + 0.2)^3 * 8，每单位光标增量转 f * 0.15 度；
 *   options.txt 的 fov 为归一化值，实际竖直视野 = 70 + fov * 40 度。
 * 增量直接经 [CallbackBridge.sendCursorDelta] 以游戏坐标单位下发，
 * 不走 FCLBridge.pushEventLookDelta 的屏幕→游戏缩放，转去转回严格对称。
 */
class TouchAim(private val gameMenu: GameMenu) {

    private val handler = Handler(Looper.getMainLooper())

    /** 当前已经叠加到视角上、尚未转回的光标增量 */
    private var appliedX = 0f
    private var appliedY = 0f

    /** 视角当前是否处于「临时转向触点」状态 */
    val isAimed: Boolean get() = appliedX != 0f || appliedY != 0f

    /** 等待游戏处理完一帧视角变化再按键：按当前帧率取两帧，至少 34ms、最多 120ms */
    fun frameDelayMs(): Long {
        val fps = runCatching { FCLBridge.getFps() }.getOrDefault(0)
        if (fps <= 0) return 60L
        return min(120L, max(34L, 2000L / fps))
    }

    /**
     * 把视角从屏幕中心转到 (x, y) 所需的光标增量。
     * @param width 触摸层宽度（与游戏画面等大）
     * @param height 触摸层高度
     */
    fun deltaFor(x: Float, y: Float, width: Int, height: Int): FloatArray {
        if (width <= 0 || height <= 0) return floatArrayOf(0f, 0f)
        val option = gameMenu.gameOption
        val fovDeg = parseFov(option?.get("fov"))
        val sensitivity = option?.get("mouseSensitivity")?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 0.5
        val invertY = option?.get("invertYMouse")?.trim() == "true"

        val f = (sensitivity * 0.6 + 0.2).pow(3.0) * 8.0
        val degPerUnit = f * 0.15
        if (degPerUnit <= 1e-6) return floatArrayOf(0f, 0f)

        val tanV = tan(Math.toRadians(fovDeg / 2.0))
        val tanH = tanV * width.toDouble() / height.toDouble()
        val nx = ((x - width / 2f) / (width / 2f)).toDouble().coerceIn(-1.0, 1.0)
        val ny = ((y - height / 2f) / (height / 2f)).toDouble().coerceIn(-1.0, 1.0)
        val px = nx * tanH
        val py = ny * tanV
        // 先转偏航再转俯仰：俯仰角要按偏航后的水平距离计算
        val yawDeg = Math.toDegrees(atan(px))
        val pitchDeg = Math.toDegrees(atan(py / sqrt(1.0 + px * px)))
        var dy = (pitchDeg / degPerUnit).toFloat()
        if (invertY) dy = -dy
        return floatArrayOf((yawDeg / degPerUnit).toFloat(), dy)
    }

    /**
     * Minecraft 每次 grabMouse()（进世界、关暂停/背包/箱子）都会置 MouseHandler.ignoreFirstMove = true，
     * 首条光标增量会被直接吞掉。若不先发一帧热身增量清掉该标志，轻点的 aimAt 会被吞而 restore 照常生效，
     * 导致视角反向拉偏且点在旧准星处。
     */
    private var needsFirstMovePrime = true

    /** 按住挖掘正在等待首帧热身完成，期间 MOVE 只更新目标坐标，不提前下发 aimAt */
    private var primingHold = false
    private var pendingHoldX = 0f
    private var pendingHoldY = 0f

    /** 已有真实视角拖动增量送达游戏，ignoreFirstMove 已被消费 */
    fun markLookMoved() {
        needsFirstMovePrime = false
    }

    /** 光标捕获状态切换：释放时清掉待执行动作；重新捕获时标记需要首帧热身 */
    fun onCursorModeChanged(mode: Int) {
        if (mode == FCLBridge.CursorEnabled) {
            cancelPending()
            appliedX = 0f
            appliedY = 0f
        }
        needsFirstMovePrime = true
    }

    /** 让视角对准触点；已对准时只补差值，便于按住拖动时目标跟随手指 */
    fun aimAt(x: Float, y: Float, width: Int, height: Int) {
        if (primingHold) {
            pendingHoldX = x
            pendingHoldY = y
            return
        }
        val d = deltaFor(x, y, width, height)
        val stepX = d[0] - appliedX
        val stepY = d[1] - appliedY
        if (stepX != 0f || stepY != 0f) {
            CallbackBridge.sendCursorDelta(stepX, stepY)
        }
        appliedX = d[0]
        appliedY = d[1]
    }

    /** 把临时转向撤回，视角回到触摸前的朝向 */
    fun restore() {
        if (!isAimed) return
        // 轻点打开了界面（箱子、工作台等）时光标已释放，此时下发增量会挪动界面里的光标；
        // 直接放弃转回，关闭界面后视角停在被点的方块方向（与基岩版一致）
        if (gameMenu.cursorMode == FCLBridge.CursorDisabled) {
            CallbackBridge.sendCursorDelta(-appliedX, -appliedY)
        }
        appliedX = 0f
        appliedY = 0f
    }

    /** 已按下、尚未松开的鼠标键（-1 表示没有）；被新手势打断时据此补发松开，防卡键 */
    private var heldButton = -1

    private fun press(button: Int) {
        if (heldButton != -1 && heldButton != button) release()
        gameMenu.input.sendKeyEvent(button, true)
        heldButton = button
    }

    private fun release() {
        if (heldButton == -1) return
        gameMenu.input.sendKeyEvent(heldButton, false)
        heldButton = -1
    }

    /**
     * 放弃尚未执行的延时动作（新手势开始、退出捕获态时调用）。
     * 上一次轻点若已按下还没松开，先补发松开，保证每次按下都成对，不吞也不卡。
     */
    fun cancelPending() {
        handler.removeCallbacksAndMessages(null)
        primingHold = false
        // 快速连点：上一次轻点的按下还没来得及发，就地补一次完整点击，不吞操作
        if (pendingTapButton != -1) {
            press(pendingTapButton)
            pendingTapButton = -1
        }
        release()
    }

    /** 已转向、等待按下的轻点按键（-1 表示没有） */
    private var pendingTapButton = -1

    /**
     * 轻点：转向触点 → 按下并松开指定鼠标键 → 转回。
     * 整个过程约 3 帧，期间视角会短暂偏向触点。
     */
    fun tap(x: Float, y: Float, width: Int, height: Int, button: Int) {
        cancelPending()
        restore()
        val delay = frameDelayMs()
        val primeOffset = if (needsFirstMovePrime) {
            needsFirstMovePrime = false
            CallbackBridge.sendCursorDelta(1f, 0f)
            delay
        } else {
            0L
        }
        if (primeOffset > 0L) {
            handler.postDelayed({
                if (gameMenu.cursorMode != FCLBridge.CursorDisabled) return@postDelayed
                aimAt(x, y, width, height)
                pendingTapButton = button
            }, primeOffset)
        } else {
            aimAt(x, y, width, height)
            pendingTapButton = button
        }
        handler.postDelayed({
            pendingTapButton = -1
            press(button)
        }, primeOffset + delay)
        handler.postDelayed({ release() }, primeOffset + delay * 2)
        handler.postDelayed({ restore() }, primeOffset + delay * 3)
    }

    /** 按住开始：转向触点后按下鼠标键，直到 [endHold] */
    fun beginHold(x: Float, y: Float, width: Int, height: Int, button: Int, onPressed: () -> Unit) {
        cancelPending()
        restore()
        val delay = frameDelayMs()
        if (needsFirstMovePrime) {
            needsFirstMovePrime = false
            primingHold = true
            pendingHoldX = x
            pendingHoldY = y
            CallbackBridge.sendCursorDelta(1f, 0f)
            handler.postDelayed({
                primingHold = false
                if (gameMenu.cursorMode != FCLBridge.CursorDisabled) return@postDelayed
                aimAt(pendingHoldX, pendingHoldY, width, height)
                handler.postDelayed({
                    press(button)
                    onPressed()
                }, delay)
            }, delay)
        } else {
            aimAt(x, y, width, height)
            handler.postDelayed({
                press(button)
                onPressed()
            }, delay)
        }
    }

    /** 按住结束：松开鼠标键，下一帧转回 */
    @Suppress("UNUSED_PARAMETER")
    fun endHold(button: Int, pressed: Boolean) {
        cancelPending()
        handler.postDelayed({ restore() }, frameDelayMs())
    }

    companion object {
        /**
         * options.txt 的 fov：新版本为归一化值（-1..1，0 = 70 度），
         * 少数旧版本或模组直接写角度。超出归一化范围的按角度处理。
         */
        fun parseFov(raw: String?): Double {
            val v = raw?.trim()?.toDoubleOrNull() ?: return 70.0
            val deg = if (v in -1.5..1.5) 70.0 + v * 40.0 else v
            return deg.coerceIn(30.0, 110.0)
        }
    }
}
