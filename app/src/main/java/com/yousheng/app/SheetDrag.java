package com.yousheng.app;

import android.app.Dialog;
import android.view.MotionEvent;
import android.view.View;

/** 底部弹层把手/标题区域的下拉关闭手势。 */
public final class SheetDrag {
    private SheetDrag() {}

    public static void attach(final Dialog dialog, final View content, View handle) {
        if (dialog == null || content == null || handle == null) return;
        final float density = handle.getResources().getDisplayMetrics().density;
        final float closeDistance = 90f * density;
        handle.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            float startY;
            boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        startY = content.getTranslationY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - downY;
                        if (Math.abs(dy) > 4 * density) moved = true;
                        if (dy < 0f) dy = dy * 0.25f;
                        content.setTranslationY(Math.max(0f, startY + dy));
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (!moved) v.performClick();
                        if (moved && content.getTranslationY() > closeDistance) {
                            dialog.dismiss();
                        } else {
                            content.animate().translationY(0f).setDuration(160).start();
                        }
                        return true;
                }
                return false;
            }
        });
    }
}
