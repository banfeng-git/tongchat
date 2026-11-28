/** EdgeOne 版运行参数：HTTP 走 EdgeOne 反代，WebSocket 仍直连 Cloudflare 的同源中转入口。 */
const API_ORIGIN = 'https://tongchat.pages.dev';
const RELAY_BASE = 'https://tongchat.pages.dev/api';

export async function onRequest({ request }) {
  const upstream = await fetch(`${API_ORIGIN}/api/config`, {
    headers: { accept: 'application/json' }
  });
  let data = {};
  try { data = await upstream.json(); } catch (_) {}
  return new Response(JSON.stringify({
    ...data,
    relayUrl: RELAY_BASE,
    storageMode: 'relay-only'
  }), {
    status: upstream.status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store'
    }
  });
}
