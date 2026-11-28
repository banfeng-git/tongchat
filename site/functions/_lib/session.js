import { randomHex } from "./auth.js";

export const SESSION_TTL_SECONDS = 7 * 24 * 3600; // 7 天

/** 登录态放 KV，DB 只存用户资料，避免每次请求都算密码 */
export async function createSession(env, user) {
  // 每个账号只保留最新一个登录态，避免 KV 里堆积大量 sess:*（旧设备会自动掉线）
  try {
    await deleteSessionsForUser(env, user.id, "");
  } catch (_) {
    /* ignore */
  }
  const token = randomHex(24);
  const payload = {
    uid: user.id,
    role: user.role,
    name: user.username,
    exp: Date.now() + SESSION_TTL_SECONDS * 1000,
    created: Date.now(),
  };
  await env.KV.put(`sess:${token}`, JSON.stringify(payload), { expirationTtl: SESSION_TTL_SECONDS });
  return token;
}

export async function readSession(env, token) {
  if (!token) return null;
  try {
    const session = await env.KV.get(`sess:${token}`, "json");
    if (!session || !session.uid) return null;
    if (session.exp && session.exp < Date.now()) return null;
    return session;
  } catch (_) {
    return null;
  }
}

export async function dropSession(env, token) {
  if (!token) return;
  try {
    await env.KV.delete(`sess:${token}`);
  } catch (_) {
    /* ignore */
  }
}

/** 删除某个用户的全部登录态；exceptToken 用于“改密码但保持当前设备登录” */
export async function deleteSessionsForUser(env, uid, exceptToken = "") {
  let cursor;
  let deleted = 0;
  do {
    const res = await env.KV.list({ prefix: "sess:", cursor, limit: 1000 });
    for (const key of res.keys || []) {
      const token = key.name.slice(5);
      if (exceptToken && token === exceptToken) continue;
      const session = await env.KV.get(key.name, "json");
      if (session && session.uid === uid) {
        await env.KV.delete(key.name);
        deleted += 1;
      }
    }
    cursor = res.list_complete ? null : res.cursor;
  } while (cursor);
  return deleted;
}
