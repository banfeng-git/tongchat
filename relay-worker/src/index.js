import { RelayRoom } from "./relay-room.js";

export { RelayRoom };

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...extra },
  });
}

function adminOk(request, env) {
  const key = request.headers.get("x-admin-key") || "";
  return !!env.ADMIN_KEY && key.length === env.ADMIN_KEY.length && key === env.ADMIN_KEY;
}

function hub(env) {
  return env.RELAY.get(env.RELAY.idFromName("hub-prod-20261127"));
}

async function handleWs(request, env) {
  const url = new URL(request.url);
  const token = url.searchParams.get("token") || "";
  if (!token) return new Response("Missing token", { status: 401 });

  let session = null;
  try {
    session = await env.SESS_KV.get(`sess:${token}`, "json");
  } catch (_) {
    session = null;
  }
  if (!session || !session.uid) return new Response("Invalid session", { status: 401 });
  if (session.exp && session.exp < Date.now()) return new Response("Session expired", { status: 401 });

  const stub = hub(env);
  const upstream = new Request("https://relay.internal/ws", {
    method: "GET",
    headers: {
      Upgrade: "websocket",
      "x-uid": session.uid,
    },
  });
  return stub.fetch(upstream);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Headers": "content-type,x-admin-key",
          "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
        },
      });
    }

    if (url.pathname === "/" || url.pathname === "/health") {
      return json({ ok: true, service: "cloudchat-relay", storage: "none", ts: Date.now() });
    }

    if (url.pathname === "/ws") return handleWs(request, env);

    if (url.pathname === "/notify" && request.method === "POST") {
      if (!adminOk(request, env)) return json({ error: "unauthorized" }, 401);
      const uid = url.searchParams.get("uid") || "";
      const body = await request.text();
      const res = await hub(env).fetch(`https://relay.internal/notify?uid=${encodeURIComponent(uid)}`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body,
      });
      const data = await res.json();
      return json({ ok: true, ...data });
    }

    if (url.pathname === "/stats") {
      if (!adminOk(request, env)) return json({ error: "unauthorized" }, 401);
      const res = await hub(env).fetch("https://relay.internal/stats");
      const data = await res.json();
      return json({ ...data, storage: "memory-only" });
    }

    if (url.pathname === "/purge") {
      if (!adminOk(request, env)) return json({ error: "unauthorized" }, 401);
      const res = await hub(env).fetch("https://relay.internal/purge", { method: "POST" });
      const data = await res.json();
      return json({ ok: true, ...data });
    }

    if (url.pathname === "/kick") {
      if (!adminOk(request, env)) return json({ error: "unauthorized" }, 401);
      const uid = url.searchParams.get("uid") || "";
      const res = await hub(env).fetch(`https://relay.internal/kick?uid=${encodeURIComponent(uid)}`, {
        method: "POST",
      });
      const data = await res.json();
      return json({ ok: true, ...data });
    }

    return json({ error: "not_found" }, 404);
  },
};
