package vn.longtrinh.gymtrack;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** A card that follows the finger and slides to the next (+1) or previous (-1) page. */
final class SwipeLayout extends LinearLayout {
    /** Must only refill this card, so the slide stays smooth. */
    IntConsumer onSwipe;
    private final int slop;
    private float x, y;
    private boolean dragging, busy;
    private VelocityTracker velocity;

    SwipeLayout(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    private void start(MotionEvent e) {
        // Raw coordinates: the view itself moves while dragging.
        x = e.getRawX();
        y = e.getRawY();
        dragging = false;
        if (velocity != null) velocity.recycle();
        velocity = VelocityTracker.obtain();
        track(e);
    }

    private void track(MotionEvent e) {
        if (velocity == null) return;
        MotionEvent raw = MotionEvent.obtain(e);
        raw.setLocation(e.getRawX(), e.getRawY());
        velocity.addMovement(raw);
        raw.recycle();
    }

    private boolean beginDrag(MotionEvent e) {
        float dx = Math.abs(e.getRawX() - x);
        if (!dragging && !busy && dx > slop && dx > Math.abs(e.getRawY() - y)) {
            dragging = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        return dragging;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (onSwipe == null) return false;
        if (busy) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            start(e);
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            track(e);
            return beginDrag(e);
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (onSwipe == null) return super.onTouchEvent(e);
        if (busy) return true;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            start(e);
            return true;
        }
        track(e);
        float dx = e.getRawX() - x;
        if (action == MotionEvent.ACTION_MOVE) {
            if (beginDrag(e)) setTranslationX(dx);
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && dragging) {
            dragging = false;
            float speed = 0;
            if (velocity != null) {
                velocity.computeCurrentVelocity(1000);
                speed = velocity.getXVelocity() / getResources().getDisplayMetrics().density;
            }
            boolean flick = Math.abs(speed) > 400 && speed * dx > 0;
            if (action == MotionEvent.ACTION_UP && (flick || Math.abs(dx) > getWidth() / 4f)) {
                slide(dx < 0 ? 1 : -1);
            } else {
                animate().translationX(0).setDuration(160).start();
            }
        }
        return true;
    }

    /** Slides out, refills, slides in from the other side. Also used by the arrow buttons. */
    void slide(int step) {
        if (busy) return;
        busy = true;
        float width = getWidth();
        animate().translationX(-step * width).alpha(0).setDuration(110).withEndAction(() -> {
            onSwipe.accept(step);
            setTranslationX(step * width);
            animate().translationX(0).alpha(1).setDuration(190)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> busy = false).start();
        }).start();
    }
}
