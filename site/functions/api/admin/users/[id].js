import { json, fail, readJson, safeText } from "../../../_lib/http.js";
import { requireAdmin, callRelay } from "../../../_lib/api.js";
import { hashPassword, randomHex, DEFAULT_ITERATIONS } from "../../../_lib/auth.js";
import { deleteSessionsForUser } from "../../../_lib/session.js";

/** 单个用户：改资料 / 封禁 / 删除 */
export async function onRequestPatch({ request, env, params }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const id = String(params.id || "");
  const target = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  if (!target) return fail("用户不存在", 404, "not_found");

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400);

  const updates = [];
  const binds = [];
  let passwordChanged = false;

  if (body.status === "active" || body.status === "banned") {
    if (id === ctx.user.id && body.status === "banned") return fail("不能封禁自己", 400, "self");
    updates.push("status = ?");
    binds.push(body.status);
  }
  if (body.role === "user" || body.role === "admin") {
    updates.push("role = ?");
    binds.push(body.role);
  }
  if (typeof body.displayName === "string") {
    const name = safeText(body.displayName, 16);
    if (!name) return fail("昵称不能为空", 400);
    updates.push("display_name = ?");
    binds.push(name);
  }
  if (typeof body.avatar === "string") {
    updates.push("avatar = ?");
    binds.push(body.avatar.slice(0, 4) || "🙂");
  }
  if (typeof body.password === "string" && body.password) {
    if (body.password.length < 6 || body.password.length > 64) {
      return fail("密码长度需为 6-64 位", 400, "bad_password");
    }
    const salt = randomHex(16);
    const hash = await hashPassword(body.password, salt, DEFAULT_ITERATIONS);
    updates.push("password_hash = ?", "password_salt = ?", "password_iter = ?");
    binds.push(hash, salt, DEFAULT_ITERATIONS);
    passwordChanged = true;
  }

  if (!updates.length) return fail("没有可更新的字段", 400);

  await env.DB.prepare(`UPDATE users SET ${updates.join(", ")} WHERE id = ?`).bind(...binds, id).run();

  // 封禁时立刻断开他正在进行的连接
  if (body.status === "banned") await callRelay(env, `/kick?uid=${encodeURIComponent(id)}`, { method: "POST" });

  // 管理员重置密码后，该用户全部登录态失效，需要重新登录
  let sessionsClosed = 0;
  if (passwordChanged) sessionsClosed = await deleteSessionsForUser(env, id, "");

  const updated = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  return json({
    ok: true,
    sessionsClosed,
    user: {
      id: updated.id,
      username: updated.username,
      displayName: updated.display_name,
      avatar: updated.avatar,
      role: updated.role,
      status: updated.status,
    },
  });
}

export async function onRequestDelete({ request, env, params }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const id = String(params.id || "");
  if (id === ctx.user.id) return fail("不能删除自己", 400, "self");
  const target = await env.DB.prepare("SELECT id FROM users WHERE id = ?").bind(id).first();
  if (!target) return fail("用户不存在", 404, "not_found");

  await env.DB.batch([
    env.DB.prepare("DELETE FROM users WHERE id = ?").bind(id),
    env.DB.prepare("DELETE FROM friends WHERE user_a = ? OR user_b = ?").bind(id, id),
    env.DB.prepare("DELETE FROM friend_requests WHERE from_id = ? OR to_id = ?").bind(id, id),
  ]);

  await callRelay(env, `/kick?uid=${encodeURIComponent(id)}`, { method: "POST" });
  const sessionsClosed = await deleteSessionsForUser(env, id, "");
  return json({ ok: true, deleted: id, sessionsClosed });
}
