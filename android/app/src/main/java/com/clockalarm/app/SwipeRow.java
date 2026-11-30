package com.clockalarm.app;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 可以左右滑的鬧鐘卡片：往右滑 = 開／關，往左滑 = 刪除。
 * 底下有一層提示（滑開時露出來），放開時超過門檻或甩得夠快才算數，否則彈回去。
 */
final class SwipeRow extends FrameLayout {
    interface Action { void run(); }

    private final View front;
    private final TextView leftHint, rightHint;   // leftHint 在左邊（往右滑時露出）
    private final View back;
    private final int slop, colorRight, colorLeft;
    private final Action onRight, onLeft;
    private float downX, downY;
    private boolean dragging;
    private VelocityTracker vt;

    SwipeRow(Context c, View front, String rightText, int rightColor, Action onRight, String leftText, int leftColor, Action onLeft) {
        super(c);
        this.front = front; this.onRight = onRight; this.onLeft = onLeft;
        this.colorRight = rightColor; this.colorLeft = leftColor;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();

        FrameLayout bg = new FrameLayout(c);
        back = bg;
        bg.setVisibility(INVISIBLE);
        leftHint = Ui.bold(c, rightText, 15, Color.WHITE);
        leftHint.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        leftHint.setPadding(Ui.dp(c, 24), 0, 0, 0);
        rightHint = Ui.bold(c, leftText, 15, Color.WHITE);
        rightHint.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        rightHint.setPadding(0, 0, Ui.dp(c, 24), 0);
        bg.addView(leftHint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        bg.addView(rightHint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(bg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(front, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); dragging = false;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (vt != null) vt.addMovement(e);
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vt != null) vt.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) return true;
                float dx = e.getX() - downX;
                front.setTranslationX(dx);
                back.setVisibility(dx == 0 ? INVISIBLE : VISIBLE);
                boolean right = dx > 0;
                back.setBackground(Ui.round(getContext(), right ? colorRight : colorLeft, 18, 0));
                leftHint.setVisibility(right ? VISIBLE : INVISIBLE);
                rightHint.setVisibility(right ? INVISIBLE : VISIBLE);
                float k = Math.min(1, Math.abs(dx) / threshold());
                (right ? leftHint : rightHint).setAlpha(0.4f + 0.6f * k);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging) return false;
                dragging = false;
                float dx = front.getTranslationX();
                float v = 0;
                if (vt != null) { vt.computeCurrentVelocity(1000); v = vt.getXVelocity(); vt.recycle(); vt = null; }
                boolean fling = Math.abs(v) > Ui.dp(getContext(), 900) && Math.signum(v) == Math.signum(dx) && Math.abs(dx) > threshold() / 3;
                boolean cancel = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
                if (!cancel && dx < 0 && (dx < -threshold() || fling)) {
                    // 刪除：滑出畫面再執行
                    front.animate().translationX(-getWidth()).setDuration(160).withEndAction(onLeft::run).start();
                } else {
                    boolean toggle = !cancel && dx > 0 && (dx > threshold() || fling);
                    front.animate().translationX(0).setDuration(180).withEndAction(() -> {
                        back.setVisibility(INVISIBLE);
                        if (toggle) onRight.run();
                    }).start();
                }
                return true;
            }
        }
        return false;
    }

    private float threshold() { return Math.max(Ui.dp(getContext(), 90), getWidth() * 0.32f); }
}
