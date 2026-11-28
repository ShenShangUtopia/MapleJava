package com.tungsten.fcl.control.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;

import com.tungsten.fcl.control.FCLInput;
import com.tungsten.fcl.control.GameMenu;
import com.tungsten.fcl.control.GestureMode;
import com.tungsten.fcl.control.MouseMoveMode;
import com.tungsten.fcl.control.TouchAim;
import com.tungsten.fcl.setting.MenuSetting;
import com.tungsten.fclauncher.bridge.FCLBridge;


import java.util.Objects;

public class TouchPad extends View {

    private GameMenu gameMenu;


    public void init(GameMenu gameMenu) {
        this.gameMenu = gameMenu;
        this.touchAim = new TouchAim(gameMenu);
    }

    // ---- 基岩版式触摸交互（点哪对哪）----
    private TouchAim touchAim;
    /** 本次按下的起点（不随 MOVE 推进），用于判定轻点与拖动 */
    private float touchStartX;
    private float touchStartY;
    /** 已进入「按住挖掘」：视角临时对准手指，鼠标左键按下 */
    private boolean touchHolding = false;
    /** 按住后左键是否已真正按下（转向后延迟一帧才按） */
    private boolean touchHoldPressed = false;
    /** 本次按下是否已被判定为转视角拖动 */
    private boolean touchDragging = false;

    private final Runnable touchHoldRunnable = () -> {
        if (touchDragging || touchAim == null) return;
        // 计时期间打开了界面（背包、箱子）：不再进入挖掘，否则会在界面里按下左键误抓物品
        if (gameMenu.getCursorMode() != FCLBridge.CursorDisabled) return;
        touchHolding = true;
        touchHoldPressed = false;
        touchAim.beginHold(touchStartX, touchStartY, getWidth(), getHeight(),
                FCLInput.MOUSE_LEFT, () -> {
                    touchHoldPressed = true;
                    return kotlin.Unit.INSTANCE;
                });
    };

    private boolean isTouchInteraction() {
        MenuSetting s = gameMenu.getMenuSetting();
        return s.isTouchInteraction() && !s.isDisableGesture();
    }

    /** 拖动多远（像素）算转视角而不是轻点：约 3mm */
    private float touchSlop() {
        return 12f * getResources().getDisplayMetrics().density;
    }

    /** 结束触摸交互的按住状态并撤回临时转向 */
    private void finishTouchHold() {
        handler.removeCallbacks(touchHoldRunnable);
        if (touchHolding && touchAim != null) {
            touchAim.endHold(FCLInput.MOUSE_LEFT, touchHoldPressed);
        }
        touchHolding = false;
        touchHoldPressed = false;
    }

    /** 光标捕获状态切换时同步触摸交互引擎（切出清按住，切入标记首帧热身） */
    public void onCursorModeChanged(int mode) {
        if (mode == FCLBridge.CursorEnabled) {
            handler.removeCallbacks(touchHoldRunnable);
            touchHolding = false;
            touchHoldPressed = false;
        }
        if (touchAim != null) {
            touchAim.onCursorModeChanged(mode);
        }
    }

    public TouchPad(Context context) {
        this(context, null);
    }

