import { json } from "../../_lib/http.js";
import { requireUser, publicUser, friendList, ensurePublicId } from "../../_lib/api.js";

export async function onRequestGet({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  await ensurePublicId(env, ctx.user);
  const friends = await friendList(env, ctx.user.id);
  const { results } = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM friend_requests WHERE to_id = ? AND status = 'pending'"
  )
    .bind(ctx.user.id)
    .all();

  return json({
    user: publicUser(ctx.user),
    friendCount: friends.length,
    friends,
    pendingRequests: Number(results?.[0]?.n || 0),
  });
}
