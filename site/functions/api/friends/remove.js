import { json, fail, readJson } from "../../_lib/http.js";
import { requireUser, pairOf, notifyUser } from "../../_lib/api.js";

/** 删除好友（双向关系一次删除） */
export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  const friendId = String(body?.friendId || "");
  if (!friendId) return fail("参数错误", 400, "missing_friend");
  if (friendId === ctx.user.id) return fail("参数错误", 400, "self");

  const [ua, ub] = pairOf(ctx.user.id, friendId);
  await env.DB.prepare("DELETE FROM friends WHERE user_a = ? AND user_b = ?").bind(ua, ub).run();
  const by = { id: ctx.user.id, username: ctx.user.username, displayName: ctx.user.display_name, avatar: ctx.user.avatar };
  await Promise.all([
    notifyUser(env, ctx.user.id, { type: "friend_removed", by }),
    notifyUser(env, friendId, { type: "friend_removed", by }),
  ]);
  return json({ ok: true });
}
