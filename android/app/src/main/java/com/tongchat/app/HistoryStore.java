package com.tongchat.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 聊天记录本地持久化（仅保存在手机私有目录，服务端不存储）。
 *
 * filesDir/history/<用户id>/history.json   每个登录账号一份，重新登录自动读取
 * filesDir/history/<用户id>/media/         图片、语音、视频、文件的原文件
 */
public final class HistoryStore {

    private HistoryStore() {}

    public static File userDir(Context c, String uid) {
        File dir = new File(new File(c.getFilesDir(), "history"), safe(uid));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** 旧版本升级后没有资料缓存时，用最近写入的本地历史目录推断上次登录账号。 */
    public static String latestUserId(Context c) {
        File root = new File(c.getFilesDir(), "history");
        File[] dirs = root.listFiles();
        if (dirs == null) return "";
        String best = "";
        long newest = 0;
        int count = 0;
        for (File dir : dirs) {
            if (dir == null || !dir.isDirectory()) continue;
            File file = new File(dir, "history.json");
            if (!file.exists()) continue;
            count++;
            long modified = file.lastModified();
            if (modified > newest) {
                newest = modified;
                best = dir.getName();
            }
        }
        // 只有一份历史时才敢推断；多账号设备不猜，等后台资料返回
        return count == 1 ? best : "";
    }

    public static File mediaDir(Context c, String uid) {
        File dir = new File(userDir(c, uid), "media");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File historyFile(Context c, String uid) {
        return new File(userDir(c, uid), "history.json");
    }

    /** 把媒体字节写入持久目录，返回可直接播放/打开的文件；失败返回 null。 */
    public static File saveMedia(Context c, String uid, String id, String name, String mime, byte[] bytes) {
        if (c == null || uid == null || bytes == null) return null;
        try {
            File out = new File(mediaDir(c, uid), safe(id) + "." + extOf(name, mime));
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** 保存当前账号的全部会话；调用方需在主线程构造，避免并发改列表。 */
    public static void save(Context c, String uid, Map<String, List<Msg>> messages, Map<String, Integer> unread) {
        if (c == null || uid == null) return;
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("savedAt", System.currentTimeMillis());

            JSONObject chats = new JSONObject();
            for (Map.Entry<String, List<Msg>> entry : messages.entrySet()) {
                List<Msg> list = entry.getValue();
                if (list == null || list.isEmpty()) continue;
                JSONArray arr = new JSONArray();
                for (Msg m : list) {
                    if (m == null) continue;
                    arr.put(toJson(m));
                }
                if (arr.length() > 0) chats.put(entry.getKey(), arr);
            }
            root.put("chats", chats);

            JSONObject unreadObj = new JSONObject();
            for (Map.Entry<String, Integer> entry : unread.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0) {
                    unreadObj.put(entry.getKey(), entry.getValue());
                }
            }
            root.put("unread", unreadObj);

            writeAtomic(historyFile(c, uid), root.toString());
        } catch (Exception ignored) {}
    }

    /** 登录成功后调用：清空内存会话并读取该账号本地文件。 */
    public static void load(Context c, String uid, Map<String, List<Msg>> messages, Map<String, Integer> unread) {
        messages.clear();
        unread.clear();
        if (c == null || uid == null) return;

        File file = historyFile(c, uid);
        if (!file.exists()) return;

        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            JSONObject root = new JSONObject(out.toString("UTF-8"));
            JSONObject chats = root.optJSONObject("chats");
            List<Msg> stray = new ArrayList<>();
            if (chats != null) {
                Iterator<String> keys = chats.keys();
                while (keys.hasNext()) {
                    String friendId = keys.next();
                    JSONArray arr = chats.optJSONArray(friendId);
                    if (arr == null) continue;
                    List<Msg> list = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        Msg m = fromJson(o, userDir(c, uid));
                        if (m != null) list.add(m);
                    }
                    Collections.sort(list, (a, b) -> Long.compare(a.ts, b.ts));
                    if (!list.isEmpty()) {
                        if (uid.equals(friendId)) stray.addAll(list);
                        else messages.put(friendId, list);
                    }
                }
            }
            // 修复旧版本单聊收消息误存到“自己 id”下的记录：按发送者重新归档
            for (Msg m : stray) {
                String key = m.group ? m.to : m.from;
                if (key.isEmpty() || uid.equals(key)) continue;
                List<Msg> target = messages.get(key);
                if (target == null) {
                    target = new ArrayList<>();
                    messages.put(key, target);
                }
                boolean dup = false;
                for (Msg x : target) if (x.id != null && x.id.equals(m.id)) { dup = true; break; }
                if (!dup) target.add(m);
            }
            for (List<Msg> list : messages.values()) {
                Collections.sort(list, (a, b) -> Long.compare(a.ts, b.ts));
            }
            JSONObject unreadObj = root.optJSONObject("unread");
            if (unreadObj != null) {
                Iterator<String> keys = unreadObj.keys();
                while (keys.hasNext()) {
                    String friendId = keys.next();
                    int count = unreadObj.optInt(friendId, 0);
                    if (count > 0 && !uid.equals(friendId)) unread.put(friendId, count);
                }
            }
        } catch (Exception ignored) {
            messages.clear();
            unread.clear();
        }
    }

