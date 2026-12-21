package com.yousheng.app;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/** 轻量可撤销提示条：从底部浮出，点击撤销可恢复刚移除的内容。 */
public class UndoBar {

    public static void show(final Activity activity, String message, final Runnable undo) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            final FrameLayout root = activity.findViewById(android.R.id.content);
            if (root == null) return;
            for (int i = root.getChildCount() - 1; i >= 0; i--) {
                View ch = root.getChildAt(i);
                if ("yousheng_undo_bar".equals(ch.getTag())) root.removeViewAt(i);
            }
            float den = activity.getResources().getDisplayMetrics().density;
            TextView tv = new TextView(activity);
            tv.setTag("yousheng_undo_bar");
            tv.setText(message + "    撤销");
            tv.setContentDescription(message + "，点击撤销");
            tv.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(13);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setSingleLine(true);
            tv.setElevation(8 * den);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Ui.color(activity, R.color.accent));
            bg.setCornerRadius(24 * den);
            tv.setBackground(bg);
            tv.setPadding((int) (18 * den), (int) (11 * den), (int) (18 * den), (int) (11 * den));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = (int) (84 * den);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                try { root.removeView(tv); } catch (Exception ignored) {}
                if (undo != null) undo.run();
            });
            root.addView(tv);
            tv.postDelayed(() -> {
                try { root.removeView(tv); } catch (Exception ignored) {}
            }, 8000);
        } catch (Exception ignored) {}
    }
}
