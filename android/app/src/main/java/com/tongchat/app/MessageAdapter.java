package com.tongchat.app;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.Intent;
import android.media.MediaPlayer;
import android.text.util.Linkify;import android.util.Patterns;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.List;

public class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.VH> {

    public interface ActionListener { void onMessageAction(Msg m); }

    private final Context context;
    private final List<Msg> data;
    private ActionListener actionListener;
    private MediaPlayer player;

    public MessageAdapter(Context context, List<Msg> data) {
        this.context = context;
        this.data = data;
    }

    public void setActionListener(ActionListener listener) {
        this.actionListener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_message, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Msg m = data.get(position);
        boolean mine = m.mine();

        h.bubble.removeAllViews();
        h.bubble.setPadding(dp(10), dp(8), dp(10), dp(8));
        h.bubble.setBackgroundResource(mine ? R.drawable.bg_bubble_me : R.drawable.bg_bubble_them);
        h.row.setGravity(mine ? Gravity.END : Gravity.START);
        Session session = Session.get();
        Friend friend = session.friend(m.from);
        if (mine) {
            h.avatarLeft.setVisibility(View.GONE);
            h.avatarRight.setVisibility(View.VISIBLE);
            Ui.setAvatar(h.avatarRight, session.me == null ? "🙂" : session.me.avatar);
        } else {
            h.avatarLeft.setVisibility(View.VISIBLE);
            h.avatarRight.setVisibility(View.GONE);
            String incomingAvatar = m.senderAvatar;
            if (m.group && incomingAvatar != null && !incomingAvatar.isEmpty()) {
                Ui.setAvatar(h.avatarLeft, incomingAvatar);
            } else {
                Ui.setAvatar(h.avatarLeft, friend == null ? "🙂" : friend.avatar);
            }
        }
        LinearLayout.LayoutParams metaLp = (LinearLayout.LayoutParams) h.meta.getLayoutParams();
        metaLp.gravity = mine ? Gravity.END : Gravity.START;
        h.meta.setLayoutParams(metaLp);

        switch (m.kind) {
            case "emoji":
                addEmoji(h, m);
                break;
            case "image":
                addImage(h, m);
                break;
            case "voice":
                addVoice(h, m);
                break;
            case "video":
                addFileCard(h, m, "🎬", m.name.isEmpty() ? "视频" : m.name, "点击播放");
                break;
            case "file":
            default:
                if ("file".equals(m.kind)) {
                    addFileCard(h, m, "📄", m.name.isEmpty() ? "文件" : m.name, "点击打开");
                } else {
                    addText(h, m);
                }
                break;
        }

        String time = Ui.time(m.ts);
        if (!mine && m.group && m.senderName != null && !m.senderName.isEmpty()) {
            time = m.senderName + " · " + time;
        }
        if (mine && "undelivered".equals(m.status)) {
            h.meta.setText(time + " · 未送达（对方不在线）");
            h.meta.setTextColor(ContextCompat.getColor(context, R.color.danger));
        } else if (mine && "queued".equals(m.status)) {
            h.meta.setText(time + " · 已发送，对方上线后送达");
            h.meta.setTextColor(ContextCompat.getColor(context, R.color.text_faint));
        } else {
            h.meta.setText(time);
            h.meta.setTextColor(ContextCompat.getColor(context, R.color.text_faint));
        }
        h.meta.setGravity(mine ? Gravity.END : Gravity.START);
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    public void updateProgress(String cid) {
        for (int i = 0; i < data.size(); i++) {
            if (data.get(i).id.equals(cid)) {
                notifyItemChanged(i);
                return;
            }
        }
    }

    public void releasePlayer() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {}
            player = null;
        }
    }

    /* ------------------------------ 各类气泡 ------------------------------ */

    private void addText(VH h, Msg m) {
        TextView tv = new TextView(context);
        tv.setMaxWidth(dp(260));
        tv.setText(m.text);
        tv.setTextSize(14);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextColor(m.mine() ? Color.WHITE : ContextCompat.getColor(context, R.color.text));
        h.bubble.addView(tv);
        h.bubble.setOnLongClickListener(v -> {
            if (actionListener != null) {
                actionListener.onMessageAction(m);
                return true;
            }
            return false;
        });

        String url = firstUrl(m.text);
        if (!url.isEmpty()) addLinkCard(h, url, m);
    }

    private String firstUrl(String text) {
        if (text == null) return "";
        try {
            java.util.regex.Matcher m = Patterns.WEB_URL.matcher(text);
            if (m.find()) {
                String u = m.group();
                if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                return u;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private void addLinkCard(VH h, String url, Msg m) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(8), dp(6), dp(8), dp(6));
        card.setBackgroundResource(R.drawable.bg_link_card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(228), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(5);
        card.setLayoutParams(lp);

        TextView icon = new TextView(context);
        icon.setText("🔗");
        icon.setTextSize(15);
        card.addView(icon);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), 0, 0, 0);
        TextView title = new TextView(context);
        String host = url;
        try { host = android.net.Uri.parse(url).getHost(); } catch (Exception ignored) {}
        title.setText(host == null || host.isEmpty() ? "网页链接" : host);
        title.setTextSize(11);
        title.setTextColor(ContextCompat.getColor(context, R.color.text));
        title.setSingleLine(true);
        TextView sub = new TextView(context);
        sub.setText("在通聊内打开 · 支持视频/下载");
        sub.setTextSize(9);
        sub.setTextColor(ContextCompat.getColor(context, R.color.text_dim));
        sub.setSingleLine(true);
        col.addView(title);
        col.addView(sub);
        card.addView(col);
        card.setOnClickListener(v -> {
            Intent intent = new Intent(context, WebViewActivity.class);
            intent.putExtra("url", url);
            context.startActivity(intent);
        });
        h.bubble.addView(card);
    }

    private void addEmoji(VH h, Msg m) {
        h.bubble.setBackground(null);
        h.bubble.setPadding(0, 0, 0, 0);
        TextView tv = new TextView(context);
        tv.setText(m.text);
        tv.setTextSize(30);
        h.bubble.addView(tv);
    }

    private void addImage(VH h, Msg m) {
        Bitmap bmp = null;
        if (m.data != null && m.data.length > 0) {
            if (m.bitmap == null) m.bitmap = MediaUtils.decode(m.data, 1200);
            bmp = m.bitmap;
        } else if (m.file != null && m.file.exists()) {
            if (m.bitmap == null) m.bitmap = MediaUtils.decodeFile(m.file, 1200);
            bmp = m.bitmap;
        }
        if (bmp != null) {
            ImageView iv = new ImageView(context);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setMaxWidth(dp(240));
            iv.setMaxHeight(dp(220));
            iv.setImageBitmap(bmp);
            h.bubble.setPadding(0, 0, 0, 0);
            h.bubble.setBackgroundResource(R.drawable.bg_card);
            iv.setOnClickListener(v -> openMedia(m, "image"));
            iv.setOnLongClickListener(v -> {
                if (actionListener != null) actionListener.onMessageAction(m);
                else saveMessage(m);
                return true;
            });
            h.bubble.addView(iv);
        } else if ("receiving".equals(m.status)) {
            addProgress(h, "🖼️ 图片接收中", m);
        } else {
            addMissing(h, "🖼️ 图片文件已失效");
        }
    }

    private void addVoice(VH h, Msg m) {
        if (m.file != null && m.file.exists()) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView play = new TextView(context);
            play.setText("▶");
            play.setTextSize(18);
            play.setTextColor(m.mine() ? Color.WHITE : ContextCompat.getColor(context, R.color.accent2));
            play.setPadding(0, 0, dp(8), 0);
            TextView dur = new TextView(context);
            dur.setText("语音 " + MediaUtils.duration(m.duration));
            dur.setTextSize(13);
            dur.setTextColor(m.mine() ? Color.WHITE : ContextCompat.getColor(context, R.color.text));
            row.addView(play);
            row.addView(dur);
            row.setOnClickListener(v -> playVoice(m.file));
            h.bubble.addView(row);
        } else if ("receiving".equals(m.status)) {
            addProgress(h, "🎤 语音接收中", m);
        } else {
            addMissing(h, "🎤 语音文件已失效");
        }
    }

    private void addFileCard(VH h, Msg m, String icon, String title, String action) {
        if ("receiving".equals(m.status)) {
            addProgress(h, icon + " 接收中", m);
            return;
        }
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView iconView = new TextView(context);
        iconView.setText(icon);
        iconView.setTextSize(22);
        iconView.setPadding(0, 0, dp(9), 0);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(13);
        name.setSingleLine(true);
        name.setTextColor(m.mine() ? Color.WHITE : ContextCompat.getColor(context, R.color.text));
        boolean available = m.file != null && m.file.exists();
        TextView sub = new TextView(context);
        sub.setText(Ui.size(m.size) + " · " + (available ? action : "文件已失效"));
        sub.setTextSize(10);
        sub.setTextColor(ContextCompat.getColor(context, R.color.text_dim));
        info.addView(name);
        info.addView(sub);

        row.addView(iconView);
        row.addView(info, new LinearLayout.LayoutParams(dp(190), LinearLayout.LayoutParams.WRAP_CONTENT));
        if (available) {
            row.setOnClickListener(v -> {
                if ("video".equals(m.kind)) openMedia(m, "video");
                else MediaUtils.openFile(context, m.file, m.mime);
            });
            if ("video".equals(m.kind) || "file".equals(m.kind)) {
                row.setOnLongClickListener(v -> {
                    if (actionListener != null) actionListener.onMessageAction(m);
                    else saveMessage(m);
                    return true;
                });
            }
        }
        h.bubble.addView(row);
    }

    private void saveMessage(Msg m) {
        File file = m.file;
        if ((file == null || !file.exists()) && m.data != null && m.data.length > 0) {
            file = MediaUtils.writeCache(context, m.id, m.name, m.mime, m.data);
        }
        if (file == null || !file.exists()) {
            Ui.toast(context, "原文件已失效，无法保存");
            return;
        }
        String name = m.name;
        if (name == null || name.trim().isEmpty()) {
            if ("image".equals(m.kind)) name = "IMG_" + m.ts + ".jpg";
            else if ("video".equals(m.kind)) name = "VID_" + m.ts + ".mp4";
            else name = "FILE_" + m.ts;
        }
        boolean ok = MediaUtils.saveToDownloads(context, file, name, m.mime);
        Ui.toast(context, ok ? "已保存到下载目录/通聊" : "保存失败，请检查存储权限");
    }

    private void addMissing(VH h, String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(12);
        tv.setTextColor(mineColor());
        h.bubble.addView(tv);
    }

    private int mineColor() {
        return ContextCompat.getColor(context, R.color.text_dim);
    }

    private void addProgress(VH h, String label, Msg m) {
        TextView tv = new TextView(context);
        tv.setText(label + " " + m.progress + "%");
        tv.setTextSize(12);
        tv.setTextColor(m.mine() ? Color.WHITE : ContextCompat.getColor(context, R.color.text_dim));
        ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(m.progress);
        bar.setProgressTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.accent2)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(190), dp(3));
        lp.topMargin = dp(6);
        h.bubble.addView(tv);
        h.bubble.addView(bar, lp);
    }

    private void playVoice(File file) {
        try {
            releasePlayer();
            player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            player.start();
            player.setOnCompletionListener(mp -> releasePlayer());
        } catch (Exception e) {
            Ui.toast(context, "语音播放失败");
        }
    }

    private void openMedia(Msg m, String kind) {
        File file = m.file;
        if ((file == null || !file.exists()) && m.data != null && m.data.length > 0) {
            String name = m.name;
            if (name == null || name.trim().isEmpty()) {
                name = "image".equals(kind) ? "IMG_" + m.ts + ".jpg" : "VID_" + m.ts + ".mp4";
            }
            file = MediaUtils.writeCache(context, m.id, name, m.mime, m.data);
        }
        if (file == null || !file.exists()) {
            Ui.toast(context, "文件已失效");
            return;
        }
        Intent intent = new Intent(context, MediaViewerActivity.class);
        intent.putExtra("path", file.getAbsolutePath());
        intent.putExtra("kind", kind);
        intent.putExtra("name", m.name);
        intent.putExtra("mime", m.mime);
        context.startActivity(intent);
    }

    private int dp(int value) {
        return Ui.dp(context, value);
    }

    static class VH extends RecyclerView.ViewHolder {
        LinearLayout row, bubble;
        TextView meta, avatarLeft, avatarRight;

        VH(@NonNull View v) {
            super(v);
            row = v.findViewById(R.id.row);
            bubble = v.findViewById(R.id.bubble);
            meta = v.findViewById(R.id.meta);
            avatarLeft = v.findViewById(R.id.avatarLeft);
            avatarRight = v.findViewById(R.id.avatarRight);
        }
    }
}
