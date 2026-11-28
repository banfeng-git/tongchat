package com.tongchat.app;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import java.util.function.Consumer;

public final class Ui {
    private Ui() {}

    public static void toast(Context c, String text) {
        if (c == null || text == null) return;
        Toast.makeText(c, text, Toast.LENGTH_SHORT).show();
    }

    public static int dp(Context c, float value) {
        return (int) (value * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static String size(long bytes) {
        if (bytes <= 0) return "0 B";
        String[] units = {"B", "KB", "MB", "GB"};
        double v = bytes;
        int i = 0;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return (v >= 100 ? String.format("%.0f", v) : String.format("%.1f", v)) + " " + units[i];
    }

    public static final String[] AVATAR_PRESETS = {
            "🙂", "😎", "🐱", "🐰", "🐼",
            "preset:anime1", "preset:anime2", "preset:anime3", "preset:anime4",
            "preset:anime5", "preset:anime6", "preset:anime7", "preset:anime8"
    };

    public static int avatarRes(String avatar) {
        if (avatar == null) return 0;
        switch (avatar) {
            case "preset:anime1": return R.drawable.avatar_anime1;
            case "preset:anime2": return R.drawable.avatar_anime2;
            case "preset:anime3": return R.drawable.avatar_anime3;
            case "preset:anime4": return R.drawable.avatar_anime4;
            case "preset:anime5": return R.drawable.avatar_anime5;
            case "preset:anime6": return R.drawable.avatar_anime6;
            case "preset:anime7": return R.drawable.avatar_anime7;
            case "preset:anime8": return R.drawable.avatar_anime8;
            default: return 0;
        }
    }

    public static String avatarName(String avatar) {
        if (avatar != null && avatar.startsWith("preset:anime")) {
            return "二次元头像" + avatar.substring("preset:anime".length());
        }
        return avatar == null || avatar.isEmpty() ? "🙂" : avatar;
    }

    /** 支持 emoji 和内置二次元头像，所有头像 TextView 共用 */
    public static void setAvatar(TextView tv, String avatar) {
        if (tv == null) return;
        int res = avatarRes(avatar);
        if (res == 0) {
            tv.setText(avatar == null || avatar.isEmpty() ? "🙂" : avatar);
            tv.setBackgroundResource(R.drawable.bg_avatar);
            return;
        }
        Drawable base = ContextCompat.getDrawable(tv.getContext(), R.drawable.bg_avatar);
        Drawable face = ContextCompat.getDrawable(tv.getContext(), res);
        if (base == null || face == null) return;
        LayerDrawable layer = new LayerDrawable(new Drawable[]{base.mutate(), face.mutate()});
        int inset = dp(tv.getContext(), 3);
        layer.setLayerInset(1, inset, inset, inset, inset);
        tv.setText("");
        tv.setBackground(layer);
    }

    /** 头像选择器：emoji + 8 个内置二次元头像 */
    public static void showAvatarPicker(Context c, String current, Consumer<String> onPick) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 4));
        TextView tip = new TextView(c);
        tip.setText("选择一个头像");
        tip.setTextSize(12);
        tip.setTextColor(ContextCompat.getColor(c, R.color.text_dim));
        box.addView(tip);

        GridLayout grid = new GridLayout(c);
        grid.setColumnCount(4);
        grid.setPadding(0, dp(c, 8), 0, 0);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        box.addView(grid, gridLp);

        AlertDialog dialog = new AlertDialog.Builder(c)
                .setTitle("头像库")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();

        for (String value : AVATAR_PRESETS) {
            View cell;
            int res = avatarRes(value);
            if (res != 0) {
                ImageView iv = new ImageView(c);
                iv.setImageResource(res);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setBackgroundResource(R.drawable.bg_avatar);
                iv.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
                cell = iv;
            } else {
                TextView tv = new TextView(c);
                tv.setText(value);
                tv.setTextSize(24);
                tv.setGravity(Gravity.CENTER);
                tv.setBackgroundResource(R.drawable.bg_avatar);
                cell = tv;
            }
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = dp(c, 54);
            lp.height = dp(c, 54);
            lp.setMargins(dp(c, 7), dp(c, 7), dp(c, 7), dp(c, 7));
            cell.setLayoutParams(lp);
            cell.setOnClickListener(v -> {
                if (onPick != null) onPick.accept(value);
                dialog.dismiss();
            });
            grid.addView(cell);
        }
        dialog.show();
    }

    public static String time(long ts) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(ts);
        return String.format(java.util.Locale.CHINA, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }
}
