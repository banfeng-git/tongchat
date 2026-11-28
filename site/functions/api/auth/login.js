import { fail, readJson, json, clientIp } from "../../_lib/http.js";
import { hashPassword, randomHex, randomId, safeEqual, DEFAULT_ITERATIONS } from "../../_lib/auth.js";
import { createSession } from "../../_lib/session.js";
import { publicUser, ensurePublicId, nextPublicId, friendList } from "../../_lib/api.js";

const MAX_ATTEMPTS = 10;

async function rateLimit(env, request, username) {
  const key = `rl:login:${clientIp(request)}:${username}`;
  const used = Number(await env.KV.get(key)) || 0;
  if (used >= MAX_ATTEMPTS) return false;
  await env.KV.put(key, String(used + 1), { expirationTtl: 600 });
  return true;
}

/** 首次登录时用环境变量里的管理员口令自动建号 / 提权 */
async function ensureBootstrapAdmin(env, username, password) {
  const adminName = String(env.ADMIN_USERNAME || "").trim().toLowerCase();
  const adminPassword = String(env.ADMIN_PASSWORD || "");
  if (!adminName || !adminPassword) return null;
  if (username !== adminName || !safeEqual(password, adminPassword)) return null;

  const now = Date.now();
  const existing = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(adminName).first();
  if (existing) {
    if (existing.role !== "admin" || existing.status !== "active") {
      await env.DB.prepare("UPDATE users SET role = 'admin', status = 'active' WHERE id = ?")
        .bind(existing.id)
        .run();
    }
    await ensurePublicId(env, existing);
    return existing.id;
  }

  const salt = randomHex(16);
  const hash = await hashPassword(adminPassword, salt, DEFAULT_ITERATIONS);
  const id = randomId();
  const publicId = await nextPublicId(env);
  await env.DB.prepare(
    `INSERT INTO users (id, public_id, username, display_name, avatar, password_hash, password_salt, password_iter, role, status, created_at, last_login_at, last_seen_at)
     VALUES (?, ?, ?, ?, '🛡️', ?, ?, ?, 'admin', 'active', ?, 0, 0)`
  )
    .bind(id, publicId, adminName, "管理员", hash, salt, DEFAULT_ITERATIONS, now)
    .run();
  return id;
}

export async function onRequestPost({ request, env }) {
  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400, "bad_request");

  const username = String(body.username || "").trim().toLowerCase();
  const password = String(body.password || "");
  if (!username || !password) return fail("请输入账号和密码", 400, "missing_fields");

  const allowed = await rateLimit(env, request, username);
  if (!allowed) return fail("尝试次数过多，请 10 分钟后再试", 429, "rate_limited");

  const bootstrapId = await ensureBootstrapAdmin(env, username, password);
  if (bootstrapId) {
    const admin = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(bootstrapId).first();
    const token = await createSession(env, admin);
    await env.DB.prepare("UPDATE users SET last_login_at = ?, last_seen_at = ? WHERE id = ?")
      .bind(Date.now(), Date.now(), admin.id)
      .run();
    return json({ token, user: publicUser(admin), admin: true, friends: await friendList(env, admin.id) });
  }

  const user = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(username).first();
  if (!user) return fail("账号或密码错误", 401, "bad_credentials");
  if (user.status !== "active") return fail("该账号已被封禁", 403, "banned");

  const hash = await hashPassword(password, user.password_salt, user.password_iter || DEFAULT_ITERATIONS);
  if (!safeEqual(hash, user.password_hash)) return fail("账号或密码错误", 401, "bad_credentials");

  await env.DB.prepare("UPDATE users SET last_login_at = ?, last_seen_at = ? WHERE id = ?")
    .bind(Date.now(), Date.now(), user.id)
    .run();
  user.last_login_at = Date.now();
  user.last_seen_at = Date.now();
  await ensurePublicId(env, user);

  const token = await createSession(env, user);
  return json({ token, user: publicUser(user), friends: await friendList(env, user.id) });
}
