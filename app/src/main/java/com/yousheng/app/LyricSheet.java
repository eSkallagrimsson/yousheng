package com.yousheng.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 播放页歌词底部面板；内容由 PlayerActivity 渲染后同步更新。 */
public final class LyricSheet {
    private final Activity act;
    private final Dialog dialog;
    private final TextView body;
    private final TextView title;
    private final ScrollView scroll;

    public LyricSheet(Activity act, String trackTitle) {
        this.act = act;
        dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(10), dp(18), dp(16));
        root.setBackgroundResource(R.drawable.bg_sheet);

        View handle = new View(act);
        handle.setBackgroundResource(R.drawable.bg_chip);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = dp(2);
        root.addView(handle, hp);

        LinearLayout head = new LinearLayout(act);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        title = new TextView(act);
        title.setText(TextUtils.isEmpty(trackTitle) ? "歌词" : "歌词 · " + trackTitle);
        title.setTextColor(Ui.color(act, R.color.text));
        title.setTextSize(16);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView close = new TextView(act);
        close.setText("关闭");
        close.setTextColor(Ui.color(act, R.color.accent));
        close.setTextSize(14);
        close.setPadding(dp(12), dp(8), dp(4), dp(8));
        close.setOnClickListener(v -> dialog.dismiss());
        head.addView(close);
        root.addView(head, hlp);

        scroll = new ScrollView(act);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        slp.topMargin = dp(8);
        body = new TextView(act);
        body.setTextColor(Ui.color(act, R.color.text));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        body.setLineSpacing(dp(6), 1f);
        body.setPadding(dp(4), dp(8), dp(4), dp(24));
        body.setText("歌词加载中…");
        scroll.addView(body, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, slp);

        dialog.setContentView(root);
        SheetDrag.attach(dialog, root, handle);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screen = act.getResources().getDisplayMetrics().heightPixels;
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, (int) (screen * 0.78f));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);
            w.setWindowAnimations(R.style.SheetAnim);
        }
    }

    public void show() {
        if (!act.isFinishing()) dialog.show();
    }

    public void dismiss() {
        if (dialog.isShowing()) dialog.dismiss();
    }

    public void setTrackTitle(String trackTitle) {
        title.setText(TextUtils.isEmpty(trackTitle) ? "歌词" : "歌词 · " + trackTitle);
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    public void update(CharSequence text, int line) {
        body.setText(text == null || text.length() == 0 ? "（没有歌词）" : text);
        if (line >= 0) {
            body.post(() -> {
                android.text.Layout layout = body.getLayout();
                if (layout == null) return;
                int l = Math.min(line, Math.max(0, layout.getLineCount() - 1));
                scroll.smoothScrollTo(0, Math.max(0, layout.getLineTop(l) - scroll.getHeight() / 3));
            });
        }
    }

    private int dp(float v) {
        return Math.round(act.getResources().getDisplayMetrics().density * v);
    }
}
