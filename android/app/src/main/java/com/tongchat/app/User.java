package com.tongchat.app;

import org.json.JSONObject;

public class User {
    public String id = "";
    public String publicId = "";
    public String username = "";
    public String displayName = "";
    public String avatar = "🙂";
    public String role = "user";
    public String status = "active";

    public static User from(JSONObject o) {
        User u = new User();
        u.id = o.optString("id", "");
        u.publicId = o.optString("publicId", "");
        u.username = o.optString("username", "");
        u.displayName = o.optString("displayName", u.username);
        u.avatar = o.optString("avatar", "🙂");
        u.role = o.optString("role", "user");
        u.status = o.optString("status", "active");
        return u;
    }

    public String label() {
        return displayName == null || displayName.isEmpty() ? username : displayName;
    }
}
