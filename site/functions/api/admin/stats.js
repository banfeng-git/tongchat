import { json } from "../../_lib/http.js";
import { requireAdmin, callRelay } from "../../_lib/api.js";

async function countKeys(env, prefix) {
  let cursor;
  let count = 0;
  do {
    const res = await env.KV.list({ prefix, cursor, limit: 1000 });
    count += (res.keys || []).length;
    cursor = res.list_complete ? null : res.cursor;
  } while (cursor);
  return count;
}

export async function onRequestGet({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const counts = await env.DB.prepare(
    `SELECT
        (SELECT COUNT(*) FROM users) AS users,
        (SELECT COUNT(*) FROM users WHERE status = 'active') AS active_users,
        (SELECT COUNT(*) FROM users WHERE status = 'banned') AS banned_users,
        (SELECT COUNT(*) FROM users WHERE role = 'admin') AS admins,
        (SELECT COUNT(*) FROM friends) AS friends,
        (SELECT COUNT(*) FROM friend_requests WHERE status = 'pending') AS pending_requests,
        (SELECT COUNT(*) FROM friend_requests) AS total_requests`
  ).first();

  const [sessions, rateLimits, relay] = await Promise.all([
    countKeys(env, "sess:"),
    countKeys(env, "rl:"),
    callRelay(env, "/stats", { method: "GET" }),
  ]);

  return json({
    database: {
      users: Number(counts.users || 0),
      activeUsers: Number(counts.active_users || 0),
      bannedUsers: Number(counts.banned_users || 0),
      admins: Number(counts.admins || 0),
      friends: Number(counts.friends || 0),
      pendingRequests: Number(counts.pending_requests || 0),
      totalRequests: Number(counts.total_requests || 0),
    },
    kv: { sessions, rateLimitKeys: rateLimits },
    relay: relay && relay.error ? null : relay,
    storage: {
      chatMessages: "在线仅转发；离线临时暂存，补发后删除",
      userRecords: "D1",
      sessions: "KV",
    },
    now: Date.now(),
  });
}
