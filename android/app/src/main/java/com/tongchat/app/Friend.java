package com.tongchat.app;

import org.json.JSONObject;

public class Friend {
    public String id = "";
    public String publicId = "";
    public String username = "";
    public String displayName = "";
    public String avatar = "🙂";
    public String remark = "";
    public long lastSeenAt = 0;

    public static Friend from(JSONObject o) {
        Friend f = new Friend();
        f.id = o.optString("id", "");
        f.publicId = o.optString("publicId", "");
        f.username = o.optString("username", "");
        f.displayName = o.optString("displayName", f.username);
        f.avatar = o.optString("avatar", "🙂");
        f.remark = o.optString("remark", "");
        f.lastSeenAt = o.optLong("lastSeenAt", 0);
        return f;
    }

    public String realLabel() {
        return displayName == null || displayName.isEmpty() ? username : displayName;
    }

    public String label() {
        return remark == null || remark.trim().isEmpty() ? realLabel() : remark.trim();
    }
}
