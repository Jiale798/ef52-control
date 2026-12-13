package com.dsh.ef52;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.dsh.ef52.ui.Theme;

/**
 * 触控板，两种模式：
 *  · 按键模式：滑动=方向键，单击=确定（双击/长按已移除）
 *  · 鼠标模式：滑动=移动投影仪上的鼠标指针，单击=左键，双击=双击，长按=长按
 */
public class TouchpadView extends View {

    public interface Listener {
        void onKey(int keycode, String label);
    }

    public interface MouseListener {
        void onMove(float dx, float dy);
        void onTap();
        void onDoubleTap();
        void onLongPress();
    }

    private static final int KEY_BACK = 4;
    private static final int KEY_MENU = 82;
    private static final int KEY_UP = 19;
    private static final int KEY_DOWN = 20;
    private static final int KEY_LEFT = 21;
    private static final int KEY_RIGHT = 22;
    private static final int KEY_ENTER = 23;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private Listener listener;
    private MouseListener mouseListener;
    private boolean mouseMode;
    private String hint = "";

    private float downX, downY, lastX, lastY;
    private long downTime;
    private boolean handled;
    private long lastTapTime;
    private float lastTapX, lastTapY;
    private float travel;

    private final int slop;
    private final int longPress;

    private Runnable longPressTask;

    public TouchpadView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        slop = (int) (24 * d);
        longPress = 620;

        bg.setColor(Theme.SURFACE_CONTAINER_HIGH);
        line.setColor(Theme.OUTLINE);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2 * d);
        text.setColor(Theme.ON_SURFACE_VARIANT);
        text.setTextSize(11 * d);
        text.setTextAlign(Paint.Align.CENTER);
        accent.setColor(Theme.PRIMARY);
        accent.setStyle(Paint.Style.FILL);

        setClickable(true);
        setFocusable(true);
    }

    public void setListener(Listener l) { this.listener = l; }

    public void setMouseListener(MouseListener l) { this.mouseListener = l; }

    public void setMouseMode(boolean on) {
        mouseMode = on;
        invalidate();
    }

    public boolean isMouseMode() { return mouseMode; }

    public void setHint(String h) {
        hint = h == null ? "" : h;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float pad = 6 * getResources().getDisplayMetrics().density;
        rect.set(pad, pad, w - pad, h - pad);
        cv.drawRoundRect(rect, 18, 18, bg);
        cv.drawRoundRect(rect, 18, 18, line);

        float cx = w / 2f, cy = h / 2f;
        cv.drawLine(cx, pad + 10, cx, h - pad - 10, line);
        cv.drawLine(pad + 10, cy, w - pad - 10, cy, line);
        cv.drawCircle(cx, cy, 16 * getResources().getDisplayMetrics().density, line);

        if (mouseMode) {
            // 鼠标模式只留中心点，不画提示文字
            cv.drawCircle(cx, cy, 6 * getResources().getDisplayMetrics().density, accent);
        } else {
            cv.drawText("滑动 = 方向   单击 = 确定", cx, h - pad - 22, text);
        }
        if (hint.length() > 0) {
            cv.drawText(hint, cx, pad + 22, text);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                downTime = System.currentTimeMillis();
                handled = false;
                travel = 0;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (mouseMode) scheduleLongPress(); // 非鼠标模式不再长按
                return true;

            case MotionEvent.ACTION_MOVE: {
                float x = e.getX(), y = e.getY();
                if (mouseMode) {
                    float dx = x - lastX, dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    travel += Math.abs(dx) + Math.abs(dy);
                    if (travel > slop) {
                        handled = true;
                        cancelLongPressTask();
                    }
                    if (mouseListener != null && (dx != 0 || dy != 0)) mouseListener.onMove(dx, dy);
                    return true;
                }
                if (handled) return true;
                float dx = x - downX, dy = y - downY;
                if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                    cancelLongPressTask();
                    if (Math.abs(dx) > Math.abs(dy)) {
                        fire(dx > 0 ? KEY_RIGHT : KEY_LEFT, dx > 0 ? "右" : "左");
                    } else {
                        fire(dy > 0 ? KEY_DOWN : KEY_UP, dy > 0 ? "下" : "上");
                    }
                    handled = true;
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
                cancelLongPressTask();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                long now = System.currentTimeMillis();
                if (now - downTime > longPress) return true; // 长按已处理
                if (mouseMode) {
                    if (travel > slop) return true; // 刚才是移动
                    boolean near = Math.abs(e.getX() - lastTapX) < slop && Math.abs(e.getY() - lastTapY) < slop;
                    if (now - lastTapTime < 340 && near) {
                        if (mouseListener != null) mouseListener.onDoubleTap();
                        lastTapTime = 0;
                    } else {
                        if (mouseListener != null) mouseListener.onTap();
                        lastTapTime = now;
                        lastTapX = e.getX();
                        lastTapY = e.getY();
                    }
                    return true;
                }
                if (handled) return true;
                // 非鼠标模式只保留单击 = 确定；双击/长按已移除
                fire(KEY_ENTER, "确定");
                return true;

            case MotionEvent.ACTION_CANCEL:
                cancelLongPressTask();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void scheduleLongPress() {
        cancelLongPressTask();
        longPressTask = new Runnable() {
            public void run() {
                if (handled) return;
                handled = true;
                if (mouseMode) {
                    if (mouseListener != null) mouseListener.onLongPress();
                } else {
                    fire(KEY_MENU, "菜单");
                }
            }
        };
        postDelayed(longPressTask, longPress);
    }

    private void cancelLongPressTask() {
        if (longPressTask != null) {
            removeCallbacks(longPressTask);
            longPressTask = null;
        }
    }

    private void fire(int code, String label) {
        if (listener != null) listener.onKey(code, label);
    }
}
