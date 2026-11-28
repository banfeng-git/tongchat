package com.tongchat.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 主界面：QQ 风格底部导航「消息 / 联系人 / 我的」。
 * 好友与好友申请都放在「联系人」，右上角 ＋ 加好友。
 */
public class HomeActivity extends AppCompatActivity implements Session.Listener {

    private static final int TAB_MESSAGES = 0;
    private static final int TAB_CONTACTS = 1;
    private static final int TAB_ME = 2;

    private int tab = TAB_MESSAGES;

    private RecyclerView conversationList, friendList, requestList;
    private TextView topTitle, btnAdd, connText, emptyMessages, emptyFriends, requestsBoxHeader;
    private TextView navMessages, navContacts, navMe, navMessagesBadge, navContactsBadge;
    private TextView meAvatar, meName, meUsername, meRole;
    private TextView rowAvatar, rowChangePassword, rowServer, rowLogout;
    private View connDot, messagesPane, contactsPane, mePane, requestsBox;

    private FriendAdapter friendAdapter;
    private RequestAdapter requestAdapter;
    private ConversationAdapter conversationAdapter;
    private final List<ConversationAdapter.Conv> conversations = new ArrayList<>();
    private boolean restoring = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        Session s = Session.get();
        s.init(this);
        if (s.token.isEmpty()) {
            goAuth();
            return;
        }

        bindViews();
        setupLists();
        setupNav();

