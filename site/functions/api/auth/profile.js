import { json, fail, readJson, safeText } from "../../_lib/http.js";
import { requireUser, publicUser } from "../../_lib/api.js";

const AVATARS = new Set(Array.from({ length: 8 }, (_, i) => `preset:anime${i + 1}`));

/** 修改昵称 / 头像：{ displayName, avatar } */
export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const displayName = safeText(body.displayName, 16) || ctx.user.display_name;
  if (!displayName) return fail("昵称不能为空", 400, "bad_name");

  const avatar = String(body.avatar || ctx.user.avatar || "🙂").trim().slice(0, 32);
  if (AVATARS.has(avatar)) {
    // 二次元头像库
  } else if (Array.from(avatar).length < 1 || Array.from(avatar).length > 4) {
    return fail("头像格式不支持", 400, "bad_avatar");
  }

  await env.DB.prepare("UPDATE users SET display_name = ?, avatar = ? WHERE id = ?")
    .bind(displayName, avatar, ctx.user.id)
    .run();

  ctx.user.display_name = displayName;
  ctx.user.avatar = avatar;
  return json({ ok: true, user: publicUser(ctx.user) });
}
