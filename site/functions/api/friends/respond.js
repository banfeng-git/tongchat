import { json, fail, readJson } from "../../_lib/http.js";
import { requireUser, pairOf, randomIdFallback, notifyUser } from "../../_lib/api.js";

/** 同意 / 拒绝好友申请 */
export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const id = String(body.id || "");
  const action = String(body.action || "");
  if (!id || !["accept", "reject"].includes(action)) return fail("参数错误", 400, "bad_action");

  const row = await env.DB.prepare(
    "SELECT * FROM friend_requests WHERE id = ? AND to_id = ? AND status = 'pending'"
  )
    .bind(id, ctx.user.id)
    .first();
  if (!row) return fail("申请不存在或已处理", 404, "request_not_found");

  const now = Date.now();
  if (action === "reject") {
    await env.DB.prepare("UPDATE friend_requests SET status = 'rejected', updated_at = ? WHERE id = ?")
      .bind(now, id)
      .run();
    await notifyUser(env, row.from_id, {
      type: "request_rejected",
      requestId: id,
      by: { id: ctx.user.id, displayName: ctx.user.display_name, username: ctx.user.username },
    });
    return json({ ok: true, status: "rejected" });
  }

  const [ua, ub] = pairOf(row.from_id, row.to_id);
  await env.DB.batch([
    env.DB.prepare("UPDATE friend_requests SET status = 'accepted', updated_at = ? WHERE id = ?").bind(now, id),
    env.DB.prepare("INSERT OR IGNORE INTO friends (id, user_a, user_b, created_at) VALUES (?, ?, ?, ?)").bind(
      randomIdFallback(),
      ua,
      ub,
      now
    ),
  ]);

  await notifyUser(env, row.from_id, {
    type: "friend_accepted",
    requestId: id,
    friend: {
      id: ctx.user.id,
      username: ctx.user.username,
      displayName: ctx.user.display_name,
      avatar: ctx.user.avatar,
    },
  });

  return json({ ok: true, status: "accepted", friend: { id: row.from_id } });
}
