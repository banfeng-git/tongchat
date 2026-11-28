package com.tongchat.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 全局会话：好友、在线状态、消息、WebSocket 中转。
 * 聊天记录只写入本机私有目录（HistoryStore），服务端仍然只转发、不存储。
 */
public class Session implements RelayClient.Listener {

    public interface Listener {
        default void onFriends() {}
        default void onRequests() {}
        default void onPresence() {}
        default void onMessages(String friendId) {}
        default void onProgress(String friendId, String cid) {}
        default void onTyping(String from, boolean on) {}
        default void onConn(boolean up) {}
        default void onToast(String text) {}
        default void onProfile() {}
    }

    public static class Transfer {
        public String cid;
        public String from;
        public String kind;
        public String name;
        public String mime;
        public boolean group;
        public long size;
        public int total;
        public int received;
        public byte[][] chunks;
        public Msg msg;
    }

    private static Session instance;

    public static Session get() {
        if (instance == null) instance = new Session();
        return instance;
    }

    private Session() {}

    public Context app;
    public User me;
    public String token = "";
    public String relayUrl = "";
    public int chunkBytes = 32 * 1024;
    public long maxFileBytes = 20L * 1024 * 1024;

    public final List<Friend> friends = new ArrayList<>();
    public final List<Group> groups = new ArrayList<>();
    public final List<FriendRequest> incoming = new ArrayList<>();
    public final List<FriendRequest> outgoing = new ArrayList<>();
    public final Set<String> online = new HashSet<>();
    public final Map<String, Integer> unread = new HashMap<>();
    public final Map<String, List<Msg>> messages = new HashMap<>();
    public final Map<String, Transfer> transfers = new HashMap<>();
    public final Set<String> aborted = new HashSet<>();

    public String activeChatId = "";
    private RelayClient relay;
    private final List<Listener> listeners = new ArrayList<>();
    private boolean connected = false;
    private long friendsFreshAt = 0;
    private final Handler saveHandler = new Handler(Looper.getMainLooper());
    private final Runnable saveTask = this::persistNow;

