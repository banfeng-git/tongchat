package com.tongchat.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/** 新消息、好友申请通知；新消息和申请使用不同的通知渠道，声音由系统设置决定。 */
public final class NotificationHelper {

    public static final String CHANNEL_CHAT = "chat_messages_v2";
    public static final String CHANNEL_REQUEST = "friend_requests";
    public static final String CHANNEL_SERVICE = "relay_service";

    private NotificationHelper() {}

    public static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (manager == null) return;

        NotificationChannel chat = new NotificationChannel(
                CHANNEL_CHAT, "新消息", NotificationManager.IMPORTANCE_HIGH);
        chat.setDescription("好友发来的新消息");
        chat.enableVibration(true);
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (sound != null) {
            chat.setSound(sound, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
        }
        manager.createNotificationChannel(chat);

        NotificationChannel request = new NotificationChannel(
                CHANNEL_REQUEST, "好友申请", NotificationManager.IMPORTANCE_HIGH);
        request.setDescription("好友申请与申请结果");
        request.enableVibration(true);
        manager.createNotificationChannel(request);

        NotificationChannel service = new NotificationChannel(
                CHANNEL_SERVICE, "保持在线", NotificationManager.IMPORTANCE_LOW);
        service.setDescription("保持通聊在后台接收消息");
        service.setShowBadge(false);
        manager.createNotificationChannel(service);
    }

    public static void requestPermission(android.app.Activity activity, int requestCode) {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(activity, "android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, requestCode);
        }
    }

    private static long lastToneAt = 0;

    private static boolean chatChannelMuted(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_CHAT);
        if (channel == null) return true;
        return channel.getImportance() == NotificationManager.IMPORTANCE_NONE
                || channel.getSound() == null;
    }

    /** 通知被关闭/渠道静音时，App 内仍播放系统提示音 */
    private static void playAlert(Context c) {
        playMessageTone(c);
    }

    /** 供前台聊天页收到新消息时补一个提示音 */
    public static void playMessageTone(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastToneAt < 1200) return;
        lastToneAt = now;
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            Ringtone ringtone = RingtoneManager.getRingtone(c, uri);
            if (ringtone == null) return;
            if (Build.VERSION.SDK_INT >= 21) {
                ringtone.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            new Handler(Looper.getMainLooper()).post(ringtone::play);
        } catch (Exception ignored) {}
    }

    private static boolean canNotify(Context c) {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(c, "android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(c).areNotificationsEnabled();
    }

    public static void notifyMessage(Context c, String friendId, String sender, String preview, int unread) {
        notifyMessage(c, friendId, "", sender, preview, unread);
    }

    public static void notifyMessage(Context c, String friendId, String groupId, String sender, String preview, int unread) {
        if (!canNotify(c) || chatChannelMuted(c)) {
            playAlert(c);
            return;
        }
        Intent intent = new Intent(c, ChatActivity.class);
        intent.putExtra("friendId", friendId);
        if (groupId != null && !groupId.isEmpty()) intent.putExtra("groupId", groupId);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, friendId.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_CHAT)
                .setSmallIcon(R.drawable.ic_stat_chat)
                .setContentTitle(sender == null || sender.isEmpty() ? "通聊" : sender)
                .setContentText(preview == null ? "新消息" : preview)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setNumber(Math.max(1, unread))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setGroup("chat");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setDefaults(NotificationCompat.DEFAULT_ALL);
        }
        NotificationManagerCompat.from(c).notify(friendId.hashCode(), b.build());
    }

    public static void notifyFriendRequest(Context c, String requestId, String fromName, String message) {
        if (!canNotify(c)) return;
        Intent intent = new Intent(c, HomeActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, ("req:" + requestId).hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_REQUEST)
                .setSmallIcon(R.drawable.ic_stat_chat)
                .setContentTitle("好友申请")
                .setContentText((fromName == null ? "有人" : fromName) + " 请求添加你为好友"
                        + (message == null || message.isEmpty() ? "" : "：" + message))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setGroup("friend_request");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setDefaults(NotificationCompat.DEFAULT_ALL);
        }
        NotificationManagerCompat.from(c).notify(("req:" + requestId).hashCode(), b.build());
    }

    public static void notifyAccepted(Context c, String name) {
        if (!canNotify(c)) return;
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_REQUEST)
                .setSmallIcon(R.drawable.ic_stat_chat)
                .setContentTitle("好友申请已通过")
                .setContentText((name == null ? "对方" : name) + " 已通过你的好友申请")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setGroup("friend_request");
        NotificationManagerCompat.from(c).notify(("accepted:" + name).hashCode(), b.build());
    }

    public static Notification serviceNotification(Context c) {
        Intent intent = new Intent(c, HomeActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 9001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(c, CHANNEL_SERVICE)
                .setSmallIcon(R.drawable.ic_stat_chat)
                .setContentTitle("通聊正在保持在线")
                .setContentText("有新消息时会在这里提醒")
                .setContentIntent(pi)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }
}
