import { json, fail, readJson, safeText } from "../../_lib/http.js";
import { requireUser, pairOf, randomIdFallback, notifyUser } from "../../_lib/api.js";

/** 好友申请：查看待处理 & 发起申请 */
export async function onRequestGet({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const incoming = await env.DB.prepare(
    `SELECT r.id, r.message, r.created_at, u.id AS uid, u.username, u.display_name, u.avatar
       FROM friend_requests r JOIN users u ON u.id = r.from_id
      WHERE r.to_id = ? AND r.status = 'pending'
      ORDER BY r.created_at DESC`
  )
    .bind(ctx.user.id)
    .all();

  const outgoing = await env.DB.prepare(
    `SELECT r.id, r.created_at, u.id AS uid, u.username, u.display_name, u.avatar
       FROM friend_requests r JOIN users u ON u.id = r.to_id
      WHERE r.from_id = ? AND r.status = 'pending'
      ORDER BY r.created_at DESC`
  )
    .bind(ctx.user.id)
    .all();

  const map = (r) => ({
    id: r.id,
    user: { id: r.uid, username: r.username, displayName: r.display_name, avatar: r.avatar },
    message: r.message || "",
    createdAt: r.created_at,
  });

  return json({
    incoming: (incoming.results || []).map(map),
    outgoing: (outgoing.results || []).map(map),
  });
}

export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const targetName = String(body.toUsername || "").trim().toLowerCase();
  const targetId = String(body.toId || "").trim();
  if (!targetName && !targetId) return fail("请指定要添加的用户", 400, "missing_target");

  const target = targetId
    ? await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(targetId).first()
    : await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(targetName).first();

  if (!target) return fail("用户不存在", 404, "user_not_found");
  if (target.id === ctx.user.id) return fail("不能添加自己为好友", 400, "self");
  if (target.status !== "active") return fail("对方账号不可用", 400, "target_unavailable");

  const [ua, ub] = pairOf(ctx.user.id, target.id);
  const already = await env.DB.prepare("SELECT 1 AS ok FROM friends WHERE user_a = ? AND user_b = ?")
    .bind(ua, ub)
    .first();
  if (already) return fail("你们已经是好友了", 409, "already_friends");

  // 对方已经发过申请 → 直接互相通过
  const reverse = await env.DB.prepare(
    "SELECT * FROM friend_requests WHERE from_id = ? AND to_id = ? AND status = 'pending' LIMIT 1"
  )
    .bind(target.id, ctx.user.id)
    .first();
  if (reverse) {
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare("UPDATE friend_requests SET status = 'accepted', updated_at = ? WHERE id = ?").bind(now, reverse.id),
      env.DB.prepare("INSERT OR IGNORE INTO friends (id, user_a, user_b, created_at) VALUES (?, ?, ?, ?)").bind(
        randomIdFallback(),
        ua,
        ub,
        now
      ),
    ]);
    await notifyUser(env, target.id, {
      type: "friend_accepted",
      friend: {
        id: ctx.user.id,
        username: ctx.user.username,
        displayName: ctx.user.display_name,
        avatar: ctx.user.avatar,
      },
    });
    return json({ ok: true, autoAccepted: true, friend: { id: target.id } });
  }

  const pending = await env.DB.prepare(
    "SELECT id FROM friend_requests WHERE from_id = ? AND to_id = ? AND status = 'pending' LIMIT 1"
  )
    .bind(ctx.user.id, target.id)
    .first();
  if (pending) return fail("已发送过申请，等待对方处理", 409, "duplicate_request");

  const id = randomIdFallback();
  const now = Date.now();
  await env.DB.prepare(
    "INSERT INTO friend_requests (id, from_id, to_id, message, status, created_at, updated_at) VALUES (?, ?, ?, ?, 'pending', ?, ?)"
  )
    .bind(id, ctx.user.id, target.id, safeText(body.message, 60), now, now)
    .run();

  await notifyUser(env, target.id, {
    type: "friend_request",
    request: {
      id,
      message: safeText(body.message, 60),
      createdAt: now,
      user: {
        id: ctx.user.id,
        username: ctx.user.username,
        displayName: ctx.user.display_name,
        avatar: ctx.user.avatar,
      },
    },
  });

  return json({ ok: true, requestId: id }, 201);
}