    public TouchPad(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TouchPad(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        path = new Path();
        linePaint.setAntiAlias(true);
        linePaint.setColor(Color.GREEN);
        linePaint.setStyle(Paint.Style.STROKE);
    }

    // 触摸坐标全程 float：中途取整会让慢移时的小步长增量整体丢失，转视角顿挫
    private float downX;
    private float downY;
    private long downTime;
    private float initialX;
    private float initialY;
    private boolean cancelMouseLeft = false;
    private boolean cancelMouseRight = false;
    private int currentPointerID;
    private int lastPointerCount;
    private boolean shouldBeDown = false;
    private final Handler handler = new Handler();
    // 触控加速：本次按住的累计滑动距离与上一 MOVE 事件时间，用于距离加速与滑动速度计算
    private float acceleratedDistance;
    private long lastMoveTime;
    // 光标模式快照：按住期间游戏开关界面（如按 E 开关背包）会切换捕获/菜单态，
    // 跨模式继续拖动时旧锚点对应另一模式的轨迹，须重新锚定防视角/光标突跳
    private int cursorMode;

    private final Runnable runnable = () -> {
        if (!gameMenu.getMenuSetting().isDisableGesture()) {
            if (getGestureMode() == GestureMode.BUILD) {
                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, true);
                cancelMouseLeft = true;
                cancelMouseRight = false;
            } else {
                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_RIGHT, true);
                cancelMouseRight = true;
                cancelMouseLeft = false;
            }
        }
    };

    private GestureMode getGestureMode() {
        return gameMenu.getMenuSetting().getGestureMode();
    }

    /**
     * 释放长按手势合成的鼠标键（按下超过阈值后由 runnable 按下的左/右键）。
     * 按住期间切换光标模式会让 UP/CANCEL 落到另一模式的分支，故在分支之前统一释放
     */
    private void releaseHoldKeys() {
        if (cancelMouseLeft) {
            gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, false);
            cancelMouseLeft = false;
        }
        if (cancelMouseRight) {
            gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_RIGHT, false);
            cancelMouseRight = false;
        }
    }

    private Path path;
    private final Paint linePaint = new Paint();
    private int prefX;
    private int prefY;
    private int selfX;
    private int selfY;

    private boolean showLineHorizontal = false;
    private boolean showLineVertical = false;

    public void drawLine(int orientation, int pref, int self) {
        if (orientation == 0) {
            showLineHorizontal = true;
            prefX = pref;
            selfX = self;
        } else {
            showLineVertical = true;
            prefY = pref;
            selfY = self;
        }

        init();
        invalidate();
    }

    public void removeLine(int orientation) {
        if (orientation == 0)
            showLineHorizontal = false;
        else
            showLineVertical = false;

        init();
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (showLineHorizontal) {
            path.moveTo(prefX, 0);
            path.lineTo(prefX, getHeight());
            path.moveTo(selfX, 0);
            path.lineTo(selfX, getHeight());
            canvas.drawPath(path, linePaint);
        }
        if (showLineVertical) {
            path.moveTo(0, prefY);
            path.lineTo(getWidth(), prefY);
            path.moveTo(0, selfY);
            path.lineTo(getWidth(), selfY);
            canvas.drawPath(path, linePaint);
        }
    }

    private final static String POINTER_ID = "TouchPad";

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // 编辑模式下触摸落到触摸板说明未命中任何控件：取消选中
        if (gameMenu.isEditMode() && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            gameMenu.getViewManager().clearSelection();
        }
        if (gameMenu.getTouchController() != null) {
            gameMenu.getTouchController().handleTouchEvent(event);
        }
        // 手势起点与取消时对齐模式快照；按住期间的切换由各拖动分支的 MOVE 检测重锚
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            cursorMode = gameMenu.getCursorMode();
        }
        // 松手统一释放长按手势合成的鼠标键并撤回未触发的长按：抬起事件可能落到另一光标模式的分支，
        // 只在捕获分支释放会把按键留在按下状态
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            releaseHoldKeys();
            handler.removeCallbacks(runnable);
        }
        // 按住挖掘期间（或还在计时）打开了界面（光标模式切走）：立刻松开左键并撤销计时，不等抬手，避免在界面里误拖物品
        if (gameMenu.getCursorMode() == FCLBridge.CursorEnabled) {
            handler.removeCallbacks(touchHoldRunnable);
            if (touchHolding) finishTouchHold();
        }
        if (gameMenu.getCursorMode() == FCLBridge.CursorEnabled) {
            if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    gameMenu.getInput().setPointerFromScreen(event);
                }
                // 指针捕获未生效时外接鼠标点击以普通 touch 事件到达，这里补齐按键投递
                gameMenu.getInput().handleExternalTouchButtons(event);
                //防止被外接鼠标触发
                return true;
            }
            if (gameMenu.getMenuSetting().getMouseMoveMode() == MouseMoveMode.CLICK) {
                gameMenu.getInput().setPointerId(POINTER_ID);
                gameMenu.getInput().setPointer(event.getX(), event.getY(), POINTER_ID);
                gameMenu.getInput().setPointerId(null);
                // 按住跨模式拖动时保持快照一致，回捕获态后锚点检测才能识别模式切换
                cursorMode = gameMenu.getCursorMode();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        Choreographer.getInstance().postFrameCallbackDelayed(frameTimeNanos -> gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, true), 33);
                        break;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_UP:
                        Choreographer.getInstance().postFrameCallbackDelayed(frameTimeNanos -> gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, false), 33);
                        break;
                    default:
                        break;
                }
            } else {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        downTime = System.currentTimeMillis();
                        initialX = gameMenu.getCursorX();
                        initialY = gameMenu.getCursorY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (cursorMode != gameMenu.getCursorMode()) {
                            // 按住期间进出过捕获态：锚点对应另一模式的光标位置，从当前光标处重新锚定防跳变
                            cursorMode = gameMenu.getCursorMode();
                            downX = event.getX();
                            downY = event.getY();
                            initialX = gameMenu.getCursorX();
                            initialY = gameMenu.getCursorY();
                            break;
                        }
                        float deltaX = (event.getX() - downX) * (float) gameMenu.getMenuSetting().getMouseSensitivityCursor();
                        float deltaY = (event.getY() - downY) * (float) gameMenu.getMenuSetting().getMouseSensitivityCursor();
                        float targetX = Math.max(0, Math.min(getWidth(), initialX + deltaX));
                        float targetY = Math.max(0, Math.min(getHeight(), initialY + deltaY));
                        gameMenu.getInput().setPointerId(POINTER_ID);
                        gameMenu.getInput().setPointer(targetX, targetY, POINTER_ID);
                        break;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_UP:
                        if (System.currentTimeMillis() - downTime <= 100
                                && Math.abs(event.getX() - downX) <= 10
                                && Math.abs(event.getY() - downY) <= 10) {
                            gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, true);
                            gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, false);
                        }
                        if (Objects.equals(gameMenu.getInput().getPointerId(), POINTER_ID)) {
                            gameMenu.getInput().setPointerId(null);
                        }
                        break;
                    default:
                        break;
                }
            }
        } else {
            if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                // 游戏捕获视角期间外接鼠标的点击同样以 touch 事件到达，转发按键
                gameMenu.getInput().handleExternalTouchButtons(event);
                return true;
            }
            if (gameMenu.getMenuSetting().isDisableLeftTouch() && event.getX() <= getWidth() / 2f) {
                return true;
            }
            if (isTouchInteraction()) {
                handleTouchInteraction(event);
                lastPointerCount = event.getPointerCount();
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    currentPointerID = event.getPointerId(0);
                    downX = event.getX();
                    downY = event.getY();
                    downTime = System.currentTimeMillis();
                    acceleratedDistance = 0;
                    lastMoveTime = event.getEventTime();
                    handler.postDelayed(runnable, 400);
                    break;
                case MotionEvent.ACTION_MOVE:
                    int pointerCount = event.getPointerCount();
                    int pointerIndex = event.findPointerIndex(currentPointerID);
                    if (cursorMode != gameMenu.getCursorMode()) {
                        // 按住期间进出过菜单态（如按 E 开关背包界面）：锚点对应菜单期间的轨迹，
                        // 直接计算会把整段位移一次性下发，重新锚定并丢弃本帧
                        cursorMode = gameMenu.getCursorMode();
                        downX = pointerIndex == -1 ? event.getX() : event.getX(pointerIndex);
                        downY = pointerIndex == -1 ? event.getY() : event.getY(pointerIndex);
                        acceleratedDistance = 0;
                        lastMoveTime = event.getEventTime();
                        break;
                    }
                    if (pointerIndex == -1 || lastPointerCount != pointerCount || !shouldBeDown) {
                        shouldBeDown = true;
                        currentPointerID = event.getPointerId(0);
                        downX = event.getX();
                        downY = event.getY();
                        acceleratedDistance = 0;
                        lastMoveTime = event.getEventTime();
                        break;
                    }
                    float newDownX = event.getX(pointerIndex);
                    float newDownY = event.getY(pointerIndex);
                    float frameDX = newDownX - downX;
                    float frameDY = newDownY - downY;
                    float acceleration = viewAcceleration(event, frameDX, frameDY);
                    // 捕获态统一走相对增量流，与陀螺仪等来源的增量叠加互不干扰
                    // 触摸按历史标定 1:1 下发，不乘 scaleFactor：旧实现的预先除法与 setPointer 内的乘法恰好抵消，保持手感
                    double sensitivity = gameMenu.getMenuSetting().getMouseSensitivity();
                    float gameDX = (float) (frameDX * sensitivity * acceleration);
                    float gameDY = (float) (frameDY * sensitivity * acceleration);
                    downX = newDownX;
                    downY = newDownY;
                    // 非同时控制模式下先开始拖动的一方独占视角，被占用时丢弃增量；锚点已推进，不累积位移
                    if (gameMenu.getInput().acquireLookOwner(POINTER_ID)) {
                        FCLBridge.pushEventLookDelta(gameDX, gameDY);
                        if (touchAim != null && (gameDX != 0f || gameDY != 0f)) {
                            touchAim.markLookMoved();
                        }
                    }
                    if ((Math.abs(gameDX) > 1 || Math.abs(gameDY) > 1) && System.currentTimeMillis() - downTime < 400) {
                        handler.removeCallbacks(runnable);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    gameMenu.getInput().releaseLookOwner(POINTER_ID);
                    if (Objects.equals(gameMenu.getInput().getPointerId(), POINTER_ID)) {
                        gameMenu.getInput().setPointerId(null);
                    }
                    shouldBeDown = false;
                    currentPointerID = -1;
                    if (System.currentTimeMillis() - downTime <= 100
                            && Math.abs(event.getX() - downX) <= 10
                            && Math.abs(event.getY() - downY) <= 10) {
                        if (!gameMenu.getMenuSetting().isDisableGesture()) {
                            if (getGestureMode() == GestureMode.BUILD) {
                                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_RIGHT, true);
                                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_RIGHT, false);
                            } else {
                                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, true);
                                gameMenu.getInput().sendKeyEvent(FCLInput.MOUSE_LEFT, false);
                            }
                        }
                    }
                    break;
                default:
                    break;
            }
            lastPointerCount = event.getPointerCount();
        }
        return true;
    }

    /**
     * 基岩版式触摸交互（游戏捕获视角时）：
     * 轻点 = 对触点使用/放置（右键）；原地按住 = 对触点挖掘/攻击（左键），按住时拖动目标跟随手指；
     * 先拖动 = 转视角（与准星模式相同的手感与加速）。
     */
    private void handleTouchInteraction(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                touchAim.cancelPending();
                touchAim.restore();
                currentPointerID = event.getPointerId(0);
                touchStartX = downX = event.getX();
                touchStartY = downY = event.getY();
                downTime = System.currentTimeMillis();
                acceleratedDistance = 0;
                lastMoveTime = event.getEventTime();
                touchDragging = false;
                touchHolding = false;
                touchHoldPressed = false;
                handler.postDelayed(touchHoldRunnable, gameMenu.getMenuSetting().getTouchHoldMs());
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                int pointerIndex = event.findPointerIndex(currentPointerID);
                if (pointerIndex == -1) break;
                float x = event.getX(pointerIndex);
                float y = event.getY(pointerIndex);
                if (cursorMode != gameMenu.getCursorMode()) {
                    cursorMode = gameMenu.getCursorMode();
                    downX = x;
                    downY = y;
                    break;
                }
                if (touchHolding) {
                    // 挖掘中：目标跟随手指，不转视角
                    touchAim.aimAt(x, y, getWidth(), getHeight());
                    break;
                }
                if (!touchDragging) {
                    if (Math.hypot(x - touchStartX, y - touchStartY) < touchSlop()) break;
                    touchDragging = true;
                    handler.removeCallbacks(touchHoldRunnable);
                    downX = x;
                    downY = y;
                    lastMoveTime = event.getEventTime();
                    break;
                }
                float frameDX = x - downX;
                float frameDY = y - downY;
                float acceleration = viewAcceleration(event, frameDX, frameDY);
                double sensitivity = gameMenu.getMenuSetting().getMouseSensitivity();
                downX = x;
                downY = y;
                if (gameMenu.getInput().acquireLookOwner(POINTER_ID)) {
                    float gameDX = (float) (frameDX * sensitivity * acceleration);
                    float gameDY = (float) (frameDY * sensitivity * acceleration);
                    FCLBridge.pushEventLookDelta(gameDX, gameDY);
                    if (touchAim != null && (gameDX != 0f || gameDY != 0f)) {
                        touchAim.markLookMoved();
                    }
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // 多指：抬起的是主手指才结算（挖掘松键），不算轻点；其他手指抬起忽略。
                // 结算后把仍在屏上的另一根手指接管为「转视角拖动」，继续滑动仍能转视角
                int upIndex = event.getActionIndex();
                if (event.getPointerId(upIndex) != currentPointerID) break;
                handler.removeCallbacks(touchHoldRunnable);
                if (touchHolding) finishTouchHold();
                int next = upIndex == 0 ? 1 : 0;
                if (next < event.getPointerCount()) {
                    currentPointerID = event.getPointerId(next);
                    downX = event.getX(next);
                    downY = event.getY(next);
                    lastMoveTime = event.getEventTime();
                    touchDragging = true;
                } else {
                    gameMenu.getInput().releaseLookOwner(POINTER_ID);
                    touchDragging = false;
                    currentPointerID = -1;
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                gameMenu.getInput().releaseLookOwner(POINTER_ID);
                handler.removeCallbacks(touchHoldRunnable);
                if (currentPointerID == -1) {
                    // 主手指已在 POINTER_UP 结算过，剩下的手指抬起不再触发轻点
                    break;
                }
                if (touchHolding) {
                    finishTouchHold();
                } else if (!touchDragging && event.getActionMasked() == MotionEvent.ACTION_UP) {
                    touchAim.tap(touchStartX, touchStartY, getWidth(), getHeight(), FCLInput.MOUSE_RIGHT);
                }
                touchDragging = false;
                currentPointerID = -1;
                break;
            }
            default:
                break;
        }
    }

    /**
     * 转视角的触控加速系数。
     * 滑动加速：滑动速度超过慢拖上限后线性放大，快速甩动时视角转动更远；
     * 距离加速：系数随本次按住的累计滑动距离增长，长距离连续拖动逐渐加快。
     * 两项加速均在松手或重新按下时归零。
     */
    private float viewAcceleration(MotionEvent event, float frameDX, float frameDY) {
        MenuSetting setting = gameMenu.getMenuSetting();
        if (!setting.isSlideAcceleration() && !setting.isDistanceAcceleration()) {
            return 1f;
        }
        float movement = Math.abs(frameDX) + Math.abs(frameDY);
        float speedMult = 1f;
        float distMult = 1f;
        if (setting.isSlideAcceleration()) {
            float dt = Math.max(1, event.getEventTime() - lastMoveTime);
            // 速度单位 px/ms，慢拖约低于 1；线性放大，约 7px/ms 快甩时达到 3 倍封顶
            float speed = movement / dt;
            speedMult = Math.min(1f + Math.max(0, speed - 1f) * 0.3f, 3f);
        }
        if (setting.isDistanceAcceleration()) {
            acceleratedDistance += movement;
            // 累计滑动每 1000px 增加 1 倍，2 倍封顶
            distMult = 1f + Math.min(acceleratedDistance, 1000f) / 1000f;
        }
        lastMoveTime = event.getEventTime();
        return speedMult * distMult;
    }
}