    private static JSONObject toJson(Msg m) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", m.id);
        o.put("from", m.from);
        o.put("to", m.to);
        o.put("kind", m.kind);
        o.put("text", m.text);
        o.put("name", m.name);
        o.put("mime", m.mime);
        o.put("size", m.size);
        o.put("duration", m.duration);
        o.put("ts", m.ts);
        o.put("status", m.status);
        o.put("progress", m.progress);
        o.put("width", m.width);
        o.put("height", m.height);
        o.put("group", m.group);
        o.put("senderName", m.senderName);
        o.put("senderAvatar", m.senderAvatar);
        if (m.file != null && m.file.exists()) o.put("path", m.file.getAbsolutePath());
        return o;
    }

    private static Msg fromJson(JSONObject o, File userDir) {
        if (o == null) return null;
        Msg m = new Msg();
        m.id = o.optString("id", "");
        m.from = o.optString("from", "");
        m.to = o.optString("to", "");
        m.kind = o.optString("kind", "text");
        m.text = o.optString("text", "");
        m.name = o.optString("name", "");
        m.mime = o.optString("mime", "");
        m.size = o.optLong("size", 0);
        m.duration = o.optInt("duration", 0);
        m.ts = o.optLong("ts", 0);
        m.status = o.optString("status", "sent");
        m.progress = o.optInt("progress", 0);
        m.width = o.optInt("width", 0);
        m.height = o.optInt("height", 0);
        m.group = o.optBoolean("group", false);
        m.senderName = o.optString("senderName", "");
        m.senderAvatar = o.optString("senderAvatar", "🙂");

        // 上次进程被杀时没传完的消息，不能显示成一直“发送中”
        if ("sending".equals(m.status) || "receiving".equals(m.status)) {
            m.status = "failed";
            m.progress = 0;
        }
        if (m.id.isEmpty()) return null;

        String path = o.optString("path", "");
        if (!path.isEmpty()) {
            try {
                File file = new File(path);
                String base = userDir.getCanonicalPath();
                if (file.exists() && file.getCanonicalPath().startsWith(base + File.separator)) {
                    m.file = file;
                }
            } catch (Exception ignored) {}
        }
        return m;
    }

    private static void writeAtomic(File target, String content) throws Exception {
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes("UTF-8"));
        }
        if (!tmp.renameTo(target)) {
            try (FileInputStream in = new FileInputStream(tmp);
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            tmp.delete();
        }
    }

    private static String safe(String value) {
        if (value == null) return "unknown";
        return value.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private static String extOf(String name, String mime) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1).toLowerCase();
                if (ext.matches("[a-z0-9]{1,8}")) return ext;
            }
        }
        String m = mime == null ? "" : mime.toLowerCase();
        if (m.contains("jpeg") || m.contains("jpg")) return "jpg";
        if (m.contains("png")) return "png";
        if (m.contains("webp")) return "webp";
        if (m.contains("gif")) return "gif";
        if (m.contains("audio/mp4") || m.contains("m4a")) return "m4a";
        if (m.contains("audio")) return "audio";
        if (m.contains("video")) return "mp4";
        return "bin";
    }
}
