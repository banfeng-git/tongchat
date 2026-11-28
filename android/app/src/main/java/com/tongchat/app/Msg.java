package com.tongchat.app;

import android.graphics.Bitmap;

import java.io.File;

/** 一条聊天消息；会话记录由 HistoryStore 持久化到本机文件 */
public class Msg {
    public String id = "";
    public String from = "";
    public String to = "";
    public String kind = "text"; // text | emoji | image | voice | video | file
    public String text = "";
    public String name = "";
    public String mime = "";
    public long size = 0;
    public long ts = System.currentTimeMillis();
    public int duration = 0;   // 语音秒数
    public int width = 0;
    public int height = 0;
    public int progress = 0;
    public String status = "sent"; // sending | sent | received | receiving | undelivered
    public boolean group = false;       // 群聊消息
    public String senderName = "";      // 群聊里发送者昵称
    public String senderAvatar = "🙂";

    public byte[] data;        // 图片原始字节，用于显示
    public File file;          // 语音 / 视频 / 文件的本地临时文件
    public Bitmap bitmap;      // 解码后的缩略图缓存

    public boolean mine() {
        Session s = Session.get();
        return s.me != null && s.me.id.equals(from);
    }

    /** 会话列表 / 通知栏预览 */
    public String preview() {
        if ("image".equals(kind)) return "[图片]";
        if ("voice".equals(kind)) return "[语音]";
        if ("video".equals(kind)) return "[视频]";
        if ("file".equals(kind)) return name == null || name.isEmpty() ? "[文件]" : "[文件] " + name;
        if ("emoji".equals(kind)) return text == null ? "" : text;
        return text == null ? "" : text.replace("\n", " ");
    }
}
