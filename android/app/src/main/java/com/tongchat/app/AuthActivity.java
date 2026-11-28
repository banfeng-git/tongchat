package com.tongchat.app;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class AuthActivity extends AppCompatActivity {

    private TextView tabLogin, tabRegister, submit, error;
    private EditText username, nickname, password;
    private LinearLayout nicknameBox;
    private TextView avatarPreview, btnPickAvatar;
    private String selectedAvatar = "preset:anime1";

    private boolean registerMode = false;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_auth);

        Session.get().init(this);

        tabLogin = findViewById(R.id.tabLogin);
        tabRegister = findViewById(R.id.tabRegister);
        submit = findViewById(R.id.submit);
        error = findViewById(R.id.error);
        username = findViewById(R.id.username);
        nickname = findViewById(R.id.nickname);
        password = findViewById(R.id.password);
        nicknameBox = findViewById(R.id.nicknameBox);
        avatarPreview = findViewById(R.id.avatarPreview);
        btnPickAvatar = findViewById(R.id.btnPickAvatar);
        Ui.setAvatar(avatarPreview, selectedAvatar);
        btnPickAvatar.setOnClickListener(v -> Ui.showAvatarPicker(this, selectedAvatar, value -> {
            selectedAvatar = value;
            Ui.setAvatar(avatarPreview, value);
        }));

        tabLogin.setOnClickListener(v -> setMode(false));
        tabRegister.setOnClickListener(v -> setMode(true));
        submit.setOnClickListener(v -> submit());

        if (getIntent().getBooleanExtra("registerDisabled", false)) {
            setRegisterEnabled(false);
        }
        // 先让 App 自动测速选服务器，再读取注册开关/尝试自动登录
        ServerSelector.select(this, false, base -> {
            loadRegisterSwitch();
            startAutoLogin();
        });
    }

    private boolean autoStarted = false;
    private boolean autoRetried = false;

    private void startAutoLogin() {
        String saved = Prefs.token(this);
        if (TextUtils.isEmpty(saved) || autoStarted) return;
        autoStarted = true;
        Session.get().token = saved;
        submit.setEnabled(false);
        submit.setAlpha(0.6f);
        Api.me(this, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                JSONObject u = data.optJSONObject("user");
                if (u != null) {
                    Session.get().signIn(saved, User.from(u), data.optJSONArray("friends"));
                    goHome();
                } else {
                    restore();
                }
            }

            @Override
            public void fail(String message, int status) {
                if (status == 401) {
                    Prefs.setToken(AuthActivity.this, "");
                    Session.get().token = "";
                    restore();
                    return;
                }
                // 网络错误：服务器可能已自动切换，重试一次
                if (status == 0 && !autoRetried) {
                    autoRetried = true;
                    autoStarted = false;
                    ServerSelector.select(AuthActivity.this, true, base -> startAutoLogin());
                    return;
                }
                restore();
            }
        });
    }

    private void restore() {
        submit.setEnabled(true);
        submit.setAlpha(1f);
    }

    private void setMode(boolean register) {
        if (register && !registerAllowed) {
            error.setText("管理员已关闭注册");
            return;
        }
        registerMode = register;
        nicknameBox.setVisibility(register ? View.VISIBLE : View.GONE);
        submit.setText(register ? R.string.register : R.string.login);
        tabLogin.setBackgroundResource(register ? 0 : R.drawable.bg_tab_active);
        tabRegister.setBackgroundResource(register ? R.drawable.bg_tab_active : 0);
        tabLogin.setTextColor(getColor(register ? R.color.text_dim : R.color.text));
        tabRegister.setTextColor(getColor(register ? R.color.text : R.color.text_dim));
        error.setText("");
    }

    private boolean registerAllowed = true;

    /** 从服务端读取“允许注册”开关；网络失败时保持默认可用，提交时服务端仍会拦截 */
    private void loadRegisterSwitch() {
        Api.config(this, new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                setRegisterEnabled(data.optBoolean("allowRegister", true));
            }

            @Override
            public void fail(String message, int status) {
            }
        });
    }

    private void setRegisterEnabled(boolean enabled) {
        registerAllowed = enabled;
        tabRegister.setAlpha(enabled ? 1f : 0.45f);
        tabRegister.setTextColor(getColor(enabled ? R.color.text_dim : R.color.text_faint));
        if (!enabled && registerMode) setMode(false);
        if (!enabled) error.setText("管理员已关闭注册，暂时只能登录已有账号");
    }

    private void submit() {
        if (busy) return;
        String name = username.getText().toString().trim().toLowerCase();
        String pass = password.getText().toString();
        String nick = nickname.getText().toString().trim();

        if (name.isEmpty() || pass.isEmpty()) {
            error.setText("请填写账号和密码");
            return;
        }
        if (registerMode && pass.length() < 6) {
            error.setText("密码至少 6 位");
            return;
        }

        error.setText("");
        setBusy(true);

        Api.Cb cb = new Api.Cb() {
            @Override
            public void ok(JSONObject data) {
                setBusy(false);
                String token = data.optString("token", "");
                JSONObject u = data.optJSONObject("user");
                if (token.isEmpty() || u == null) {
                    error.setText("服务器返回数据异常");
                    return;
                }
                Session.get().signIn(token, User.from(u), data.optJSONArray("friends"));
                Session.get().loadConfig();
                goHome();
            }

            @Override
            public void fail(String message, int status) {
                setBusy(false);
                error.setText(message);
            }
        };

        if (registerMode) {
            Api.register(this, name, pass, nick.isEmpty() ? name : nick, selectedAvatar, cb);
        } else {
            Api.login(this, name, pass, cb);
        }
    }

    private void setBusy(boolean value) {
        busy = value;
        submit.setEnabled(!value);
        submit.setAlpha(value ? 0.6f : 1f);
        submit.setText(value ? "请稍候…" : getString(registerMode ? R.string.register : R.string.login));
    }

    private void goHome() {
        startActivity(new Intent(this, HomeActivity.class));
        finish();
    }
}
