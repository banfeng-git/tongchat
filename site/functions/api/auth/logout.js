import { json } from "../../_lib/http.js";
import { requireUser } from "../../_lib/api.js";
import { dropSession } from "../../_lib/session.js";

export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) {
    // 登录态已失效也直接当登出成功
    return json({ ok: true });
  }
  await dropSession(env, ctx.token);
  return json({ ok: true });
}
