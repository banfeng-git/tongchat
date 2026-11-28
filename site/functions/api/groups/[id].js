import { json, fail } from "../../_lib/http.js";
import { requireUser } from "../../_lib/api.js";

/** 群详情：仅成员可见 */
export async function onRequestGet({ request, env, params }) {
  const ctx = await requireUser(env, request);
  if (ctx.error) return ctx.error;
  const gid = String(params.id || "");

  const group = await env.DB.prepare("SELECT * FROM chat_groups WHERE id = ?").bind(gid).first();
  if (!group) return fail("群聊不存在", 404, "not_found");

  const me = await env.DB.prepare("SELECT 1 AS ok FROM group_members WHERE group_id = ? AND user_id = ?")
    .bind(gid, ctx.user.id).first();
  if (!me) return fail("你不在这个群聊里", 403, "not_member");

  const { results } = await env.DB.prepare(
    `SELECT u.id, u.public_id, u.username, u.display_name, u.avatar, m.joined_at
       FROM group_members m JOIN users u ON u.id = m.user_id
      WHERE m.group_id = ? ORDER BY m.joined_at`
  ).bind(gid).all();

  return json({
    group: {
      id: group.id,
      name: group.name,
      ownerId: group.owner_id,
      createdAt: group.created_at,
      members: (results || []).map((u) => ({
        id: u.id,
        publicId: u.public_id || "",
        username: u.username,
        displayName: u.display_name,
        avatar: u.avatar,
        joinedAt: u.joined_at,
      })),
    },
  });
}
