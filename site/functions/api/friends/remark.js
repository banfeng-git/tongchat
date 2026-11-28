import { json, fail, readJson, safeText } from "../../_lib/http.js";
import { requireUser, areFriends } from "../../_lib/api.js";

/** 设置/取消好友备注：{ friendId, remark }，备注只对自己可见 */
export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const friendId = String(body.friendId || "").trim();
  if (!friendId) return fail("缺少好友 ID", 400, "missing_friend");
  if (!(await areFriends(env, ctx.user.id, friendId))) {
    return fail("只能给好友设置备注", 400, "not_friend");
  }

  const remark = safeText(body.remark, 24);
  if (!remark) {
    await env.DB.prepare("DELETE FROM friend_remarks WHERE owner_id = ? AND friend_id = ?")
      .bind(ctx.user.id, friendId)
      .run();
    return json({ ok: true, friendId, remark: "" });
  }

  await env.DB.prepare(
    `INSERT INTO friend_remarks (owner_id, friend_id, remark, updated_at)
     VALUES (?, ?, ?, ?)
     ON CONFLICT(owner_id, friend_id) DO UPDATE SET
       remark = excluded.remark,
       updated_at = excluded.updated_at`
  )
    .bind(ctx.user.id, friendId, remark, Date.now())
    .run();

  return json({ ok: true, friendId, remark });
}
