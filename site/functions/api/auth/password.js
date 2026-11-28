import { json, fail, readJson } from "../../_lib/http.js";
import { requireUser } from "../../_lib/api.js";
import { bearer } from "../../_lib/http.js";
import { hashPassword, randomHex, safeEqual, DEFAULT_ITERATIONS } from "../../_lib/auth.js";
import { deleteSessionsForUser } from "../../_lib/session.js";

/** 登录用户修改自己的密码：{ oldPassword, newPassword } */
export async function onRequestPost({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const oldPassword = String(body.oldPassword || "");
  const newPassword = String(body.newPassword || "");
  if (!oldPassword) return fail("请输入原密码", 400, "missing_old");
  if (newPassword.length < 6 || newPassword.length > 64) {
    return fail("新密码长度需为 6-64 位", 400, "bad_password");
  }
  if (oldPassword === newPassword) return fail("新密码不能与原密码相同", 400, "same_password");

  const salt = randomHex(16);
  const hash = await hashPassword(oldPassword, ctx.user.password_salt, ctx.user.password_iter || DEFAULT_ITERATIONS);
  if (!safeEqual(hash, ctx.user.password_hash)) return fail("原密码不正确", 401, "bad_old_password");

  const newSalt = randomHex(16);
  const newHash = await hashPassword(newPassword, newSalt, DEFAULT_ITERATIONS);
  await env.DB.prepare(
    "UPDATE users SET password_hash = ?, password_salt = ?, password_iter = ? WHERE id = ?"
  )
    .bind(newHash, newSalt, DEFAULT_ITERATIONS, ctx.user.id)
    .run();

  const closed = await deleteSessionsForUser(env, ctx.user.id, bearer(request));
  return json({ ok: true, otherSessionsClosed: closed });
}
