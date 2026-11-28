import { json, fail, readJson, safeText } from "../../_lib/http.js";
import { requireUser, areFriends, randomIdFallback } from "../../_lib/api.js";

/** 群列表 / 创建群聊 */
export async function onRequestGet({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const { results } = await env.DB.prepare(
    `SELECT g.id, g.name, g.owner_id, g.created_at,
            (SELECT COUNT(*) FROM group_members m2 WHERE m2.group_id = g.id) AS member_count
       FROM chat_groups g
       JOIN group_members m ON m.group_id = g.id AND m.user_id = ?
      ORDER BY g.created_at DESC`
  )
    .bind(ctx.user.id)
    .all();

  return json({
    groups: (results || []).map((g) => ({
      id: g.id,
      name: g.name,
      ownerId: g.owner_id,
      memberCount: Number(g.member_count || 0),
      createdAt: g.created_at,
    })),
  });
}

export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const name = safeText(body.name, 24);
  if (!name) return fail("请填写群名称", 400, "bad_name");

  const raw = Array.isArray(body.memberIds) ? body.memberIds : [];
  const ids = [...new Set(raw.map((v) => String(v || "").trim()).filter(Boolean))];
  if (ids.length > 20) return fail("群成员最多 20 人", 400, "too_many_members");

  for (const id of ids) {
    if (id === ctx.user.id) continue;
    if (!(await areFriends(env, ctx.user.id, id))) {
      return fail("只能邀请好友加入群聊", 400, "not_friend");
    }
    const u = await env.DB.prepare("SELECT id, status FROM users WHERE id = ?").bind(id).first();
    if (!u || u.status !== "active") return fail("有成员账号不可用", 400, "member_unavailable");
  }

  const gid = randomIdFallback();
  const now = Date.now();
  const members = [ctx.user.id, ...ids.filter((id) => id !== ctx.user.id)];
  const stmts = [
    env.DB.prepare("INSERT INTO chat_groups (id, name, owner_id, created_at) VALUES (?, ?, ?, ?)").bind(
      gid, name, ctx.user.id, now
    ),
    ...members.map((uid) =>
      env.DB.prepare("INSERT OR IGNORE INTO group_members (group_id, user_id, joined_at) VALUES (?, ?, ?)").bind(
        gid, uid, now
      )
    ),
  ];
  await env.DB.batch(stmts);

  return json({ ok: true, group: { id: gid, name, ownerId: ctx.user.id, memberCount: members.length, createdAt: now } }, 201);
}
