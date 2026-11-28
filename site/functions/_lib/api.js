import { bearer, fail } from "./http.js";
import { readSession } from "./session.js";

/** 返回 { token, session, user } 或 { error: Response } */
export async function requireUser(env, request) {
  const token = bearer(request);
  if (!token) return { error: fail("请先登录", 401, "unauthenticated") };

  const session = await readSession(env, token);
  if (!session) return { error: fail("登录已失效，请重新登录", 401, "session_expired") };

  let user = null;
  try {
    user = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(session.uid).first();
  } catch (_) {
    user = null;
  }
  if (!user) return { error: fail("账号不存在", 401, "user_not_found") };
  if (user.status !== "active") return { error: fail("账号已被封禁", 403, "banned") };

  return { token, session, user };
}

export async function requireAdmin(env, request) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx;
  if (ctx.user.role !== "admin") return { error: fail("需要管理员权限", 403, "forbidden") };
  return ctx;
}

export function publicUser(row) {
  if (!row) return null;
  return {
    id: row.id,
    publicId: row.public_id || "",
    username: row.username,
    displayName: row.display_name,
    avatar: row.avatar,
    role: row.role,
    status: row.status,
    createdAt: row.created_at,
    lastLoginAt: row.last_login_at,
    lastSeenAt: row.last_seen_at,
  };
}

/** 生成对外展示的 8 位数字 ID；重复时重试 */
export async function nextPublicId(env) {
  for (let i = 0; i < 16; i++) {
    const n = String(10000000 + Math.floor(Math.random() * 90000000));
    const exists = await env.DB.prepare("SELECT 1 AS ok FROM users WHERE public_id = ? LIMIT 1")
      .bind(n)
      .first();
    if (!exists) return n;
  }
  return String(Date.now()).slice(-8);
}

/** 老账号没有 public_id 时补一个 */
export async function ensurePublicId(env, user) {
  if (!user) return "";
  if (user.public_id) return user.public_id;
  const pid = await nextPublicId(env);
  try {
    await env.DB.prepare("UPDATE users SET public_id = ? WHERE id = ? AND public_id IS NULL")
      .bind(pid, user.id)
      .run();
  } catch (_) {
    return "";
  }
  user.public_id = pid;
  return pid;
}

export function pairOf(a, b) {
  return a < b ? [a, b] : [b, a];
}

export function randomIdFallback() {
  return crypto.randomUUID();
}

export async function areFriends(env, a, b) {
  const [ua, ub] = pairOf(a, b);
  const row = await env.DB.prepare(
    "SELECT 1 AS ok FROM friends WHERE user_a = ? AND user_b = ? LIMIT 1"
  )
    .bind(ua, ub)
    .first();
  return !!row;
}

export async function friendList(env, uid) {
  const { results } = await env.DB.prepare(
    `SELECT u.id, u.public_id, u.username, u.display_name, u.avatar, u.last_seen_at, u.status,
            f.created_at AS since, COALESCE(r.remark, '') AS remark
       FROM friends f
       JOIN users u ON u.id = CASE WHEN f.user_a = ? THEN f.user_b ELSE f.user_a END
       LEFT JOIN friend_remarks r ON r.owner_id = ? AND r.friend_id = u.id
      WHERE f.user_a = ? OR f.user_b = ?
      ORDER BY u.display_name COLLATE NOCASE ASC`
  )
    .bind(uid, uid, uid, uid)
    .all();
  return (results || []).map((r) => ({
    id: r.id,
    publicId: r.public_id || "",
    username: r.username,
    displayName: r.display_name,
    avatar: r.avatar,
    lastSeenAt: r.last_seen_at,
    status: r.status,
    remark: r.remark || "",
    since: r.since,
  }));
}

export async function friendIds(env, uid) {
  const { results } = await env.DB.prepare(
    "SELECT CASE WHEN user_a = ? THEN user_b ELSE user_a END AS friend_id FROM friends WHERE user_a = ? OR user_b = ?"
  )
    .bind(uid, uid, uid)
    .all();
  return (results || []).map((r) => r.friend_id);
}

/** 调 relay Worker 的管理接口（service binding，内网直连） */
export async function notifyUser(env, uid, payload) {
  if (!uid || !payload) return null;
  return callRelay(env, `/notify?uid=${encodeURIComponent(uid)}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload),
  });
}

export async function callRelay(env, path, init = {}) {
  if (!env.RELAY_SVC || !env.RELAY_ADMIN_KEY) return null;
  try {
    const res = await env.RELAY_SVC.fetch(`https://relay.internal${path}`, {
      ...init,
      headers: { "x-admin-key": env.RELAY_ADMIN_KEY, ...(init.headers || {}) },
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (_) {
    return null;
  }
}
