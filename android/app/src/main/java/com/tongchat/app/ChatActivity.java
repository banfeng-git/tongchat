package com.tongchat.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.provider.MediaStore;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity implements Session.Listener {

    private static final String[] EMOJI_RECENT = {
            "😀", "😄", "😂", "🥰", "😎", "🤔", "🥺", "😭",
            "😡", "👍", "❤️", "🔥", "🎉", "🌹"
    };

    private static final String[] EMOJI_SUPER = {
            "😭", "😤", "🥺", "🤯", "😱", "🥳", "🤩", "😴",
            "🤗", "😏", "😒", "😮‍💨", "🫠", "🫥", "😵‍💫", "🥹",
            "😮", "😯", "😲", "😳", "🤭", "🫢", "🤫", "🫡"
    };

    private static final String[] EMOJI_SMILEYS = {
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣",
            "😊", "😇", "🙂", "🙃", "😉", "😍", "🥰", "😘",
            "😗", "😙", "😚", "😋", "😛", "😜", "🤪", "😝",
            "🤗", "🤭", "🤫", "🤔", "🫡", "😐", "😑", "😶",
            "🙄", "😏", "😴", "😪", "😌", "😔", "😞", "😟",
            "😕", "🙁", "😣", "😖", "😫", "😩", "🥺", "😢",
            "😭", "😤", "😠", "😡", "🤬", "🤯", "😳", "🥵",
            "🥶", "😱", "😨", "😰", "😥", "😓", "🤝", "👍",
            "👎", "👏", "🙏", "💪", "✌️", "🤞", "👌", "🤙"
    };

    private String friendId = "";
    private String groupId = "";
    private Friend friend;
    private Group group;

    private RecyclerView messagesView;
    private EditText input;
    private TextView btnSend, chatAvatar, chatName, chatPresence, typingHint;
    private ImageView btnEmoji, btnMic, btnPlus;
    private LinearLayout toolsPanel, emojiPanel, emojiTabs, emojiContent, composerBar;
    private TextView voiceHold;
    private MessageAdapter adapter;
    private boolean voiceMode = false;
    private boolean holdCancelled = false;
    private final java.util.List<String> recentEmojis = new java.util.ArrayList<>();
    private int emojiTab = 0;

    private ActivityResultLauncher<String> imagePicker;
    private ActivityResultLauncher<String> videoPicker;
    private ActivityResultLauncher<String> filePicker;
    private ActivityResultLauncher<Uri> cameraLauncher;
    private ActivityResultLauncher<Intent> videoCaptureLauncher;
    private Uri pendingCameraUri;
    private File pendingCameraFile;

    private MediaRecorder recorder;
    private File recordFile;
    private long recordStart = 0;
    private boolean recording = false;

    private boolean typingSent = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable stopTyping = () -> {
        Session.get().sendTyping(friendId, false);
        typingSent = false;
    };
    private final Runnable hideTyping = () -> typingHint.setVisibility(View.GONE);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        groupId = getIntent().getStringExtra("groupId");
        if (groupId == null) groupId = "";
        friendId = getIntent().getStringExtra("friendId");
        if (friendId == null) friendId = "";
        Session s = Session.get();
        s.init(this);
        // 群消息通知只带 friendId（会话 key 就是群 id），这里自动识别成群聊
        if (groupId.isEmpty() && s.group(friendId) != null) groupId = friendId;
        if (!groupId.isEmpty() && s.group(groupId) == null) {
            // 冷启动点群通知时本地群列表可能还没拉取，先补拉一次再重开
            Api.groupInfo(this, groupId, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    JSONObject go = data.optJSONObject("group");
                    if (go == null) {
                        Ui.toast(ChatActivity.this, "群聊不存在或已解散");
                        finish();
                        return;
                    }
                    Group g = Group.from(go);
                    JSONArray members = go.optJSONArray("members");
                    if (members != null) g.memberCount = members.length();
                    if (Session.get().group(g.id) == null) Session.get().groups.add(g);
                    recreate();
                }

                @Override
                public void fail(String message, int status) {
                    Ui.toast(ChatActivity.this, message);
                    finish();
                }
            });
            return;
        }
        if (!groupId.isEmpty()) {
            group = s.group(groupId);
            if (group == null) {
                Ui.toast(this, "群聊不存在或已解散");
                finish();
                return;
            }
            friendId = groupId; // 群聊复用同一个会话 key
        } else {
            friend = s.friend(friendId);
            if (friend == null) {
                Ui.toast(this, "好友不存在或已删除");
                finish();
                return;
            }
        }

        messagesView = findViewById(R.id.messages);
        input = findViewById(R.id.input);
        btnSend = findViewById(R.id.btnSend);
        btnEmoji = findViewById(R.id.btnEmoji);
        btnMic = findViewById(R.id.btnMic);
        btnPlus = findViewById(R.id.btnPlus);
        chatAvatar = findViewById(R.id.chatAvatar);
        chatName = findViewById(R.id.chatName);
        chatPresence = findViewById(R.id.chatPresence);
        typingHint = findViewById(R.id.typingHint);
        toolsPanel = findViewById(R.id.toolsPanel);
        emojiPanel = findViewById(R.id.emojiPanel);
        emojiTabs = findViewById(R.id.emojiTabs);
        emojiContent = findViewById(R.id.emojiContent);
        composerBar = findViewById(R.id.composerBar);
        voiceHold = findViewById(R.id.voiceHold);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        findViewById(R.id.btnChatMenu).setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            if (group != null) {
                popup.getMenu().add(1, 2, 0, "群成员（" + group.memberCount + "）");
                popup.getMenu().add(1, 1, 1, "刷新群聊");
                popup.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) {
                        Session.get().loadGroups();
                        Ui.toast(this, "已刷新群聊");
                    } else {
                        showGroupMembers();
                    }
                    return true;
                });
            } else {
                popup.getMenu().add(1, 3, 0, "设置备注");
                popup.getMenu().add(1, 1, 1, R.string.delete_friend_menu);
                popup.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 3) showRemarkDialog();
                    else confirmRemoveFriend();
                    return true;
                });
            }
            popup.show();
        });

        if (group != null) {
            chatAvatar.setText("👥");
            chatName.setText(group.label());
            chatPresence.setText(group.memberCount + " 人群聊");
        } else {
            Ui.setAvatar(chatAvatar, friend.avatar);
            chatName.setText(friend.label());
        }

        adapter = new MessageAdapter(this, s.messagesOf(friendId));
        adapter.setActionListener(this::showMessageActions);
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        messagesView.setLayoutManager(lm);
        messagesView.setAdapter(adapter);

        buildToolsPanel();
        buildEmojiPanel();

        btnEmoji.setOnClickListener(v -> toggleEmojiPanel());

        btnPlus.setOnClickListener(v -> toggleToolsPanel());

        btnSend.setOnClickListener(v -> sendText());

        btnMic.setOnClickListener(v -> {
            if (voiceMode) {
                setVoiceMode(false);
                showKeyboard();
            } else {
                setVoiceMode(true);
            }
        });

        voiceHold.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    holdCancelled = false;
                    v.setPressed(true);
                    startRecording();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (recording && event.getY() < -Ui.dp(this, 36)) {
                        holdCancelled = true;
                        voiceHold.setText("松开 取消");
                    } else if (!holdCancelled) {
                        voiceHold.setText("松开 发送");
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    if (holdCancelled) cancelRecording(); else stopRecording();
                    voiceHold.setText(getString(R.string.hold_to_talk));
                    holdCancelled = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    cancelRecording();
                    voiceHold.setText(getString(R.string.hold_to_talk));
                    holdCancelled = false;
                    return true;
                default:
                    return false;
            }
        });

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable editable) {
                boolean hasText = editable.length() > 0;
                btnSend.setVisibility(hasText ? View.VISIBLE : View.GONE);
                btnPlus.setVisibility(hasText ? View.GONE : View.VISIBLE);
                if (!typingSent && editable.length() > 0) {
                    Session.get().sendTyping(friendId, true);
                    typingSent = true;
                }
                handler.removeCallbacks(stopTyping);
                handler.postDelayed(stopTyping, 2500);
            }
        });

        imagePicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) sendMedia(uri, "image");
        });
        videoPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) sendMedia(uri, "video");
        });
        filePicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) sendMedia(uri, "file");
        });
        cameraLauncher = registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
            if (success && pendingCameraUri != null) {
                sendMedia(pendingCameraUri, "image");
            } else if (pendingCameraFile != null) {
                pendingCameraFile.delete();
            }
            pendingCameraUri = null;
            pendingCameraFile = null;
        });
        videoCaptureLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                Uri uri = result.getData().getData();
                if (uri != null) sendMedia(uri, "video");
            }
        });

        s.addListener(this);
        updatePresence();
        scrollToEnd(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.get().activeChatId = friendId;
        Session.get().markRead(friendId);
        Session.get().addListener(this);
        adapter.notifyDataSetChanged();
        scrollToEnd(false);
        updatePresence();
    }

    @Override
    public void onBackPressed() {
        if (toolsPanel.getVisibility() == View.VISIBLE || emojiPanel.getVisibility() == View.VISIBLE) {
            hidePanels();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(hideTyping);
        if (typingSent) {
            Session.get().sendTyping(friendId, false);
            typingSent = false;
        }
        Session.get().activeChatId = "";
        Session.get().persistNow();
        Session.get().removeListener(this);
        if (recording) cancelRecording();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (adapter != null) adapter.releasePlayer();
    }

    /* ------------------------------ 发送 ------------------------------ */

    private void showMessageActions(Msg m) {
        if (m == null) return;
        List<String> labels = new ArrayList<>();
        labels.add("转发");
        if ("text".equals(m.kind) || "emoji".equals(m.kind)) labels.add("复制文字");
        if ("image".equals(m.kind) || "video".equals(m.kind) || "file".equals(m.kind)) labels.add("保存到下载");
        String[] items = labels.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("消息操作").setItems(items, (d, which) -> {
            String pick = items[which];
            if ("转发".equals(pick)) showForwardPicker(m);
            else if ("复制文字".equals(pick)) {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("通聊", m.text));
                Ui.toast(this, "已复制");
            } else if ("保存到下载".equals(pick)) saveMessage(m);
        }).setNegativeButton("取消", null).show();
    }

    private void showForwardPicker(Msg m) {
        Session s = Session.get();
        List<String> names = new ArrayList<>();
        List<String> targets = new ArrayList<>();
        List<Boolean> isGroup = new ArrayList<>();
        for (Friend f : s.friends) {
            names.add("好友 · " + f.label());
            targets.add(f.id);
            isGroup.add(false);
        }
        for (Group g : s.groups) {
            names.add("群聊 · " + g.label());
            targets.add(g.id);
            isGroup.add(true);
        }
        if (names.isEmpty()) {
            Ui.toast(this, "没有可转发的联系人");
            return;
        }
        String[] items = names.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("转发到").setItems(items, (d, which) -> {
            forwardMessage(m, targets.get(which), isGroup.get(which));
        }).setNegativeButton("取消", null).show();
    }

    private void forwardMessage(Msg m, String target, boolean group) {
        if ("text".equals(m.kind) || "emoji".equals(m.kind)) {
            Session.get().sendText(target, m.text);
            Ui.toast(this, "已转发");
            return;
        }
        try {
            byte[] data = m.data;
            if (data == null && m.file != null && m.file.exists()) {
                java.io.FileInputStream in = new java.io.FileInputStream(m.file);
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                data = out.toByteArray();
            }
            if (data == null) {
                Ui.toast(this, "原文件已失效");
                return;
            }
            Session.get().sendBytes(target, m.kind, m.name, m.mime, data, m.duration);
            Ui.toast(this, "已转发");
        } catch (Exception e) {
            Ui.toast(this, "转发失败");
        }
    }

    private void saveMessage(Msg m) {
        try {
            java.io.File file = m.file;
            if (file == null && m.data != null) file = MediaUtils.writeCache(this, m.id, m.name, m.mime, m.data);
            if (file == null || !file.exists()) {
                Ui.toast(this, "原文件已失效");
                return;
            }
            String name = m.name == null || m.name.trim().isEmpty() ? "tongchat_" + m.ts : m.name;
            boolean ok = MediaUtils.saveToDownloads(this, file, name, m.mime);
            Ui.toast(this, ok ? "已保存到下载目录" : "保存失败，请检查存储权限");
        } catch (Exception e) {
            Ui.toast(this, "保存失败");
        }
    }

    private void sendText() {
        String text = input.getText().toString();
        if (text.trim().isEmpty()) return;
        if (Session.get().sendText(friendId, text)) {
            input.setText("");
            handler.removeCallbacks(stopTyping);
            if (typingSent) {
                Session.get().sendTyping(friendId, false);
                typingSent = false;
            }
            hidePanels();
            scrollToEnd(true);
        }
    }

    private void sendMedia(Uri uri, String kind) {
        final long size;
        final String name;
        final String mime;
        try {
            size = MediaUtils.readSize(this, uri);
            name = MediaUtils.readName(this, uri, kind);
            mime = MediaUtils.mime(this, uri);
        } catch (Exception e) {
            Ui.toast(this, "读取文件失败：" + e.getMessage());
            return;
        }
        if (size > Session.get().maxFileBytes) {
            Ui.toast(this, "文件过大，单次最多 " + Ui.size(Session.get().maxFileBytes));
            return;
        }
        if ("image".equals(kind) && !mime.startsWith("image/")) {
            Ui.toast(this, "请选择图片文件");
            return;
        }
        if ("video".equals(kind) && !mime.startsWith("video/")) {
            Ui.toast(this, "请选择视频文件");
            return;
        }

        final Uri selected = uri;
        new Thread(() -> {
            try {
                byte[] bytes = MediaUtils.readBytes(ChatActivity.this, selected);
                final int duration = "video".equals(kind) ? videoDuration(selected) : 0;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    Session.get().sendBytes(friendId, kind, name, mime, bytes, duration);
                    scrollToEnd(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(ChatActivity.this, "读取文件失败：" + e.getMessage()));
            }
        }, "read-media").start();
    }

    private int videoDuration(Uri uri) {
        try {
            android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
            mmr.setDataSource(this, uri);
            String ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            mmr.release();
            return ms == null ? 0 : (int) (Long.parseLong(ms) / 1000);
        } catch (Exception e) {
            return 0;
        }
    }

    /* ------------------------------ 录音 ------------------------------ */

    private void startRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1001);
            return;
        }
        try {
            File dir = new File(getCacheDir(), "rec");
            if (!dir.exists()) dir.mkdirs();
            recordFile = new File(dir, "v" + System.currentTimeMillis() + ".m4a");

            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setOutputFile(recordFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recordStart = SystemClock.elapsedRealtime();
            recording = true;
            voiceHold.setText("松开 发送");
        } catch (Exception e) {
            releaseRecorder();
            recording = false;
            voiceHold.setText(getString(R.string.hold_to_talk));
            Ui.toast(this, "无法开始录音：" + e.getMessage());
        }
    }

    private void stopRecording() {
        if (!recording || recorder == null) return;
        int seconds = (int) ((SystemClock.elapsedRealtime() - recordStart) / 1000);
        try {
            recorder.stop();
        } catch (RuntimeException e) {
            releaseRecorder();
            recording = false;
            if (recordFile != null && recordFile.exists()) recordFile.delete();
            Ui.toast(this, getString(R.string.too_short));
            return;
        }
        releaseRecorder();
        recording = false;
        voiceHold.setText(getString(R.string.hold_to_talk));

        if (seconds < 1 || recordFile == null || !recordFile.exists()) {
            if (recordFile != null && recordFile.exists()) recordFile.delete();
            Ui.toast(this, getString(R.string.too_short));
            return;
        }
        Session.get().sendVoice(friendId, recordFile, seconds);
        scrollToEnd(true);
    }

    private void cancelRecording() {
        try {
            if (recorder != null) recorder.stop();
        } catch (Exception ignored) {}
        releaseRecorder();
        recording = false;
        if (voiceHold != null) voiceHold.setText(getString(R.string.hold_to_talk));
        if (recordFile != null && recordFile.exists()) recordFile.delete();
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {}
            recorder = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Ui.toast(this, "麦克风已开启，再按住“按住说话”即可录音");
            } else {
                Ui.toast(this, getString(R.string.mic_denied));
            }
        }
    }

    /* ------------------------------ 选择器 / 表情 ------------------------------ */

    private void buildToolsPanel() {
        toolsPanel.removeAllViews();
        String[][] items = {
                {"照片", "ic_tool_photo"}, {"拍摄", "ic_tool_camera"},
                {"视频", "ic_tool_video"}, {"文件", "ic_tool_folder"}
        };
        for (int row = 0; row < 1; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(Ui.dp(this, 6), Ui.dp(this, 3), Ui.dp(this, 6), Ui.dp(this, 3));
            for (int col = 0; col < 4; col++) {
                int index = row * 4 + col;
                String label = items[index][0];
                int icon = getResources().getIdentifier(items[index][1], "drawable", getPackageName());
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(android.view.Gravity.CENTER);
                cell.setBackgroundResource(R.drawable.bg_tool_cell);
                cell.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
                ImageView iv = new ImageView(this);
                iv.setImageResource(icon);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
                cell.addView(iv, ilp);
                TextView tv = new TextView(this);
                tv.setText(label);
                tv.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
                tv.setTextSize(12);
                tv.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = Ui.dp(this, 7);
                cell.addView(tv, tlp);
                cell.setOnClickListener(v -> onToolClick(label));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 84), 1);
                lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
                line.addView(cell, lp);
            }
            toolsPanel.addView(line, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 90)));
        }
    }

    private void onToolClick(String label) {
        switch (label) {
            case "照片":
                hidePanels();
                imagePicker.launch("image/*");
                break;
            case "拍摄":
                hidePanels();
                showShootChooser();
                break;
            case "视频":
                hidePanels();
                videoPicker.launch("video/*");
                break;
            case "文件":
                hidePanels();
                filePicker.launch("*/*");
                break;
            default:
                break;
        }
    }

    private void showShootChooser() {
        String[] items = {"拍照片", "拍视频"};
        new AlertDialog.Builder(this).setItems(items, (d, which) -> {
            if (which == 0) takePhoto();
            else recordVideo();
        }).setNegativeButton("取消", null).show();
    }

    private void toggleToolsPanel() {
        boolean show = toolsPanel.getVisibility() != View.VISIBLE;
        hidePanels();
        if (show) {
            if (voiceMode) setVoiceMode(false);
            hideKeyboard();
            toolsPanel.setVisibility(View.VISIBLE);
            scrollToEnd(false);
        }
    }

    private void toggleEmojiPanel() {
        boolean show = emojiPanel.getVisibility() != View.VISIBLE;
        hidePanels();
        if (show) {
            if (voiceMode) setVoiceMode(false);
            hideKeyboard();
            renderEmojiTab(emojiTab);
            emojiPanel.setVisibility(View.VISIBLE);
            scrollToEnd(false);
        }
    }

    private void hidePanels() {
        toolsPanel.setVisibility(View.GONE);
        emojiPanel.setVisibility(View.GONE);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    private void showKeyboard() {
        input.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private void setVoiceMode(boolean on) {
        voiceMode = on;
        if (on) {
            hidePanels();
            hideKeyboard();
            input.setVisibility(View.GONE);
            voiceHold.setVisibility(View.VISIBLE);
            btnSend.setVisibility(View.GONE);
            btnMic.setImageResource(R.drawable.ic_keyboard);
            btnMic.setBackgroundResource(R.drawable.bg_round_line);
            btnMic.setContentDescription("切换到键盘");
            btnMic.setPadding(Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7));
        } else {
            voiceHold.setVisibility(View.GONE);
            voiceHold.setText(getString(R.string.hold_to_talk));
            input.setVisibility(View.VISIBLE);
            btnMic.setImageResource(R.drawable.ic_mic);
            btnMic.setBackground(null);
            btnMic.setContentDescription("按住说话");
            btnMic.setPadding(Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5));
            btnSend.setVisibility(input.getText().length() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void takePhoto() {
        try {
            File dir = new File(getCacheDir(), "camera");
            if (!dir.exists()) dir.mkdirs();
            File file = File.createTempFile("photo_" + System.currentTimeMillis() + "_", ".jpg", dir);
            pendingCameraFile = file;
            pendingCameraUri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", file);
            cameraLauncher.launch(pendingCameraUri);
        } catch (Exception e) {
            pendingCameraUri = null;
            pendingCameraFile = null;
            Ui.toast(this, "没有找到可用的相机应用");
        }
    }

    private void recordVideo() {
        try {
            Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0);
            videoCaptureLauncher.launch(intent);
        } catch (Exception e) {
            Ui.toast(this, "没有找到可用的相机应用");
        }
    }

    private void buildEmojiPanel() {
        if (recentEmojis.isEmpty()) {
            for (String e : EMOJI_RECENT) recentEmojis.add(e);
        }
        emojiTabs.removeAllViews();
        String[] tabs = {"最近使用", "超级表情", "小黄脸"};
        for (int i = 0; i < tabs.length; i++) {
            TextView tab = new TextView(this);
            tab.setText(tabs[i]);
            tab.setTextSize(13);
            tab.setGravity(android.view.Gravity.CENTER);
            tab.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            final int index = i;
            tab.setOnClickListener(v -> {
                emojiTab = index;
                renderEmojiTab(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1);
            lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            emojiTabs.addView(tab, lp);
        }
        renderEmojiTab(emojiTab);
    }

    private void renderEmojiTab(int tab) {
        emojiTab = tab;
        for (int i = 0; i < emojiTabs.getChildCount(); i++) {
            TextView v = (TextView) emojiTabs.getChildAt(i);
            boolean selected = i == tab;
            v.setTextColor(ContextCompat.getColor(this, selected ? R.color.accent : R.color.text_dim));
            v.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            v.setBackgroundResource(selected ? R.drawable.bg_emoji_tab_active : 0);
        }
        emojiContent.removeAllViews();
        String[] list = tab == 0 ? recentEmojis.toArray(new String[0])
                : tab == 1 ? EMOJI_SUPER : EMOJI_SMILEYS;
        TextView section = new TextView(this);
        section.setText(tab == 0 ? "最近使用" : tab == 1 ? "超级表情" : "小黄脸表情");
        section.setTextSize(12);
        section.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
        section.setPadding(Ui.dp(this, 5), Ui.dp(this, 6), 0, Ui.dp(this, 7));
        emojiContent.addView(section);

        LinearLayout row = null;
        for (int i = 0; i < list.length; i++) {
            if (i % 7 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                emojiContent.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));
            }
            TextView cell = new TextView(this);
            cell.setText(list[i]);
            cell.setTextSize(24);
            cell.setGravity(android.view.Gravity.CENTER);
            cell.setOnClickListener(v -> insertEmoji((String) cell.getText()));
            if (row != null) row.addView(cell, new LinearLayout.LayoutParams(0, uiDp(48), 1));
        }
    }

    private void insertEmoji(String emoji) {
        if (voiceMode) setVoiceMode(false);
        int start = Math.max(0, input.getSelectionStart());
        input.getText().insert(start, emoji);
        recentEmojis.remove(emoji);
        recentEmojis.add(0, emoji);
        while (recentEmojis.size() > 28) recentEmojis.remove(recentEmojis.size() - 1);
        if (emojiTab == 0) renderEmojiTab(0);
    }

    private int uiDp(int value) {
        return Ui.dp(this, value);
    }

    /* ------------------------------ 状态 ------------------------------ */

    private void updatePresence() {
        Session s = Session.get();
        if (group != null) {
            chatPresence.setText(group.memberCount + " 人群聊");
            chatPresence.setTextColor(ContextCompat.getColor(this, R.color.text_dim));
            return;
        }
        boolean online = s.online.contains(friendId);
        if (!s.isConnected()) {
            chatPresence.setText(R.string.disconnected);
            chatPresence.setTextColor(ContextCompat.getColor(this, R.color.text_faint));
        } else {
            String base = getString(online ? R.string.online : R.string.offline);
            String id = friend == null || friend.publicId == null || friend.publicId.isEmpty() ? "-" : friend.publicId;
            chatPresence.setText(base + " · ID " + id);
            chatPresence.setTextColor(ContextCompat.getColor(this, online ? R.color.accent2 : R.color.text_dim));
        }
    }

    private void scrollToEnd(boolean smooth) {
        messagesView.post(() -> {
            int count = adapter.getItemCount();
            if (count > 0) {
                if (smooth) messagesView.smoothScrollToPosition(count - 1);
                else messagesView.scrollToPosition(count - 1);
            }
        });
    }

    /* ------------------------------ Session 回调 ------------------------------ */

    @Override
    public void onMessages(String id) {
        if (!id.equals(friendId)) return;
        adapter.notifyDataSetChanged();
        scrollToEnd(true);
    }

    @Override
    public void onProgress(String id, String cid) {
        if (!id.equals(friendId)) return;
        adapter.updateProgress(cid);
    }

    @Override
    public void onTyping(String from, boolean on) {
        if (!from.equals(friendId)) return;
        handler.removeCallbacks(hideTyping);
        if (on) {
            typingHint.setText("正在输入…");
            typingHint.setVisibility(View.VISIBLE);
            handler.postDelayed(hideTyping, 3000);
        } else {
            typingHint.setVisibility(View.GONE);
        }
    }

    @Override
    public void onPresence() {
        updatePresence();
    }

    @Override
    public void onConn(boolean up) {
        updatePresence();
    }

    @Override
    public void onToast(String text) {
        Ui.toast(this, text);
    }

    @Override
    public void onProfile() {
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    @Override
    public void onFriends() {
        if (group != null) {
            Group g = Session.get().group(groupId);
            if (g == null) {
                finish();
                return;
            }
            group = g;
            chatName.setText(g.label());
            chatPresence.setText(g.memberCount + " 人群聊");
            return;
        }
        Friend f = Session.get().friend(friendId);
        if (f == null) {
            finish();
            return;
        }
        friend = f;
        chatName.setText(f.label());
        Ui.setAvatar(chatAvatar, f.avatar);
    }

    private void showRemarkDialog() {
        if (friend == null) return;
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
            Api.setFriendRemark(this, friendId, remark, new Api.Cb() {
                @Override
                public void ok(JSONObject data) {
                    friend.remark = data.optString("remark", remark);
                    chatName.setText(friend.label());
                    dialog.dismiss();
                    Ui.toast(ChatActivity.this, friend.remark.isEmpty() ? "已清除备注" : "备注已保存");
                }

                @Override
                public void fail(String message, int status) {
                    Ui.toast(ChatActivity.this, message);
                }
            });
        }));
        dialog.show();
    }

    private void showGroupMembers() {
        Api.groupInfo(this, groupId, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                JSONObject go = data.optJSONObject("group");
                JSONArray members = go == null ? null : go.optJSONArray("members");
                if (members == null) {
                    Ui.toast(ChatActivity.this, "暂无成员信息");
                    return;
                }
                String[] names = new String[members.length()];
                for (int i = 0; i < members.length(); i++) {
                    JSONObject u = members.optJSONObject(i);
                    if (u == null) continue;
                    String n = u.optString("displayName", u.optString("username", "成员"));
                    String av = u.optString("avatar", "🙂");
                    String owner = group != null && group.ownerId != null && group.ownerId.equals(u.optString("id")) ? "（群主）" : "";
                    names[i] = Ui.avatarName(av) + "  " + n + owner;
                }
                new AlertDialog.Builder(ChatActivity.this)
                        .setTitle("群成员 · " + members.length() + " 人")
                        .setItems(names, null)
                        .setPositiveButton("关闭", null)
                        .show();
            }

            @Override
            public void fail(String message, int status) {
                Ui.toast(ChatActivity.this, message);
            }
        });
    }

    private void confirmRemoveFriend() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_friend)
                .setMessage(getString(R.string.confirm_delete_friend) + "\n" + friend.label())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_friend, (d, w) -> Api.removeFriend(this, friendId, new Api.Cb() {
                    @Override
                    public void ok(JSONObject data) {
                        Session s = Session.get();
                        s.messages.remove(friendId);
                        s.unread.remove(friendId);
                        s.loadFriends();
                        Ui.toast(ChatActivity.this, "已删除好友");
                        finish();
                    }

                    @Override
                    public void fail(String message, int status) {
                        Ui.toast(ChatActivity.this, message);
                    }
                }))
                .show();
    }
}
