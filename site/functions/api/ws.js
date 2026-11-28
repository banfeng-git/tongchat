/**
 * 同源 WebSocket 入口：把连接代理到 relay Worker 里的 Durable Object。
 * 前端默认直连 relay Worker（RELAY_WS_URL），这个入口作为备选，避免跨域配置烦恼。
 */
export async function onRequestGet({ request, env }) {
  const url = new URL(request.url);
  const token = url.searchParams.get("token") || "";
  if (!token) return new Response("Missing token", { status: 401 });

  let session = null;
  try {
    session = await env.KV.get(`sess:${token}`, "json");
  } catch (_) {
    session = null;
  }
  if (!session || !session.uid) return new Response("Invalid session", { status: 401 });

  if (!env.RELAY) return new Response("Relay binding not configured", { status: 500 });

  const stub = env.RELAY.get(env.RELAY.idFromName("hub-prod-20261127"));
  return stub.fetch(
    new Request("https://relay.internal/ws", {
      method: "GET",
      headers: { Upgrade: "websocket", "x-uid": session.uid },
    })
  );
}