    public void init(Context context) {
        if (app == null) app = context.getApplicationContext();
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public boolean loggedIn() {
        return me != null && !token.isEmpty();
    }

    public void signIn(String token, User user) {
        signIn(token, user, null);
    }

    /** 登录/自动校验响应里若带好友列表，直接写入内存和缓存，首页不用再等一次网络请求。 */
    public void signIn(String token, User user, JSONArray friendsFromServer) {
        saveHandler.removeCallbacks(saveTask);
        this.token = token == null ? "" : token;
        this.me = user;
        if (app != null && user != null && !user.id.isEmpty()) {
            HistoryStore.load(app, user.id, messages, unread);
            friends.clear();
            if (friendsFromServer != null) {
                for (int i = 0; i < friendsFromServer.length(); i++) {
                    JSONObject o = friendsFromServer.optJSONObject(i);
                    if (o != null) friends.add(Friend.from(o));
                }
                Prefs.setFriends(app, user.id, friendsFromServer.toString());
                friendsFreshAt = System.currentTimeMillis();
            } else {
                loadCachedFriends();
            }
            ensureLocalFriends();
        }
        Prefs.setToken(app, this.token);
        Prefs.setUser(app, user);
        for (Listener l : listeners) {
            l.onProfile();
            l.onFriends();
        }
    }

    /** 后台校验返回的资料：同一账号只更新资料/好友，不重新加载历史，避免首页闪一下。 */
    public void applyServerProfile(User user, JSONArray friendsFromServer) {
        if (user == null) return;
        if (me == null || !me.id.equals(user.id)) {
            signIn(token, user, friendsFromServer);
            return;
        }
        me = user;
        Prefs.setUser(app, user);
        if (friendsFromServer != null) {
            friends.clear();
            for (int i = 0; i < friendsFromServer.length(); i++) {
                JSONObject o = friendsFromServer.optJSONObject(i);
                if (o != null) friends.add(Friend.from(o));
            }
            Prefs.setFriends(app, user.id, friendsFromServer.toString());
            friendsFreshAt = System.currentTimeMillis();
        }
        for (Listener l : listeners) {
            l.onProfile();
            l.onFriends();
        }
    }

    /** 有 token 但还没有资料缓存（覆盖安装首次启动）：先用最近的历史目录把消息页撑起来。 */
    public boolean restoreLocal(String token) {
        if (app == null) return false;
        String uid = HistoryStore.latestUserId(app);
        if (uid == null || uid.isEmpty()) return false;
        this.token = token == null ? "" : token;
        User cached = new User();
        cached.id = uid;
        this.me = cached;
        HistoryStore.load(app, uid, messages, unread);
        loadCachedFriends();
        ensureLocalFriends();
        Prefs.setToken(app, this.token);
        for (Listener l : listeners) {
            l.onProfile();
            l.onFriends();
        }
        return true;
    }

    public void signOut() {
        saveHandler.removeCallbacks(saveTask);
        persistNow();
        if (app != null) Api.logout(app, new Api.Cb() {
            @Override public void ok(JSONObject data) {}
            @Override public void fail(String message, int status) {}
        });
        token = "";
        me = null;
        if (app != null) {
            Prefs.setToken(app, "");
            Prefs.clearUser(app);
        }
        disconnect();
        friends.clear();
        friendsFreshAt = 0;
        incoming.clear();
        outgoing.clear();
        online.clear();
        unread.clear();
        messages.clear();
        transfers.clear();
        aborted.clear();
        activeChatId = "";
        for (Listener l : listeners) {
            l.onFriends();
            l.onRequests();
            l.onPresence();
            l.onProfile();
        }
    }

    public Friend friend(String id) {
        for (Friend f : friends) if (f.id.equals(id)) return f;
        return null;
    }

    public Group group(String id) {
        for (Group g : groups) if (g.id.equals(id)) return g;
        return null;
    }

    public void notifyProfile() {
        for (Listener l : listeners) l.onProfile();
    }

    public void loadGroups() {
        if (app == null) return;
        Api.groups(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                groups.clear();
                JSONArray arr = data.optJSONArray("groups");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null) groups.add(Group.from(o));
                    }
                }
                for (Listener l : listeners) l.onFriends();
            }

            @Override
            public void fail(String message, int status) {
                if (status == 401) signOut();
            }
        });
    }

    public List<Msg> messagesOf(String friendId) {
        List<Msg> list = messages.get(friendId);
        if (list == null) {
            list = new ArrayList<>();
            messages.put(friendId, list);
        }
        return list;
    }

    public void markRead(String friendId) {
        unread.remove(friendId);
        scheduleSave();
        for (Listener l : listeners) l.onFriends();
    }

    /** 立即把当前账号聊天记录写盘（onPause / 退出登录时调用）。 */
    public void persistNow() {
        if (app == null || me == null || me.id.isEmpty()) return;
        HistoryStore.save(app, me.id, messages, unread);
    }

    private void scheduleSave() {
        if (app == null || me == null || me.id.isEmpty()) return;
        saveHandler.removeCallbacks(saveTask);
        saveHandler.postDelayed(saveTask, 300);
    }

    /* ------------------------------ 数据加载 ------------------------------ */

    public void loadProfile(Runnable done) {
        if (app == null) return;
        Api.me(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                JSONObject u = data.optJSONObject("user");
                if (u != null) me = User.from(u);
                if (done != null) done.run();
            }

            @Override
            public void fail(String message, int status) {
                if (done != null) done.run();
            }
        });
    }

    private void loadCachedFriends() {
        if (app == null || me == null || me.id.isEmpty()) return;
        friends.clear();
        String raw = Prefs.friends(app, me.id);
        if (raw.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) friends.add(Friend.from(o));
            }
        } catch (Exception ignored) {}
    }

    /** 好友缓存缺失时，用本地聊天记录里的会话 id 补出临时联系人，保证打开就能看到之前的会话。 */
    private void ensureLocalFriends() {
        if (me == null || me.id.isEmpty()) return;
        for (String id : messages.keySet()) {
            if (id == null || id.isEmpty() || id.equals(me.id)) continue;
            if (friend(id) != null) continue;
            List<Msg> list = messages.get(id);
            boolean group = false;
            if (list != null) for (Msg m : list) if (m.group) { group = true; break; }
            if (group) continue;
            Friend f = new Friend();
            f.id = id;
            f.avatar = "🙂";
            String tail = id.length() > 4 ? id.substring(id.length() - 4) : id;
            f.displayName = "好友 " + tail;
            friends.add(f);
        }
    }

    public void loadFriends() {
        if (app == null) return;
        // 登录响应刚带回好友列表，首页 onResume 不必再发一次慢请求
        if (friendsFreshAt > 0 && System.currentTimeMillis() - friendsFreshAt < 5000) {
            for (Listener l : listeners) l.onFriends();
            return;
        }
        Api.friends(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                friends.clear();
                JSONArray arr = data.optJSONArray("friends");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null) friends.add(Friend.from(o));
                    }
                }
                if (arr != null && me != null && !me.id.isEmpty()) {
                    Prefs.setFriends(app, me.id, arr.toString());
                }
                friendsFreshAt = System.currentTimeMillis();
                watchFriends();
                for (Listener l : listeners) l.onFriends();
            }

            @Override
            public void fail(String message, int status) {
                if (status == 401) signOut();
            }
        });
    }

    public void loadRequests() {
        if (app == null) return;
        Api.requests(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                incoming.clear();
                outgoing.clear();
                JSONArray in = data.optJSONArray("incoming");
                if (in != null) {
                    for (int i = 0; i < in.length(); i++) {
                        JSONObject o = in.optJSONObject(i);
                        if (o != null) incoming.add(FriendRequest.from(o));
                    }
                }
                JSONArray out = data.optJSONArray("outgoing");
                if (out != null) {
                    for (int i = 0; i < out.length(); i++) {
                        JSONObject o = out.optJSONObject(i);
                        if (o != null) outgoing.add(FriendRequest.from(o));
                    }
                }
                for (Listener l : listeners) l.onRequests();
            }

            @Override
            public void fail(String message, int status) {
                if (status == 401) signOut();
            }
        });
    }

    public void loadConfig() {
        if (app == null) return;
        Api.config(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                relayUrl = data.optString("relayUrl", "");
                chunkBytes = Math.max(8192, data.optInt("chunkBytes", 32 * 1024));
                maxFileBytes = Math.min(20L * 1024 * 1024, data.optLong("maxFileBytes", 20L * 1024 * 1024));
            }

            @Override
            public void fail(String message, int status) {}
        });
    }

    /** 自动切换服务器后：重新取配置并用新地址重建连接。 */
    public void onServerChanged() {
        if (app == null || token.isEmpty()) return;
        relayUrl = "";
        disconnect();
        Api.config(app, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                relayUrl = data.optString("relayUrl", "");
                chunkBytes = Math.max(8192, data.optInt("chunkBytes", 32 * 1024));
                maxFileBytes = Math.min(20L * 1024 * 1024, data.optLong("maxFileBytes", 20L * 1024 * 1024));
                if (!token.isEmpty()) connect();
            }

            @Override
            public void fail(String message, int status) {
                if (!token.isEmpty()) connect();
            }
        });
        loadFriends();
        loadRequests();
    }

    /* ------------------------------ 连接 ------------------------------ */

    public void connect() {
        if (app == null || token.isEmpty()) return;
        disconnect();
        relay = new RelayClient(this);
        relay.connect(Prefs.baseUrl(app), relayUrl, token);
    }

    /** 已有连接就不重建，避免切页面时抖动 */
    public void ensureConnected() {
        if (relay == null) connect();
    }

    public boolean hasRelay() {
        return relay != null;
    }

    public void disconnect() {
        if (relay != null) relay.close();
        relay = null;
        connected = false;
        for (Listener l : listeners) l.onConn(false);
    }

    public void reconnect() {
        connect();
    }

    public boolean isConnected() {
        return connected && relay != null && relay.isOpen();
    }

    public void watchFriends() {
        if (relay == null || !relay.isOpen()) return;
        JSONObject frame = new JSONObject();
        JSONArray ids = new JSONArray();
        for (Friend f : friends) ids.put(f.id);
        try {
            frame.put("type", "watch");
            frame.put("ids", ids);
        } catch (Exception ignored) {}
        relay.send(frame);
    }

    @Override public void onOpen() {
        connected = true;
        watchFriends();
        for (Listener l : listeners) l.onConn(true);
    }

    @Override public void onClosed() {
        connected = false;
        for (Listener l : listeners) l.onConn(false);
    }

    /* ------------------------------ 发送 ------------------------------ */

    public boolean sendText(String friendId, String text) {
        if (relay == null || !relay.isOpen()) {
            toast("连接尚未建立，请稍候");
            return false;
        }
        String trimmed = text == null ? "" : text;
        if (trimmed.trim().isEmpty()) return false;

        String id = newId();
        String kind = isEmojiOnly(trimmed) ? "emoji" : "text";
        Msg msg = new Msg();
        msg.id = id;
        msg.from = me != null ? me.id : "";
        msg.to = friendId;
        msg.kind = kind;
        msg.text = trimmed;
        msg.group = group(friendId) != null;
        msg.ts = System.currentTimeMillis();
        msg.status = "sent";
        addMessage(friendId, msg);

        JSONObject frame = new JSONObject();
        JSONObject body = new JSONObject();
        try {
            body.put("id", id);
            body.put("kind", kind);
            body.put("text", trimmed);
            frame.put("type", "msg");
            frame.put("to", friendId);
            frame.put("msg", body);
            relay.send(frame);
        } catch (Exception ignored) {}
        return true;
    }

    public void sendBytes(String friendId, String kind, String name, String mime, byte[] data, int duration) {
        if (app == null || me == null) return;
        if (relay == null || !relay.isOpen()) {
            toast("连接尚未建立，请稍候");
            return;
        }
        if (data == null || data.length == 0) return;
        if (data.length > maxFileBytes) {
            toast("文件过大，单次最多 " + Ui.size(maxFileBytes));
            return;
        }

        final String cid = newId();
        final int total = Math.max(1, (int) Math.ceil(data.length / (double) chunkBytes));
        final Msg msg = new Msg();
        msg.id = cid;
        msg.from = me.id;
        msg.to = friendId;
        msg.kind = kind;
        msg.name = name;
        msg.mime = mime;
        msg.size = data.length;
        msg.duration = duration;
        msg.group = group(friendId) != null;
        msg.ts = System.currentTimeMillis();
        msg.status = "sending";
        msg.progress = 0;
        if ("image".equals(kind)) {
            msg.data = data;
            msg.file = HistoryStore.saveMedia(app, me.id, cid, name, mime, data);
        } else {
            msg.file = HistoryStore.saveMedia(app, me.id, cid, name, mime, data);
            if (msg.file == null) msg.file = MediaUtils.writeCache(app, cid, name, mime, data);
        }
        addMessage(friendId, msg);

        JSONObject start = new JSONObject();
        try {
            start.put("type", "file-start");
            start.put("to", friendId);
            start.put("cid", cid);
            start.put("kind", kind);
            start.put("name", name);
            start.put("mime", mime);
            start.put("size", data.length);
            start.put("total", total);
            start.put("duration", duration);
            start.put("width", msg.width);
            start.put("height", msg.height);
            relay.send(start);
        } catch (Exception ignored) {}

        final Context ctx = app;
        final RelayClient client = relay;
        final String finalFriend = friendId;
        new Thread(() -> {
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            int seq = 0;
            int lastPct = -1;
            while (seq < total) {
                if (aborted.contains(cid)) {
                    JSONObject cancel = new JSONObject();
                    try {
                        cancel.put("type", "file-cancel");
                        cancel.put("to", finalFriend);
                        cancel.put("cid", cid);
                        client.send(cancel);
                    } catch (Exception ignored) {}
                    msg.status = "undelivered";
                    msg.progress = 0;
                    main.post(() -> notifyMessages(finalFriend));
                    return;
                }
                int offset = seq * chunkBytes;
                int len = Math.min(chunkBytes, data.length - offset);
                byte[] part = new byte[len];
                System.arraycopy(data, offset, part, 0, len);

                JSONObject chunk = new JSONObject();
                try {
                    chunk.put("type", "file-chunk");
                    chunk.put("to", finalFriend);
                    chunk.put("cid", cid);
                    chunk.put("seq", seq);
                    chunk.put("data", MediaUtils.b64(part));
                    client.send(chunk);
                } catch (Exception ignored) {}

                msg.progress = (int) Math.min(99, Math.round(((seq + 1) / (double) total) * 100));
                final String fId = finalFriend;
                final String cidFinal = cid;
                if (msg.progress != lastPct) {
                    lastPct = msg.progress;
                    main.post(() -> {
                        for (Listener l : listeners) l.onProgress(fId, cidFinal);
                    });
                }

                seq++;
                // relay 每 10 秒最多 400 帧：约 25ms/片，避免大文件触发限流
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ignored) {}
            }

            JSONObject end = new JSONObject();
            try {
                end.put("type", "file-end");
                end.put("to", finalFriend);
                end.put("cid", cid);
                client.send(end);
            } catch (Exception ignored) {}
            msg.progress = 100;
            msg.status = "sent";
            main.post(() -> {
                scheduleSave();
                notifyMessages(finalFriend);
            });
        }, "send-" + cid).start();
    }

    /** 语音：先写临时文件再读成字节（MediaRecorder 直接输出） */
    public void sendVoice(String friendId, File file, int duration) {
        try {
            byte[] bytes = readFile(file);
            sendBytes(friendId, "voice", "语音-" + duration + "秒.m4a", "audio/mp4", bytes, duration);
            if (file.exists()) file.delete();
        } catch (Exception e) {
            toast("语音发送失败");
        }
    }

    public void sendTyping(String friendId, boolean on) {
        if (relay == null || !relay.isOpen()) return;
        JSONObject f = new JSONObject();
        try {
            f.put("type", "typing");
            f.put("to", friendId);
            f.put("on", on);
        } catch (Exception ignored) {}
        relay.send(f);
    }

    /* ------------------------------ 接收 ------------------------------ */

    @Override
    public void onFrame(JSONObject d) {
        String type = d.optString("type", "");
        switch (type) {
            case "ready":
                connected = true;
                for (Listener l : listeners) l.onConn(true);
                break;
            case "presence-init": {
                JSONArray arr = d.optJSONArray("online");
                online.clear();
                if (arr != null) for (int i = 0; i < arr.length(); i++) online.add(arr.optString(i));
                for (Listener l : listeners) l.onPresence();
                break;
            }
            case "presence": {
                String uid = d.optString("uid", "");
                if (d.optBoolean("online", false)) online.add(uid);
                else online.remove(uid);
                for (Listener l : listeners) l.onPresence();
                break;
            }
            case "friend_request": {
                JSONObject rj = d.optJSONObject("request");
                if (rj == null) break;
                FriendRequest request = FriendRequest.from(rj);
                boolean exists = false;
                for (FriendRequest r : incoming) if (r.id.equals(request.id)) exists = true;
                if (!exists && !request.id.isEmpty()) {
                    incoming.add(0, request);
                    for (Listener l : listeners) l.onRequests();
                    if (app != null) {
                        NotificationHelper.notifyFriendRequest(app, request.id,
                                request.user.label(), request.message);
                    }
                }
                break;
            }

            case "friend_accepted": {
                JSONObject fj = d.optJSONObject("friend");
                if (fj == null) break;
                String fid = fj.optString("id", "");
                for (int i = outgoing.size() - 1; i >= 0; i--) {
                    if (outgoing.get(i).user != null && fid.equals(outgoing.get(i).user.id)) {
                        outgoing.remove(i);
                    }
                }
                Friend f = Friend.from(fj);
                boolean exists = false;
                for (Friend x : friends) if (x.id.equals(f.id)) exists = true;
                if (!exists && !f.id.isEmpty()) friends.add(f);
                for (Listener l : listeners) {
                    l.onRequests();
                    l.onFriends();
                }
                if (app != null) {
                    NotificationHelper.notifyAccepted(app, f.label());
                }
                loadRequests();
                break;
            }

            case "request_rejected": {
                String requestId = d.optString("requestId", "");
                for (int i = outgoing.size() - 1; i >= 0; i--) {
                    if (requestId.equals(outgoing.get(i).id)) outgoing.remove(i);
                }
                for (Listener l : listeners) l.onRequests();
                toast("对方拒绝了你的好友申请");
                break;
            }

            case "friend_removed": {
                JSONObject by = d.optJSONObject("by");
                String fid = by == null ? d.optString("uid", "") : by.optString("id", "");
                if (fid.isEmpty()) break;
                friends.removeIf(f -> f.id.equals(fid));
                unread.remove(fid);
                for (Listener l : listeners) l.onFriends();
                scheduleSave();
                break;
            }

            case "queued": {
                String cid = d.optString("cid", "");
                String to = d.optString("to", "");
                List<Msg> list = messagesOf(to);
                for (Msg m : list) {
                    if (m.id.equals(cid)) {
                        m.status = "queued";
                        m.progress = 100;
                    }
                }
                scheduleSave();
                notifyMessages(to);
                break;
            }

            case "msg": {
                if (d.optBoolean("group", false)) break; // 群聊功能已移除，不再接收群消息
                JSONObject body = d.optJSONObject("msg");
                if (body == null) break;
                Msg msg = new Msg();
                msg.id = body.optString("id", "");
                msg.from = d.optString("from", "");
                msg.to = d.optString("to", "");
                msg.kind = body.optString("kind", "text");
                msg.text = body.optString("text", "");
                msg.name = body.optString("name", "");
                msg.mime = body.optString("mime", "");
                msg.size = body.optLong("size", 0);
                msg.duration = body.optInt("duration", 0);
                msg.ts = d.optLong("ts", System.currentTimeMillis());
                msg.status = "received";
                msg.group = d.optBoolean("group", false);
                JSONObject sender = d.optJSONObject("sender");
                if (sender != null) {
                    msg.senderName = sender.optString("displayName", sender.optString("username", ""));
                    msg.senderAvatar = sender.optString("avatar", "🙂");
                }
                // 单聊消息的 to 是接收者自己，本地会话必须按发送者归类；群聊才用群 id
                addMessage(msg.group ? msg.to : msg.from, msg);
                break;
            }
            case "file-start": {
                if (d.optBoolean("group", false)) break; // 群聊功能已移除
                String cid = d.optString("cid", "");
                long size = d.optLong("size", 0);
                if (size > maxFileBytes) {
                    JSONObject cancel = new JSONObject();
                    try {
                        cancel.put("type", "file-cancel");
                        cancel.put("to", d.optString("from"));
                        cancel.put("cid", cid);
                        if (relay != null) relay.send(cancel);
                    } catch (Exception ignored) {}
                    break;
                }
                Transfer t = new Transfer();
                t.cid = cid;
                t.from = d.optString("from", "");
                t.kind = d.optString("kind", "file");
                t.group = d.optBoolean("group", false);
                t.name = d.optString("name", "");
                t.mime = d.optString("mime", "");
                t.size = size;
                t.total = Math.max(1, d.optInt("total", 1));
                t.chunks = new byte[t.total][];

                Msg msg = new Msg();
                msg.id = cid;
                msg.from = t.from;
                msg.group = t.group;
                msg.to = d.optString("to", "");
                msg.kind = t.kind;
                msg.name = t.name;
                msg.mime = t.mime;
                msg.size = size;
                msg.duration = d.optInt("duration", 0);
                msg.ts = d.optLong("ts", System.currentTimeMillis());
                JSONObject sender = d.optJSONObject("sender");
                if (sender != null) {
                    msg.senderName = sender.optString("displayName", sender.optString("username", ""));
                    msg.senderAvatar = sender.optString("avatar", "🙂");
                }
                msg.status = "receiving";
                t.msg = msg;
                transfers.put(cid, t);
                addMessage(t.group ? msg.to : t.from, msg);
                break;
            }
            case "file-chunk": {
                Transfer t = transfers.get(d.optString("cid", ""));
                if (t == null) break;
                try {
                    byte[] bytes = MediaUtils.unb64(d.optString("data", ""));
                    int seq = d.optInt("seq", -1);
                    if (seq >= 0 && seq < t.chunks.length) {
                        if (t.chunks[seq] == null) t.received += bytes.length;
                        t.chunks[seq] = bytes;
                    }
                    int pct = (int) Math.min(99, Math.round(t.received / (double) Math.max(1, t.size) * 100));
                    if (pct != t.msg.progress) {
                        t.msg.progress = pct;
                        for (Listener l : listeners) l.onProgress(t.group ? t.msg.to : t.from, t.cid);
                    }
                } catch (Exception ignored) {}
                break;
            }
            case "file-end": {
                String cid = d.optString("cid", "");
                Transfer t = transfers.remove(cid);
                if (t == null) break;
                byte[] data = join(t);
                if (data != null) {
                    t.msg.data = "image".equals(t.kind) ? data : null;
                    String uid = me == null ? "" : me.id;
                    File saved = uid.isEmpty() ? null : HistoryStore.saveMedia(app, uid, cid, t.name, t.mime, data);
                    t.msg.file = saved != null ? saved : MediaUtils.writeCache(app, cid, t.name, t.mime, data);
                    t.msg.status = "received";
                    t.msg.progress = 100;
                    scheduleSave();
                }
                notifyMessages(t.group ? t.msg.to : t.from);
                break;
            }
            case "file-cancel": {
                Transfer t = transfers.remove(d.optString("cid", ""));
                if (t != null) {
                    t.msg.status = "failed";
                    scheduleSave();
                    notifyMessages(t.group ? t.msg.to : t.from);
                }
                break;
            }
            case "undelivered": {
                String cid = d.optString("cid", "");
                aborted.add(cid);
                String target = d.optString("to", "");
                List<Msg> list = messagesOf(target);
                for (Msg m : list) {
                    if (m.id.equals(cid)) {
                        m.status = "undelivered";
                        m.progress = 0;
                    }
                }
                scheduleSave();
                notifyMessages(target);
                toast("对方不在线，消息未送达，仅保留在本机记录");
                break;
            }
            case "typing": {
                String from = d.optString("from", "");
                for (Listener l : listeners) l.onTyping(from, d.optBoolean("on", false));
                break;
            }
            case "error": {
                String code = d.optString("code", "");
                String text;
                switch (code) {
                    case "not_friend": text = "只能给好友发送消息"; break;
                    case "rate_limited": text = "发送过于频繁，请稍后再试"; break;
                    case "bad_transfer": text = "文件参数异常"; break;
                    case "bad_chunk": text = "文件分片异常"; break;
                    default: text = d.optString("message", "发送失败");
                }
                toast(text);
                break;
            }
            case "kicked":
                toast("已被管理员断开连接");
                break;
            default:
                break;
        }
    }

    private byte[] join(Transfer t) {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((int) Math.max(0, t.size));
            for (byte[] part : t.chunks) {
                if (part != null) out.write(part);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private void addMessage(String friendId, Msg msg) {
        messagesOf(friendId).add(msg);
        scheduleSave();
        boolean incoming = me == null || !me.id.equals(msg.from);
        if (incoming && friendId.equals(activeChatId) && app != null) {
            NotificationHelper.playMessageTone(app);
        }
        if (incoming && !friendId.equals(activeChatId)) {
            int count = unread.getOrDefault(friendId, 0) + 1;
            unread.put(friendId, count);
            for (Listener l : listeners) l.onFriends();
            if (app != null) {
                Group g = group(friendId);
                if (g != null) {
                    String who = msg.senderName == null || msg.senderName.isEmpty() ? "" : msg.senderName + "：";
                    NotificationHelper.notifyMessage(app, friendId, friendId, g.label(), who + msg.preview(), count);
                } else {
                    Friend f = friend(friendId);
                    NotificationHelper.notifyMessage(app, friendId,
                            f == null ? "新消息" : f.label(), msg.preview(), count);
                }
            }
        }
        notifyMessages(friendId);
    }

    private void notifyMessages(String friendId) {
        for (Listener l : listeners) l.onMessages(friendId);
    }

    private void toast(String text) {
        for (Listener l : listeners) l.onToast(text);
    }

    private static boolean isEmojiOnly(String text) {
        String s = text.trim();
        if (s.isEmpty() || s.length() > 8) return false;
        return s.matches("^(?:\\p{So}|\\p{Sk}|\\uFE0F|\\u200D|\\s)+$");
    }

    private static byte[] readFile(File file) throws Exception {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
