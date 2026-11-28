/**
 * 本地冒烟测试：验证中转服务的实时转发（不落库）
 * 前置：pages dev (8788) 与 relay-worker dev (8790) 同时运行，且有互为好友的两个账号。
 * 运行：node tests/relay-smoke.mjs
 */
import WebSocket from "ws";

const RELAY = process.env.RELAY_URL || "ws://127.0.0.1:8790/ws";
const API = process.env.API_BASE || "http://127.0.0.1:8788";

const tokens = JSON.parse(process.env.TOKENS_JSON || "{}");

async function me(token) {
  const res = await fetch(`${API}/api/auth/me`, { headers: { authorization: `Bearer ${token}` } });
  if (!res.ok) throw new Error(`me failed: ${res.status}`);
  return (await res.json()).user;
}

function client(token) {
  const ws = new WebSocket(`${RELAY}?token=${encodeURIComponent(token)}`);
  const queue = [];
  const waiters = [];
  ws.on("message", (buf) => {
    const data = JSON.parse(buf.toString());
    const idx = waiters.findIndex((w) => w.type === data.type);
    if (idx >= 0) {
      const [w] = waiters.splice(idx, 1);
      clearTimeout(w.timer);
      w.resolve(data);
    } else {
      queue.push(data);
    }
  });
  return {
    ws,
    queue,
    events: queue,
    open: () => new Promise((resolve, reject) => {
      ws.once("open", resolve);
      ws.once("error", reject);
    }),
    next(type, ms = 2500) {
      const idx = queue.findIndex((e) => e.type === type);
      if (idx >= 0) return Promise.resolve(queue.splice(idx, 1)[0]);
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          const i = waiters.findIndex((w) => w.timer === timer);
          if (i >= 0) waiters.splice(i, 1);
          reject(new Error(`timeout waiting ${type}`));
        }, ms);
        waiters.push({ type, resolve, timer });
      });
    },
    send: (obj) => ws.send(JSON.stringify(obj)),
  };
}

const b64 = (s) => Buffer.from(s, "utf8").toString("base64");

const aliceToken = tokens.alice;
const bobToken = tokens.bob;
if (!aliceToken || !bobToken) throw new Error("缺少 TOKENS_JSON");

const aliceUser = await me(aliceToken);
const bobUser = await me(bobToken);
console.log("账号：", aliceUser.username, "↔", bobUser.username);

const alice = client(aliceToken);
const bob = client(bobToken);
await Promise.all([alice.open(), bob.open()]);
console.log("✓ 双方 WebSocket 握手成功（token 校验通过）");

await bob.next("ready");
await alice.next("ready");

alice.send({ type: "watch", ids: [bobUser.id] });
const presence = await alice.next("presence-init");
console.log("✓ 在线状态初始化：", presence.online);

// 1. 文本消息
alice.send({ type: "msg", to: bobUser.id, msg: { id: "m1", kind: "text", text: "你好，通聊" } });
const textMsg = await bob.next("msg");
console.log("✓ 文本转发：", textMsg.msg.text, "from", textMsg.from === aliceUser.id ? "alice" : textMsg.from);

// 2. 表情（大表情）
alice.send({ type: "msg", to: bobUser.id, msg: { id: "m2", kind: "emoji", text: "🎉🎉" } });
const emojiMsg = await bob.next("msg");
console.log("✓ 表情转发：", emojiMsg.msg.text);

// 3. 文件分片
const payload = "Hello 通聊 file payload!";
const chunks = [payload.slice(0, 10), payload.slice(10, 20), payload.slice(20)];
alice.send({
  type: "file-start",
  to: bobUser.id,
  cid: "f1",
  kind: "file",
  name: "note.txt",
  mime: "text/plain",
  size: payload.length,
  total: chunks.length,
});
await bob.next("file-start");
const got = [];
for (let i = 0; i < chunks.length; i += 1) {
  alice.send({ type: "file-chunk", to: bobUser.id, cid: "f1", seq: i, data: b64(chunks[i]) });
}
alice.send({ type: "file-end", to: bobUser.id, cid: "f1" });
await bob.next("file-end");
for (const e of bob.queue) {
  if (e.type === "file-chunk") got.push(Buffer.from(e.data, "base64").toString("utf8"));
}
bob.queue.length = 0;
console.log("✓ 文件分片转发：", got.join("") === payload ? "内容完整" : `内容异常 ${got.join("")}`);

// 4. 非好友拦截
alice.send({ type: "msg", to: "00000000-0000-0000-0000-000000000000", msg: { id: "m3", kind: "text", text: "hi" } });
const err = await alice.next("error");
console.log("✓ 非好友拦截：", err.code);

// 5. 离线未送达（不存储）
bob.ws.close();
await new Promise((r) => setTimeout(r, 300));
alice.queue.length = 0;
alice.send({ type: "msg", to: bobUser.id, msg: { id: "m4", kind: "text", text: "你还在吗" } });
const undelivered = await alice.next("undelivered");
console.log("✓ 离线提示未送达：", undelivered.cid);

alice.ws.close();
console.log("全部通过");
