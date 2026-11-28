import { json } from "../../_lib/http.js";
import { requireUser, friendList } from "../../_lib/api.js";

/** 我的好友列表 */
export async function onRequestGet({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;
  return json({ friends: await friendList(env, ctx.user.id) });
}
