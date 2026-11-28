import { json, fail, safeText, readJson } from "../../_lib/http.js";
import { requireAdmin, nextPublicId } from "../../_lib/api.js";
import { hashPassword, randomHex, randomId, DEFAULT_ITERATIONS } from "../../_lib/auth.js";

const USERNAME_RE = /^[a-z0-9_]{3,20}$/;

/** 用户管理列表（支持关键字、分页） */
export async function onRequestGet({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const url = new URL(request.url);
  const q = safeText(url.searchParams.get("q"), 40).toLowerCase();
  const page = Math.max(1, parseInt(url.searchParams.get("page") || "1", 10) || 1);
  const limit = Math.min(50, Math.max(1, parseInt(url.searchParams.get("limit") || "20", 10) || 20));
  const offset = (page - 1) * limit;
  const status = safeText(url.searchParams.get("status"), 10);

  const where = [];
  const binds = [];
  if (q) {
    where.push("(LOWER(u.username) LIKE ? OR LOWER(u.display_name) LIKE ? OR u.public_id = ?)");
    binds.push(`%${q}%`, `%${q}%`, q);
  }
  if (status === "active" || status === "banned") {
    where.push("u.status = ?");
    binds.push(status);
  }
  const whereSql = where.length ? `WHERE ${where.join(" AND ")}` : "";

  const query = `SELECT u.id, u.public_id, u.username, u.display_name, u.avatar, u.role, u.status,
                        u.created_at, u.last_login_at, u.last_seen_at,
                        (SELECT COUNT(*) FROM friends f WHERE f.user_a = u.id OR f.user_b = u.id) AS friend_count
                   FROM users u
                   ${whereSql}
                   ORDER BY u.created_at DESC
                   LIMIT ? OFFSET ?`;
  const countQuery = `SELECT COUNT(*) AS n FROM users u ${whereSql}`;

  const [list, total] = await Promise.all([
    env.DB.prepare(query).bind(...binds, limit, offset).all(),
    env.DB.prepare(countQuery).bind(...binds).first(),
  ]);

  return json({
    page,
    limit,
    total: Number(total?.n || 0),
    users: (list.results || []).map((r) => ({
      id: r.id,
      publicId: r.public_id || "",
      username: r.username,
      displayName: r.display_name,
      avatar: r.avatar,
      role: r.role,
      status: r.status,
      createdAt: r.created_at,
      lastLoginAt: r.last_login_at,
      lastSeenAt: r.last_seen_at,
      friendCount: Number(r.friend_count || 0),
    })),
  });
}

/** 管理员手动新建用户：{ username, password, displayName?, avatar? } */
export async function onRequestPost({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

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
  if (exists) return fail("该账号已存在", 409, "username_taken");

  const salt = randomHex(16);
  const hash = await hashPassword(password, salt, DEFAULT_ITERATIONS);
  const id = randomId();
  const publicId = await nextPublicId(env);
  const now = Date.now();

  try {
    await env.DB.prepare(
      `INSERT INTO users (id, public_id, username, display_name, avatar, password_hash, password_salt, password_iter, role, status, created_at, last_login_at, last_seen_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'user', 'active', ?, 0, 0)`
    )
      .bind(id, publicId, username, displayName, avatar, hash, salt, DEFAULT_ITERATIONS, now)
      .run();
  } catch (err) {
    return fail("创建失败，请稍后重试", 500, "db_error");
  }

  return json(
    {
      ok: true,
      user: { id, publicId, username, displayName, avatar, role: "user", status: "active", createdAt: now },
    },
    201
  );
}
