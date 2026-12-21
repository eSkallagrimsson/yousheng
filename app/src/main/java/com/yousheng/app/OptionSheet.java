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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 统一底部弹层：把手 + 图标块 + 标题/说明 + 选中态 + 危险动作分组。 */
public class OptionSheet {

    public interface OnPick { void onPick(int index); }
    public interface OnMultiConfirm { void onConfirm(boolean[] checked); }

    public static class Item {
        public String title;
        public String subtitle;
        public int iconRes;
        public boolean danger;

        public Item(String title) {
            this.title = title;
        }

        public Item(String title, String subtitle, int iconRes) {
            this.title = title;
            this.subtitle = subtitle;
            this.iconRes = iconRes;
        }

        public Item(String title, String subtitle, int iconRes, boolean danger) {
            this.title = title;
            this.subtitle = subtitle;
            this.iconRes = iconRes;
            this.danger = danger;
        }
    }

    private static Dialog base(Activity act, String title, String subtitle) {
        Dialog d = new Dialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.sheet_options);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.55f);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        TextView t = d.findViewById(R.id.sheetTitle);
        if (t != null) t.setText(title == null ? "" : title);
        TextView sub = d.findViewById(R.id.sheetSubtitle);
        if (sub != null) {
            if (subtitle == null || subtitle.trim().isEmpty()) {
                sub.setVisibility(View.GONE);
            } else {
                sub.setVisibility(View.VISIBLE);
                sub.setText(subtitle);
            }
        }
        return d;
    }

    private static View buildRow(Activity act, LinearLayout list, Item item,
                                 boolean checked, View.OnClickListener click) {
        View row = LayoutInflater.from(act).inflate(R.layout.item_sheet_option, list, false);
        TextView title = row.findViewById(R.id.optTitle);
        TextView sub = row.findViewById(R.id.optSub);
        TextView ck = row.findViewById(R.id.optCheck);
        ImageView icon = row.findViewById(R.id.optIcon);
        title.setText(item.title == null ? "" : item.title);
        if (item.subtitle != null && !item.subtitle.trim().isEmpty()) {
            sub.setVisibility(View.VISIBLE);
            sub.setText(item.subtitle);
        } else {
            sub.setVisibility(View.GONE);
        }
        if (item.iconRes != 0) {
            icon.setVisibility(View.VISIBLE);
            icon.setImageResource(item.iconRes);
            icon.setBackgroundResource(item.danger ? R.drawable.bg_icon_tile_danger : R.drawable.bg_icon_tile);
            icon.setColorFilter(Ui.color(act, item.danger ? R.color.danger : R.color.text_dim));
        } else {
            icon.setVisibility(View.GONE);
        }
        if (item.danger) {
            title.setTextColor(Ui.color(act, R.color.danger));
            sub.setTextColor(Ui.color(act, R.color.danger));
        }
        if (checked) {
            ck.setVisibility(View.VISIBLE);
            if (!item.danger) {
                title.setTextColor(Ui.color(act, R.color.accent));
                title.setTypeface(null, Typeface.BOLD);
                if (item.iconRes != 0) icon.setColorFilter(Ui.color(act, R.color.accent));
            }
        } else {
            ck.setVisibility(View.GONE);
        }
        row.setContentDescription(item.title + (item.subtitle == null || item.subtitle.isEmpty()
                ? "" : "，" + item.subtitle));
        row.setOnClickListener(v -> {
            try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
            if (click != null) click.onClick(v);
        });
        return row;
    }

    public static void show(Activity act, String title, List<String> items, int selected, OnPick onPick) {
        List<Item> rich = new ArrayList<>();
        if (items != null) for (String s : items) rich.add(new Item(s));
        showRich(act, title, null, rich, selected, onPick);
    }

    public static void showRich(Activity act, String title, String subtitle,
                                List<Item> items, int selected, OnPick onPick) {
        final Dialog d = base(act, title, subtitle);
        LinearLayout list = d.findViewById(R.id.sheetList);
        list.removeAllViews();
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                final int idx = i;
                final Item item = items.get(i);
                View row = buildRow(act, list, item, i == selected, v -> {
                    d.dismiss();
                    if (onPick != null) onPick.onPick(idx);
                });
                list.addView(row);
            }
        }
        d.findViewById(R.id.sheetCancel).setOnClickListener(v -> d.dismiss());
        d.show();
        limitHeight(d, items == null ? 0 : items.size());
    }

    public static void showMulti(Activity act, String title, String[] items, final boolean[] checked, OnMultiConfirm cb) {
        final Dialog d = base(act, title, null);
        LinearLayout list = d.findViewById(R.id.sheetList);
        list.removeAllViews();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            Item item = new Item(items[i]);
            View row = buildRow(act, list, item, checked[i], null);
            final TextView ck = row.findViewById(R.id.optCheck);
            final TextView tv = row.findViewById(R.id.optTitle);
            row.setOnClickListener(v -> {
                try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                checked[idx] = !checked[idx];
                ck.setVisibility(checked[idx] ? View.VISIBLE : View.GONE);
                tv.setTextColor(Ui.color(act, checked[idx] ? R.color.accent : R.color.text));
                tv.setTypeface(null, checked[idx] ? Typeface.BOLD : Typeface.NORMAL);
            });
            list.addView(row);
        }
        TextView cancel = d.findViewById(R.id.sheetCancel);
        cancel.setText("完成");
        cancel.setOnClickListener(v -> {
            d.dismiss();
            if (cb != null) cb.onConfirm(checked);
        });
        d.show();
        limitHeight(d, items.length);
    }

    private static void limitHeight(Dialog d, int rows) {
        if (rows <= 7) return;
        ScrollView sv = d.findViewById(R.id.sheetScroll);
        if (sv == null) return;
        int h = (int) (7 * 64 * d.getContext().getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = sv.getLayoutParams();
        lp.height = h;
        sv.setLayoutParams(lp);
    }
}
