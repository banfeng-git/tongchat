import { json, fail, readJson } from "../../_lib/http.js";
import { requireAdmin } from "../../_lib/api.js";

const KEY = "cfg:allow_register";

/** 读取注册开关（未设置时默认允许注册） */
export async function onRequestGet({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const value = await env.KV.get(KEY);
  return json({ allowRegister: value !== "0" });
}

/** 修改注册开关：{ allowRegister: boolean } */
export async function onRequestPatch({ request, env }) {
  const ctx = await requireAdmin(env, request);
  if (ctx.error) return ctx.error;

  const body = await readJson(request);
  if (!body || typeof body.allowRegister !== "boolean") {
    return fail("缺少 allowRegister（布尔值）", 400, "bad_request");
  }

  await env.KV.put(KEY, body.allowRegister ? "1" : "0");
  return json({ ok: true, allowRegister: body.allowRegister });
}

export async function onRequestPost(context) {
  return onRequestPatch(context);
}
