import { json } from "../_lib/http.js";

/** 前端启动时读取运行参数（不含任何密钥） */
export async function onRequestGet({ env }) {
  const allow = await env.KV.get("cfg:allow_register");
  return json({
    siteName: env.SITE_NAME || "通聊",
    relayUrl: env.RELAY_WS_URL || "", // 留空则走同源 /api/ws 代理
    chunkBytes: 32 * 1024,
    maxFileBytes: 64 * 1024 * 1024,
    storageMode: "relay-only",
    allowRegister: allow !== "0",
    features: ["text", "emoji", "image", "voice", "video", "file", "friends", "admin"],
  });
}