        s.addListener(this);
        updateProfile();
        renderAll();
        NotificationHelper.requestPermission(this, 1002);
        if (s.loggedIn()) RelayService.start(this);
        else restoreSession();
    }

    private void bindViews() {
        topTitle = findViewById(R.id.topTitle);
        btnAdd = findViewById(R.id.btnAdd);
        connDot = findViewById(R.id.connDot);
        connText = findViewById(R.id.connText);

        messagesPane = findViewById(R.id.messagesPane);
        contactsPane = findViewById(R.id.contactsPane);
        mePane = findViewById(R.id.mePane);
        conversationList = findViewById(R.id.conversationList);
        friendList = findViewById(R.id.friendList);
        requestList = findViewById(R.id.requestList);
        emptyMessages = findViewById(R.id.emptyMessages);
        emptyFriends = findViewById(R.id.emptyFriends);
        requestsBox = findViewById(R.id.requestsBox);
        requestsBoxHeader = findViewById(R.id.requestsHeader);

        navMessages = findViewById(R.id.navMessages);
        navContacts = findViewById(R.id.navContacts);
        navMe = findViewById(R.id.navMe);
        navMessagesBadge = findViewById(R.id.navMessagesBadge);
        navContactsBadge = findViewById(R.id.navContactsBadge);

        meAvatar = findViewById(R.id.meAvatar);
        meName = findViewById(R.id.meName);
        meUsername = findViewById(R.id.meUsername);
        meRole = findViewById(R.id.meRole);
        rowAvatar = findViewById(R.id.rowAvatar);
        rowChangePassword = findViewById(R.id.rowChangePassword);
        rowServer = findViewById(R.id.rowServer);
        rowLogout = findViewById(R.id.rowLogout);
    }

    private void setupLists() {
        Session s = Session.get();

        conversationAdapter = new ConversationAdapter(conversations, conv -> {
            openChat(conv.friend);
        });
        conversationList.setLayoutManager(new LinearLayoutManager(this));
        conversationList.setAdapter(conversationAdapter);

        friendAdapter = new FriendAdapter(s.friends, new FriendAdapter.OnFriendClick() {
            @Override
            public void onFriend(Friend friend) {
                openChat(friend);
            }

            @Override
            public void onFriendLong(Friend friend) {
                showFriendOptions(friend);
            }
        });
        friendList.setLayoutManager(new LinearLayoutManager(this));
        friendList.setAdapter(friendAdapter);

        requestAdapter = new RequestAdapter(s.incoming, s.outgoing, new RequestAdapter.Actions() {
            @Override
            public void onAccept(FriendRequest r) {
                respond(r, "accept");
            }

            @Override
            public void onReject(FriendRequest r) {
                respond(r, "reject");
            }
        });
        requestList.setLayoutManager(new LinearLayoutManager(this));
        requestList.setAdapter(requestAdapter);
    }

    private void setupNav() {
        navMessages.setOnClickListener(v -> switchTab(TAB_MESSAGES));
        navContacts.setOnClickListener(v -> switchTab(TAB_CONTACTS));
        navMe.setOnClickListener(v -> switchTab(TAB_ME));
        btnAdd.setOnClickListener(v -> showAddFriend());
        rowChangePassword.setOnClickListener(v -> showPasswordDialog());
        rowAvatar.setOnClickListener(v -> showProfileAvatarPicker());
        rowServer.setOnClickListener(v -> showServerDialog());
        rowLogout.setOnClickListener(v -> confirmLogout());
        meAvatar.setOnClickListener(v -> showProfileAvatarPicker());
        switchTab(TAB_MESSAGES);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session s = Session.get();
        if (s.token.isEmpty()) {
            goAuth();
            return;
        }
        s.addListener(this);
        updateProfile();
        renderAll();
        if (!s.loggedIn()) {
            restoreSession();
            return;
        }
        s.ensureConnected();
        s.loadFriends();
        s.loadRequests();
        s.loadConfig();
        if (s.isConnected()) onConn(true);
    }

    /** Home 已经显示后再校验 token；校验结果只刷新资料与好友，不阻塞消息页。 */
    private void restoreSession() {
        if (restoring || isFinishing()) return;
        restoring = true;
        Api.me(this, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                restoring = false;
                JSONObject u = data.optJSONObject("user");
                if (u == null) {
                    goAuth();
                    return;
                }
                Session s = Session.get();
                s.applyServerProfile(User.from(u), data.optJSONArray("friends"));
                if (!s.hasRelay()) RelayService.start(HomeActivity.this);
                updateProfile();
                renderAll();
                s.ensureConnected();
                s.loadRequests();
                s.loadConfig();
            }

            @Override
            public void fail(String message, int status) {
                restoring = false;
                if (status == 401) {
                    Prefs.setToken(HomeActivity.this, "");
                    Session.get().token = "";
                    goAuth();
                    return;
                }
                if (!isFinishing()) {
                    Ui.toast(HomeActivity.this, "网络较慢，正在重新连接");
                    getWindow().getDecorView().postDelayed(HomeActivity.this::restoreSession, 5000);
                }
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        Session.get().persistNow();
        Session.get().removeListener(this);
    }

    private void goAuth() {
        startActivity(new Intent(this, AuthActivity.class));
        finish();
    }

    /* ------------------------------ 导航 ------------------------------ */

    private void switchTab(int which) {
        tab = which;
        messagesPane.setVisibility(which == TAB_MESSAGES ? View.VISIBLE : View.GONE);
        contactsPane.setVisibility(which == TAB_CONTACTS ? View.VISIBLE : View.GONE);
        mePane.setVisibility(which == TAB_ME ? View.VISIBLE : View.GONE);

        topTitle.setText(which == TAB_MESSAGES ? R.string.tab_messages
                : which == TAB_CONTACTS ? R.string.tab_contacts : R.string.tab_me);
        btnAdd.setVisibility(which == TAB_ME ? View.GONE : View.VISIBLE);

        int active = getColor(R.color.accent2);
        int idle = getColor(R.color.text_dim);
        navMessages.setTextColor(which == TAB_MESSAGES ? active : idle);
        navContacts.setTextColor(which == TAB_CONTACTS ? active : idle);
        navMe.setTextColor(which == TAB_ME ? active : idle);

        if (which == TAB_MESSAGES) renderConversations();
        if (which == TAB_CONTACTS) renderContacts();
        if (which == TAB_ME) updateProfile();
    }

    /* ------------------------------ 渲染 ------------------------------ */

    private void renderAll() {
        renderConversations();
        renderContacts();
        updateProfile();
    }

    private void renderConversations() {
        Session s = Session.get();
        conversations.clear();
        for (Friend f : s.friends) {
            List<Msg> list = s.messages.get(f.id);
            if (list == null || list.isEmpty()) continue;
            Msg last = list.get(list.size() - 1);
            conversations.add(new ConversationAdapter.Conv(f, last,
                    s.unread.getOrDefault(f.id, 0)));
        }
        Collections.sort(conversations, (a, b) -> Long.compare(b.last.ts, a.last.ts));
        conversationAdapter.notifyDataSetChanged();
        emptyMessages.setVisibility(conversations.isEmpty() ? View.VISIBLE : View.GONE);
        updateNavBadges();
    }

    private void updateNavBadges() {
        Session s = Session.get();
        int unread = 0;
        for (Integer value : s.unread.values()) if (value != null) unread += value;
        if (unread > 0) {
            navMessagesBadge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            navMessagesBadge.setVisibility(View.VISIBLE);
        } else {
            navMessagesBadge.setVisibility(View.GONE);
        }
        int pending = s.incoming.size();
        if (pending > 0) {
            navContactsBadge.setText(pending > 99 ? "99+" : String.valueOf(pending));
            navContactsBadge.setVisibility(View.VISIBLE);
        } else {
            navContactsBadge.setVisibility(View.GONE);
        }
    }

    private void renderContacts() {
        Session s = Session.get();
        friendAdapter.notifyDataSetChanged();
        requestAdapter.notifyDataSetChanged();

        int totalRequests = s.incoming.size() + s.outgoing.size();
        requestsBox.setVisibility(totalRequests > 0 ? View.VISIBLE : View.GONE);
        if (totalRequests > 0) {
            requestsBoxHeader.setText("好友申请（待处理 " + s.incoming.size() + "）");
        }
        emptyFriends.setVisibility(s.friends.isEmpty() ? View.VISIBLE : View.GONE);
        updateNavBadges();
    }

    private void showProfileAvatarPicker() {
        User me = Session.get().me;
        if (me == null) return;
        Ui.showAvatarPicker(this, me.avatar, value -> Api.updateProfile(this, me.displayName, value, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                JSONObject u = data.optJSONObject("user");
                if (u != null) {
                    me.avatar = u.optString("avatar", value);
                    me.displayName = u.optString("displayName", me.displayName);
                } else {
                    me.avatar = value;
                }
                Ui.setAvatar(meAvatar, me.avatar);
                Session.get().notifyProfile();
                Session.get().loadFriends();
                Ui.toast(HomeActivity.this, "头像已更新");
            }

            @Override
            public void fail(String message, int status) {
                Ui.toast(HomeActivity.this, message);
            }
        }));
    }

    private void updateProfile() {
        Session s = Session.get();
        User me = s.me;
        if (me == null) return;
        meName.setText(me.label());
        Ui.setAvatar(meAvatar, me.avatar);
        meUsername.setText("@" + me.username + " · ID " + (me.publicId == null || me.publicId.isEmpty() ? "-" : me.publicId));
        meRole.setText("admin".equals(me.role) ? "管理员" : "普通用户");
        rowServer.setText("服务器设置\n" + Prefs.baseUrl(this));
    }

    /* ------------------------------ Session 回调 ------------------------------ */

    @Override
    public void onFriends() {
        renderAll();
    }

    @Override
    public void onRequests() {
        renderContacts();
    }

    @Override
    public void onPresence() {
        friendAdapter.notifyDataSetChanged();
        conversationAdapter.notifyDataSetChanged();
    }

    @Override
    public void onMessages(String friendId) {
        renderConversations();
        if (tab == TAB_CONTACTS) renderContacts();
    }

    @Override
    public void onConn(boolean up) {
        connDot.setBackgroundResource(up ? R.drawable.dot_on : R.drawable.dot_off);
        connText.setText(up ? R.string.connected : R.string.disconnected);
        connText.setTextColor(getColor(up ? R.color.text_dim : R.color.text_faint));
    }

    @Override
    public void onToast(String text) {
        Ui.toast(this, text);
    }

    @Override
    public void onProfile() {
        updateProfile();
    }

    /* ------------------------------ 设置 ------------------------------ */

    private void showPasswordDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_password, null);
        dialog.setContentView(view);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(R.drawable.bg_dialog);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.9f);
            window.setAttributes(lp);
        }

        EditText oldInput = view.findViewById(R.id.oldPassword);
        EditText newInput = view.findViewById(R.id.newPassword);
        EditText confirmInput = view.findViewById(R.id.confirmPassword);
        TextView error = view.findViewById(R.id.passwordError);
        TextView save = view.findViewById(R.id.btnSave);
        TextView cancel = view.findViewById(R.id.btnCancel);

        save.setOnClickListener(v -> {
            String oldPwd = oldInput.getText().toString();
            String newPwd = newInput.getText().toString();
            String confirm = confirmInput.getText().toString();
            if (oldPwd.length() < 1) {
                error.setText("请输入原密码");
                return;
            }
            if (newPwd.length() < 6) {
                error.setText("新密码至少 6 位");
                return;
            }
            if (!newPwd.equals(confirm)) {
                error.setText(R.string.password_mismatch);
                return;
            }
            save.setEnabled(false);
            error.setText("");
            Api.changePassword(this, oldPwd, newPwd, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    save.setEnabled(true);
                    Ui.toast(HomeActivity.this, getString(R.string.password_changed));
                    dialog.dismiss();
                }

                @Override
                public void fail(String message, int status) {
                    save.setEnabled(true);
                    error.setText(message);
                }
            });
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void showServerDialog() {
        EditText input = new EditText(this);
        input.setText(Prefs.baseUrl(this));
        input.setSingleLine(true);
        input.setTextSize(13);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = Ui.dp(this, 18);
        box.setPadding(pad, Ui.dp(this, 6), pad, 0);
        box.addView(input, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.server_label)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    Prefs.setBaseUrl(this, input.getText().toString());
                    Session s = Session.get();
                    s.relayUrl = "";
                    s.loadConfig();
                    s.reconnect();
                    updateProfile();
                    Ui.toast(this, getString(R.string.server_saved));
                })
                .show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.logout)
                .setMessage("退出后本次会话的聊天记录会从内存清空。")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.logout, (d, w) -> {
                    Session.get().signOut();
                    RelayService.stop(HomeActivity.this);
                    goAuth();
                })
                .show();
    }

    /* ------------------------------ 好友操作 ------------------------------ */

    private void showFriendOptions(Friend friend) {
        new AlertDialog.Builder(this)
                .setTitle(friend.label())
                .setItems(new String[]{getString(R.string.send_message), "设置备注", getString(R.string.delete_friend_menu)},
                        (d, which) -> {
                            if (which == 0) openChat(friend);
                            else if (which == 1) showRemarkDialog(friend);
                            else confirmRemove(friend);
                        })
                .show();
    }

    private void showRemarkDialog(Friend friend) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("备注名（最多 24 字，留空恢复昵称）");
        input.setText(friend.remark == null ? "" : friend.remark);
        input.setSelection(input.getText().length());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), 0);
        box.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("设置备注 · " + friend.realLabel())
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String remark = input.getText().toString().trim();
            Api.setFriendRemark(this, friend.id, remark, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    friend.remark = data.optString("remark", remark);
                    dialog.dismiss();
                    friendAdapter.notifyDataSetChanged();
                    conversationAdapter.notifyDataSetChanged();
                    renderAll();
                    Ui.toast(HomeActivity.this, friend.remark.isEmpty() ? "已清除备注" : "备注已保存");
                }

                @Override
                public void fail(String message, int status) {
                    Ui.toast(HomeActivity.this, message);
                }
            });
        }));
        dialog.show();
    }

    private void confirmRemove(Friend friend) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_friend)
                .setMessage(getString(R.string.confirm_delete_friend) + "\n" + friend.label())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_friend, (d, w) -> Api.removeFriend(this, friend.id, new Api.Cb() {
                    @Override
                    public void ok(JSONObject data) {
                        Session s = Session.get();
                        s.messages.remove(friend.id);
                        s.unread.remove(friend.id);
                        s.loadFriends();
                        s.loadRequests();
                        Ui.toast(HomeActivity.this, "已删除好友");
                    }

                    @Override
                    public void fail(String message, int status) {
                        Ui.toast(HomeActivity.this, message);
                    }
                }))
                .show();
    }

    private void respond(FriendRequest r, String action) {
        Api.respond(this, r.id, action, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                Ui.toast(HomeActivity.this, "accept".equals(action) ? "已添加为好友" : "已拒绝");
                Session s = Session.get();
                s.loadFriends();
                s.loadRequests();
            }

            @Override
            public void fail(String message, int status) {
                Ui.toast(HomeActivity.this, message);
            }
        });
    }

    private void showAddFriend() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_add_friend, null);
        dialog.setContentView(view);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.94f);
            window.setAttributes(lp);
        }

        EditText searchInput = view.findViewById(R.id.searchInput);
        TextView btnSearch = view.findViewById(R.id.btnSearch);
        TextView hint = view.findViewById(R.id.emptyHint);
        RecyclerView results = view.findViewById(R.id.results);
        List<SearchAdapter.Item> items = new ArrayList<>();
        SearchAdapter adapter = new SearchAdapter(items, (item, button) -> {
            Api.sendRequest(this, item.username, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    item.requestSent = true;
                    if (results.getAdapter() != null) results.getAdapter().notifyDataSetChanged();
                    if (data.optBoolean("autoAccepted", false)) {
                        Ui.toast(HomeActivity.this, "对方也申请过，已直接成为好友");
                        Session.get().loadFriends();
                    } else {
                        Ui.toast(HomeActivity.this, "已发送好友申请");
                    }
                    Session.get().loadRequests();
                }

                @Override
                public void fail(String message, int status) {
                    Ui.toast(HomeActivity.this, message);
                }
            });
        });
        results.setLayoutManager(new LinearLayoutManager(this));
        results.setAdapter(adapter);

        Runnable doSearch = () -> {
            String q = searchInput.getText().toString().trim();
            hint.setText("搜索中…");
            hint.setVisibility(View.VISIBLE);
            Api.search(this, q, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    items.clear();
                    JSONArray arr = data.optJSONArray("results");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            SearchAdapter.Item item = new SearchAdapter.Item();
                            item.id = o.optString("id", "");
                            item.publicId = o.optString("publicId", "");
                            item.username = o.optString("username", "");
                            item.displayName = o.optString("displayName", "");
                            item.avatar = o.optString("avatar", "🙂");
                            item.isFriend = o.optBoolean("isFriend", false);
                            item.requestSent = o.optBoolean("requestSent", false);
                            items.add(item);
                        }
                    }
                    adapter.notifyDataSetChanged();
                    hint.setText(items.isEmpty() ? "没有找到匹配的用户" : "");
                    hint.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                }

                @Override
                public void fail(String message, int status) {
                    hint.setText(message);
                    hint.setVisibility(View.VISIBLE);
                }
            });
        };

        btnSearch.setOnClickListener(v -> doSearch.run());
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch.run();
                return true;
            }
            return false;
        });

        dialog.show();
    }

    private void openChat(Friend friend) {
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra("friendId", friend.id);
        startActivity(intent);
    }
}
