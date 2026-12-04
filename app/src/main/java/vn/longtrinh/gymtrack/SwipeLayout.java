package vn.longtrinh.gymtrack;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** A card that reports horizontal swipes: +1 for swipe left (next), -1 for swipe right (previous). */
final class SwipeLayout extends LinearLayout {
    IntConsumer onSwipe;
    private float x, y;

    SwipeLayout(Context c) {
        super(c);
    }

    private boolean horizontal(MotionEvent e) {
        float dx = Math.abs(e.getX() - x);
        return onSwipe != null && dx > ViewConfiguration.get(getContext()).getScaledTouchSlop() && dx > Math.abs(e.getY() - y);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && horizontal(e)) {
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (onSwipe == null) return super.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && horizontal(e)) {
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float dx = e.getX() - x;
            if (Math.abs(dx) > 48 * getResources().getDisplayMetrics().density && Math.abs(dx) > Math.abs(e.getY() - y)) {
                onSwipe.accept(dx < 0 ? 1 : -1);
            }
        }
        return true;
    }
}
