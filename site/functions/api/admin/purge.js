import { json, fail, readJson } from "../../_lib/http.js";
import { requireAdmin, callRelay } from "../../_lib/api.js";

async function purgePrefix(env, prefix) {
  let cursor;
  let deleted = 0;
  do {
    const res = await env.KV.list({ prefix, cursor, limit: 1000 });
    const keys = res.keys || [];
    await Promise.all(keys.map((k) => env.KV.delete(k.name)));
    deleted += keys.length;
    cursor = res.list_complete ? null : res.cursor;
  } while (cursor);
  return deleted;
}

/**
 * 后台清理：
 *  - sessions   清空所有登录态（用户需重新登录）
 *  - ratelimit  清空登录限流计数
 *  - connections 断开全部在线连接，释放中转服务内存
 *  - all        以上全部
 */
export async function onRequestPost({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body) return fail("请求格式错误", 400);

  const targets = Array.isArray(body.targets) ? body.targets.map(String) : [];
  const all = targets.includes("all");
  if (!all && targets.length === 0) return fail("请选择要清理的内容", 400);

  const before = await callRelay(env, "/stats", { method: "GET" });
  const result = { ok: true, before: before || null, freed: { sessions: 0, rateLimits: 0, connections: 0 } };

  if (all || targets.includes("sessions")) {
    result.freed.sessions = await purgePrefix(env, "sess:");
  }
  if (all || targets.includes("ratelimit")) {
    result.freed.rateLimits = await purgePrefix(env, "rl:");
  }
  if (all || targets.includes("connections")) {
    const relay = await callRelay(env, "/purge", { method: "POST" });
    result.freed.connections = relay?.closed ?? 0;
    result.relay = relay;
  }

  const after = await callRelay(env, "/stats", { method: "GET" });
  result.after = after || null;
  result.operator = ctx.user.username;
  result.at = Date.now();
  return json(result);
}
