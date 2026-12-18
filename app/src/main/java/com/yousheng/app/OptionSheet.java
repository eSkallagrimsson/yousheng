package com.yousheng.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** 自定义底部弹层（替代系统 AlertDialog 列表） */
public class OptionSheet {

    public interface OnPick { void onPick(int index); }
    public interface OnMultiConfirm { void onConfirm(boolean[] checked); }

    private static Dialog base(Activity act, String title) {
        Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.sheet_options);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        TextView t = d.findViewById(R.id.sheetTitle);
        if (t != null) t.setText(title);
        return d;
    }

    public static void show(Activity act, String title, List<String> items, int selected, OnPick onPick) {
        final Dialog d = base(act, title);
        LinearLayout list = d.findViewById(R.id.sheetList);
        list.removeAllViews();
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            View row = LayoutInflater.from(act).inflate(R.layout.item_sheet_option, list, false);
            TextView tv = row.findViewById(R.id.optTitle);
            TextView ck = row.findViewById(R.id.optCheck);
            tv.setText(items.get(i));
            if (i == selected) {
                ck.setVisibility(View.VISIBLE);
                tv.setTextColor(Ui.color(act, R.color.text));
                tv.setTypeface(null, Typeface.BOLD);
            }
            row.setOnClickListener(v -> { d.dismiss(); onPick.onPick(idx); });
            list.addView(row);
        }
        d.findViewById(R.id.sheetCancel).setOnClickListener(v -> d.dismiss());
        d.show();
        limitHeight(d, items.size());
    }

    public static void showMulti(Activity act, String title, String[] items, final boolean[] checked, OnMultiConfirm cb) {
        final Dialog d = base(act, title);
        LinearLayout list = d.findViewById(R.id.sheetList);
        list.removeAllViews();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            View row = LayoutInflater.from(act).inflate(R.layout.item_sheet_option, list, false);
            TextView tv = row.findViewById(R.id.optTitle);
            final TextView ck = row.findViewById(R.id.optCheck);
            tv.setText(items[i]);
            ck.setVisibility(checked[i] ? View.VISIBLE : View.INVISIBLE);
            row.setOnClickListener(v -> {
                checked[idx] = !checked[idx];
                ck.setVisibility(checked[idx] ? View.VISIBLE : View.INVISIBLE);
            });
            list.addView(row);
        }
        TextView cancel = d.findViewById(R.id.sheetCancel);
        cancel.setText("完成");
        cancel.setOnClickListener(v -> { d.dismiss(); cb.onConfirm(checked); });
        d.show();
        limitHeight(d, items.length);
    }

    private static void limitHeight(Dialog d, int rows) {
        if (rows <= 7) return;
        ScrollView sv = d.findViewById(R.id.sheetScroll);
        if (sv == null) return;
        int h = (int) (7 * 52 * d.getContext().getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = sv.getLayoutParams();
        lp.height = h;
        sv.setLayoutParams(lp);
    }
}
