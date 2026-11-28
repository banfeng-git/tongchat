package com.tongchat.app;

import org.json.JSONObject;

/** 一个群聊会话 */
public class Group {
    public String id = "";
    public String name = "";
    public String ownerId = "";
    public int memberCount = 0;

    public static Group from(JSONObject o) {
        Group g = new Group();
        g.id = o.optString("id", "");
        g.name = o.optString("name", "");
        g.ownerId = o.optString("ownerId", "");
        g.memberCount = o.optInt("memberCount", 0);
        return g;
    }

    public String label() {
        return name == null || name.isEmpty() ? "群聊" : name;
    }
}
