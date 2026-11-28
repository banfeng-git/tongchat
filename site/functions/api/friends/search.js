import { json, fail, safeText } from "../../_lib/http.js";
import { requireUser } from "../../_lib/api.js";

/** 按账号/昵称找人加好友 */
export async function onRequestGet({ request, env }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;

  const url = new URL(request.url);
  const q = safeText(url.searchParams.get("q"), 40).toLowerCase();

  const { results } = await env.DB.prepare(
    `SELECT u.id, u.public_id, u.username, u.display_name, u.avatar,
            EXISTS(SELECT 1 FROM friends f
                    WHERE (f.user_a = ? AND f.user_b = u.id)
                       OR (f.user_b = ? AND f.user_a = u.id)) AS is_friend,
            EXISTS(SELECT 1 FROM friend_requests r
                    WHERE r.from_id = ? AND r.to_id = u.id AND r.status = 'pending') AS pending_out
       FROM users u
      WHERE u.id <> ? AND u.status = 'active'
        AND (? = '' OR u.username LIKE ? OR u.display_name LIKE ? OR u.public_id LIKE ?)
      ORDER BY u.last_seen_at DESC
      LIMIT 20`
  )
    .bind(
      ctx.user.id,
      ctx.user.id,
      ctx.user.id,
      ctx.user.id,
      q,
      `%${q}%`,
      `%${q}%`,
      `%${q}%`
    )
    .all();

  return json({
    results: (results || []).map((r) => ({
      id: r.id,
      publicId: r.public_id || "",
      username: r.username,
      displayName: r.display_name,
      avatar: r.avatar,
      isFriend: !!r.is_friend,
      requestSent: !!r.pending_out,
    })),
  });
}
