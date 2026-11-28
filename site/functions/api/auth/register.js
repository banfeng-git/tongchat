import { json, fail, readJson } from "../../_lib/http.js";
import { hashPassword, randomHex, randomId, DEFAULT_ITERATIONS } from "../../_lib/auth.js";
import { createSession } from "../../_lib/session.js";
import { publicUser, nextPublicId } from "../../_lib/api.js";

const USERNAME_RE = /^[a-z0-9_]{3,20}$/;

export async function onRequestPost({ request, env }) {
  const allow = await env.KV.get("cfg:allow_register");
  if (allow === "0") {
    return fail("管理员已关闭注册", 403, "register_disabled");
  }

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const username = String(body.username || "").trim().toLowerCase();
  const password = String(body.password || "");
  const displayName = String(body.displayName || "").trim().slice(0, 16) || username;
  const avatar = String(body.avatar || "🙂").slice(0, 32);

  if (!USERNAME_RE.test(username)) {
    return fail("账号需为 3-20 位小写字母、数字或下划线", 400, "bad_username");
  }
  if (password.length < 6 || password.length > 64) {
    return fail("密码长度需为 6-64 位", 400, "bad_password");
  }

  const exists = await env.DB.prepare("SELECT id FROM users WHERE username = ?").bind(username).first();
  if (exists) return fail("该账号已被注册", 409, "username_taken");

  const salt = randomHex(16);
  const hash = await hashPassword(password, salt, DEFAULT_ITERATIONS);
  const id = randomId();
  const publicId = await nextPublicId(env);
  const now = Date.now();

  try {
    await env.DB.prepare(
      `INSERT INTO users (id, public_id, username, display_name, avatar, password_hash, password_salt, password_iter, role, status, created_at, last_login_at, last_seen_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'user', 'active', ?, ?, ?)`
    )
      .bind(id, publicId, username, displayName, avatar, hash, salt, DEFAULT_ITERATIONS, now, now, now)
      .run();
  } catch (err) {
    return fail("注册失败，请稍后重试", 500, "db_error");
  }

  const user = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  const token = await createSession(env, user);
  return json({ token, user: publicUser(user) }, 201);
}
