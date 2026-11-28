/**
 * RelayRoom —— 聊天消息中转 Durable Object
 *
 * 设计原则（对应需求）：服务只负责“转发”，不负责“存储”。
 * 这里只保留三样内存态数据：
 *   1. 在线连接表（谁在线）
 *   2. 每个人的“关注列表”（好友上线提醒）
 *   3. 好友关系校验的短时缓存
 * 文本消息对端离线时，暂存到 DO storage（每人最多 300 条 / 7 天）；
 * 小于 4MB 的媒体分片也暂存到 DO storage（每人最多 10 个），
 * 对端上线后按顺序补发。更大的媒体仍需双方同时在线。
 */

const RATE_WINDOW_MS = 10_000;
const RATE_FRAMES = 400; // 每 10 秒最多 400 帧（约 12MB/s 的分片吞吐）
const MAX_CHUNK_CHARS = 200_000; // base64 分片上限
const MAX_FILE_BYTES = 64 * 1024 * 1024;
const MAX_TEXT_CHARS = 8000;
const MAX_NAME_CHARS = 160;
const FRIEND_CACHE_TTL = 60_000;
const ALLOWED_KINDS = new Set(["text", "image", "voice", "video", "file", "emoji"]);
const OFFLINE_MAX = 300;
const OFFLINE_TTL_MS = 7 * 24 * 3600 * 1000;
const OFFLINE_MEDIA_MAX_BYTES = 4 * 1024 * 1024;
const OFFLINE_MEDIA_FILES = 10;

const enc = new TextEncoder();

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

export class RelayRoom {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.conns = new Map(); // uid -> Set<WebSocket>
    this.infos = new Map(); // WebSocket -> { uid, watch:Set<string>, frames, windowStart }
    this.friendCache = new Map(); // "a|b" -> expireAt (true) / expireAt (false, 用负数记录)
    this.startedAt = Date.now();
  }

  async fetch(request) {
    const url = new URL(request.url);

    if (url.pathname === "/stats") {
      return jsonResponse({
        users: this.conns.size,
        connections: this.infos.size,
        uptimeSeconds: Math.floor((Date.now() - this.startedAt) / 1000),
      });
    }

    if (url.pathname === "/purge" && request.method === "POST") {
      let closed = 0;
      for (const ws of this.infos.keys()) {
        try {
          ws.send(JSON.stringify({ type: "kicked", reason: "server-purge" }));
          ws.close(1001, "server-purge");
          closed += 1;
        } catch (_) {
          /* ignore */
        }
      }
      this.conns.clear();
      this.infos.clear();
      this.friendCache.clear();
      return jsonResponse({ closed });
    }

    if (url.pathname === "/kick" && request.method === "POST") {
      const uid = url.searchParams.get("uid") || "";
      const targets = this.conns.get(uid);
      let closed = 0;
      if (targets) {
        for (const ws of [...targets]) {
          try {
            ws.close(1001, "kicked-by-admin");
            closed += 1;
          } catch (_) {
            /* ignore */
          }
        }
      }
      return jsonResponse({ closed });
    }

    if (url.pathname === "/notify" && request.method === "POST") {
      const uid = url.searchParams.get("uid") || "";
      let payload = null;
      try {
        payload = await request.json();
      } catch (_) {
        payload = null;
      }
      let sent = payload ? this.sendToUser(uid, payload) : 0;
      if (!sent && payload && ["friend_request", "friend_accepted", "request_rejected", "friend_removed"].includes(payload.type)) {
        await this.queueOffline(uid, payload);
        sent = 0;
      }
      return jsonResponse({ ok: true, sent });
    }

    if (url.pathname === "/ws") {
      return this.handleUpgrade(request);
    }

    return new Response("cloudchat relay", { status: 200 });
  }

  handleUpgrade(request) {
    const upgrade = request.headers.get("Upgrade");
    if (!upgrade || upgrade.toLowerCase() !== "websocket") {
      return new Response("Expected WebSocket upgrade", { status: 426 });
    }
    const uid = request.headers.get("x-uid");
    if (!uid) return new Response("Missing user identity", { status: 400 });

    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];

    this.acceptSocket(server, uid);
    return new Response(null, { status: 101, webSocket: client });
  }

  acceptSocket(ws, uid) {
    try {
      ws.accept();
    } catch (_) {
      return;
    }

    const info = { uid, watch: new Set(), frames: 0, windowStart: Date.now(), chain: Promise.resolve() };
    this.infos.set(ws, info);
    if (!this.conns.has(uid)) this.conns.set(uid, new Set());
    this.conns.get(uid).add(ws);

    this.send(ws, { type: "ready", uid, ts: Date.now() });
    this.broadcastPresence(uid, true);
    this.flushOffline(ws, uid).then(() => this.flushMedia(ws, uid));

    ws.addEventListener("message", (event) => {
      // 同一个连接内的帧严格按到达顺序串行处理，避免 file-start 的异步校验被后面的 chunk 抢先
      info.chain = info.chain
        .then(() => this.onMessage(ws, info, event.data))
        .catch((err) => {
          this.send(ws, { type: "error", code: "internal", message: String(err && err.message) });
        });
    });
    ws.addEventListener("close", () => this.dropSocket(ws));
    ws.addEventListener("error", () => this.dropSocket(ws));
  }

  dropSocket(ws) {
    const info = this.infos.get(ws);
    if (!info) return;
    this.infos.delete(ws);
    const set = this.conns.get(info.uid);
    if (set) {
      set.delete(ws);
      if (set.size === 0) {
        this.conns.delete(info.uid);
        this.broadcastPresence(info.uid, false);
      }
    }
  }

  async queueOffline(uid, frame) {
    try {
      const now = Date.now();
      const key = `off:${uid}:${String(now).padStart(13, "0")}:${Math.random().toString(36).slice(2, 8)}`;
      await this.state.storage.put(key, { frame, exp: now + OFFLINE_TTL_MS });
      const list = await this.state.storage.list({ prefix: `off:${uid}:`, limit: OFFLINE_MAX + 20 });
      const keys = [...list.keys()].sort();
      for (const old of keys.slice(0, Math.max(0, keys.length - OFFLINE_MAX))) {
        await this.state.storage.delete(old);
      }
      return true;
    } catch (_) {
      return false;
    }
  }

  async flushOffline(ws, uid) {
    try {
      const list = await this.state.storage.list({ prefix: `off:${uid}:`, limit: 500 });
      const keys = [...list.keys()].sort();
      for (const key of keys) {
        const item = list.get(key);
        if (!item || !item.frame) {
          await this.state.storage.delete(key);
          continue;
        }
        if (item.exp && item.exp < Date.now()) {
          await this.state.storage.delete(key);
          continue;
        }
        this.send(ws, item.frame);
        await this.state.storage.delete(key);
      }
    } catch (_) {
      /* ignore */
    }
  }

  async queueMediaStart(to, frame) {
    try {
      const cid = String(frame.cid || "");
      if (!cid) return false;
      const now = Date.now();
      const metaKey = `offm:${to}:${cid}`;
      const list = await this.state.storage.list({ prefix: `offm:${to}:`, limit: OFFLINE_MEDIA_FILES + 10 });
      const keys = [...list.keys()].sort();
      for (const old of keys.slice(0, Math.max(0, keys.length - OFFLINE_MEDIA_FILES + 1))) {
        await this.state.storage.delete(old);
      }
      await this.state.storage.put(metaKey, {
        frame,
        exp: now + OFFLINE_TTL_MS,
        total: Number(frame.total) || 1,
        bytes: 0,
        done: false,
      });
      return true;
    } catch (_) {
      return false;
    }
  }

  async queueMediaChunk(to, frame) {
    try {
      const cid = String(frame.cid || "");
      if (!cid || typeof frame.data !== "string") return false;
      const metaKey = `offm:${to}:${cid}`;
      const meta = await this.state.storage.get(metaKey);
      if (!meta || meta.exp < Date.now()) return false;
      if (meta.bytes + frame.data.length > OFFLINE_MEDIA_MAX_BYTES) return false;
      const seq = Math.max(0, Number(frame.seq) || 0);
      await this.state.storage.put(`offmc:${to}:${cid}:${String(seq).padStart(5, "0")}`, frame);
      meta.bytes += frame.data.length;
      await this.state.storage.put(metaKey, meta);
      return true;
    } catch (_) {
      return false;
    }
  }

  async queueMediaEnd(to, cid) {
    try {
      const metaKey = `offm:${to}:${cid}`;
      const meta = await this.state.storage.get(metaKey);
      if (!meta) return false;
      meta.done = true;
      await this.state.storage.put(metaKey, meta);
      return true;
    } catch (_) {
      return false;
    }
  }

  async dropMedia(to, cid) {
    try {
      const metaKey = `offm:${to}:${cid}`;
      await this.state.storage.delete(metaKey);
      const chunks = await this.state.storage.list({ prefix: `offmc:${to}:${cid}:`, limit: 900 });
      for (const key of chunks.keys()) await this.state.storage.delete(key);
    } catch (_) {
      /* ignore */
    }
  }

  async flushMedia(ws, uid) {
    try {
      const list = await this.state.storage.list({ prefix: `offm:${uid}:`, limit: OFFLINE_MEDIA_FILES + 10 });
      for (const [key, meta] of list) {
        const cid = key.slice(`offm:${uid}:`.length);
        if (!meta || !meta.frame || !meta.done || (meta.exp && meta.exp < Date.now())) {
          await this.dropMedia(uid, cid);
          continue;
        }
        const chunks = await this.state.storage.list({ prefix: `offmc:${uid}:${cid}:`, limit: 900 });
        const keys = [...chunks.keys()].sort();
        this.send(ws, meta.frame);
        for (const chunkKey of keys) this.send(ws, chunks.get(chunkKey));
        this.send(ws, { type: "file-end", from: meta.frame.from, to: uid, cid });
        await this.dropMedia(uid, cid);
      }
    } catch (_) {
      /* ignore */
    }
  }

  send(ws, payload) {
    try {
      ws.send(JSON.stringify(payload));
    } catch (_) {
      this.dropSocket(ws);
    }
  }

  sendToUser(uid, payload) {
    const set = this.conns.get(uid);
    if (!set || set.size === 0) return 0;
    let n = 0;
    for (const ws of set) {
      try {
        ws.send(JSON.stringify(payload));
        n += 1;
      } catch (_) {
        this.dropSocket(ws);
      }
    }
    return n;
  }

  broadcastPresence(uid, online) {
    for (const [ws, info] of this.infos) {
      if (info.uid === uid) continue;
      if (!info.watch.has(uid)) continue;
      this.send(ws, { type: "presence", uid, online, ts: Date.now() });
    }
  }

  rateLimited(info) {
    const now = Date.now();
    if (now - info.windowStart > RATE_WINDOW_MS) {
      info.windowStart = now;
      info.frames = 0;
    }
    info.frames += 1;
    return info.frames > RATE_FRAMES;
  }

  async isFriend(a, b) {
    const key = a < b ? `${a}|${b}` : `${b}|${a}`;
    const cached = this.friendCache.get(key);
    if (cached && cached > Date.now()) return true;
    if (cached && -cached > Date.now()) return false;

    let ok = false;
    try {
      const row = await this.env.DB.prepare(
        "SELECT 1 AS ok FROM friends WHERE (user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?) LIMIT 1"
      )
        .bind(a, b, b, a)
        .first();
      ok = !!row;
    } catch (_) {
      ok = false;
    }
    this.friendCache.set(key, ok ? Date.now() + FRIEND_CACHE_TTL : -(Date.now() + FRIEND_CACHE_TTL));
    return ok;
  }

  async isGroupMember(uid, gid) {
    try {
      const row = await this.env.DB.prepare(
        "SELECT 1 AS ok FROM group_members WHERE group_id = ? AND user_id = ? LIMIT 1"
      ).bind(gid, uid).first();
      return !!row;
    } catch (_) {
      return false;
    }
  }

  async groupMemberIds(gid) {
    try {
      const { results } = await this.env.DB.prepare(
        "SELECT user_id FROM group_members WHERE group_id = ?"
      ).bind(gid).all();
      return (results || []).map((r) => r.user_id);
    } catch (_) {
      return [];
    }
  }

  async userInfo(uid) {
    try {
      const u = await this.env.DB.prepare(
        "SELECT id, username, display_name, avatar FROM users WHERE id = ?"
      ).bind(uid).first();
      if (!u) return { id: uid, username: "", displayName: "成员", avatar: "🙂" };
      return { id: u.id, username: u.username, displayName: u.display_name, avatar: u.avatar };
    } catch (_) {
      return { id: uid, username: "", displayName: "成员", avatar: "🙂" };
    }
  }

  async onMessage(ws, info, raw) {
    if (typeof raw !== "string") {
      this.send(ws, { type: "error", code: "bad_frame", message: "仅支持 JSON 文本帧" });
      return;
    }
    if (raw.length > MAX_CHUNK_CHARS + 4096) {
      this.send(ws, { type: "error", code: "frame_too_large" });
      return;
    }
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch (_) {
      this.send(ws, { type: "error", code: "bad_json" });
      return;
    }
    if (this.rateLimited(info)) {
      this.send(ws, { type: "error", code: "rate_limited", message: "发送过于频繁" });
      return;
    }

    switch (msg.type) {
      case "ping":
        this.send(ws, { type: "pong", ts: Date.now() });
        return;

      case "watch": {
        const ids = Array.isArray(msg.ids) ? msg.ids.filter((x) => typeof x === "string") : [];
        info.watch = new Set(ids.slice(0, 200));
        const online = [];
        for (const id of info.watch) if (this.conns.has(id)) online.push(id);
        this.send(ws, { type: "presence-init", online });
        return;
      }

      case "typing": {
        if (typeof msg.to !== "string" || msg.to === info.uid) return;
        this.sendToUser(msg.to, { type: "typing", from: info.uid, on: !!msg.on });
        return;
      }

      case "msg": {
        if (typeof msg.to !== "string" || msg.to === info.uid) return;
        const body = msg.msg || {};
        const kind = ALLOWED_KINDS.has(body.kind) ? body.kind : "text";
        const text = typeof body.text === "string" ? body.text.slice(0, MAX_TEXT_CHARS) : "";
        if (kind === "text" || kind === "emoji") {
          if (!text.trim()) return;
        }
        const isGroup = await this.isGroupMember(info.uid, msg.to);
        if (!isGroup && !(await this.isFriend(info.uid, msg.to))) {
          this.send(ws, { type: "error", code: "not_friend", message: "只能给好友或群聊发送消息" });
          return;
        }
        const frame = {
          type: "msg",
          from: info.uid,
          to: msg.to,
          ts: Date.now(),
          msg: {
            id: String(body.id || "").slice(0, 64) || `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
            kind,
            text,
            name: typeof body.name === "string" ? body.name.slice(0, MAX_NAME_CHARS) : "",
            mime: typeof body.mime === "string" ? body.mime.slice(0, 100) : "",
            size: Number(body.size) || 0,
            width: Number(body.width) || 0,
            height: Number(body.height) || 0,
            duration: Number(body.duration) || 0,
          },
        };

        if (isGroup) {
          frame.group = true;
          frame.sender = await this.userInfo(info.uid);
          const members = await this.groupMemberIds(msg.to);
          let delivered = 0;
          let queued = 0;
          for (const uid of members) {
            if (uid === info.uid) continue;
            if (this.sendToUser(uid, frame)) {
              delivered += 1;
            } else if ((kind === "text" || kind === "emoji") && (await this.queueOffline(uid, frame))) {
              queued += 1;
            }
          }
          if (!delivered && !queued) {
            this.send(ws, { type: "undelivered", to: msg.to, cid: frame.msg.id, kind });
          } else if (queued) {
            this.send(ws, { type: "queued", to: msg.to, cid: frame.msg.id, kind });
          }
          return;
        }

        const delivered = this.sendToUser(msg.to, frame);
        if (!delivered) {
          if (kind === "text" || kind === "emoji") {
            const queued = await this.queueOffline(msg.to, frame);
            if (queued) {
              this.send(ws, { type: "queued", to: msg.to, cid: frame.msg.id, kind });
              return;
            }
          }
          this.send(ws, { type: "undelivered", to: msg.to, cid: frame.msg.id, kind });
        }
        return;
      }

      case "file-start": {
        if (typeof msg.to !== "string" || msg.to === info.uid) return;
        const kind = ALLOWED_KINDS.has(msg.kind) && msg.kind !== "text" && msg.kind !== "emoji" ? msg.kind : "file";
        const size = Number(msg.size) || 0;
        const total = Number(msg.total) || 0;
        if (!msg.cid || size <= 0 || size > MAX_FILE_BYTES || total <= 0 || total > 8192) {
          this.send(ws, { type: "error", code: "bad_transfer" });
          return;
        }
        const isGroup = await this.isGroupMember(info.uid, msg.to);
        if (!isGroup && !(await this.isFriend(info.uid, msg.to))) {
          this.send(ws, { type: "error", code: "not_friend", message: "只能给好友或群聊发送文件" });
          return;
        }
        msg.cid = String(msg.cid || "").slice(0, 64);
        const startFrame = {
          type: "file-start",
          from: info.uid,
          to: msg.to,
          cid: msg.cid,
          kind,
          name: typeof msg.name === "string" ? msg.name.slice(0, MAX_NAME_CHARS) : "",
          mime: typeof msg.mime === "string" ? msg.mime.slice(0, 100) : "",
          size,
          total,
          width: Number(msg.width) || 0,
          height: Number(msg.height) || 0,
          duration: Number(msg.duration) || 0,
          ts: Date.now(),
        };
        if (isGroup) {
          startFrame.group = true;
          startFrame.sender = await this.userInfo(info.uid);
          const members = await this.groupMemberIds(msg.to);
          let delivered = 0;
          let queued = 0;
          for (const uid of members) {
            if (uid === info.uid) continue;
            if (this.sendToUser(uid, startFrame)) {
              delivered += 1;
            } else if (size <= OFFLINE_MEDIA_MAX_BYTES && (await this.queueMediaStart(uid, startFrame))) {
              queued += 1;
            }
          }
          if (!delivered && !queued) {
            this.send(ws, { type: "undelivered", to: msg.to, cid: msg.cid, kind });
          } else if (queued) {
            this.send(ws, { type: "queued", to: msg.to, cid: msg.cid, kind });
          }
          return;
        }
        const delivered = this.sendToUser(msg.to, startFrame);
        if (!delivered) {
          if (size <= OFFLINE_MEDIA_MAX_BYTES && (await this.queueMediaStart(msg.to, startFrame))) {
            this.send(ws, { type: "queued", to: msg.to, cid: msg.cid, kind });
          } else {
            this.send(ws, { type: "undelivered", to: msg.to, cid: msg.cid, kind });
          }
        }
        return;
      }

      case "file-chunk": {
        const cid = String(msg.cid || "").slice(0, 64);
        if (!cid || typeof msg.data !== "string" || msg.data.length > MAX_CHUNK_CHARS) {
          this.send(ws, { type: "error", code: "bad_chunk" });
          return;
        }
        const chunkFrame = { type: "file-chunk", from: info.uid, to: msg.to, cid, seq: Number(msg.seq) || 0, data: msg.data };
        const isGroup = await this.isGroupMember(info.uid, msg.to);
        if (isGroup) {
          const members = await this.groupMemberIds(msg.to);
          let delivered = 0;
          let queued = 0;
          for (const uid of members) {
            if (uid === info.uid) continue;
            if (this.sendToUser(uid, chunkFrame)) delivered += 1;
            else if (await this.queueMediaChunk(uid, chunkFrame)) queued += 1;
          }
          if (!delivered && !queued) {
            this.send(ws, { type: "undelivered", to: msg.to, cid, kind: "file" });
          }
          return;
        }
        const delivered = this.sendToUser(msg.to, chunkFrame);
        if (!delivered) {
          const queued = await this.queueMediaChunk(msg.to, chunkFrame);
          if (!queued) {
            await this.dropMedia(msg.to, cid);
            this.send(ws, { type: "undelivered", to: msg.to, cid, kind: "file" });
          }
        }
        return;
      }

      case "file-end": {
        const cid = String(msg.cid || "").slice(0, 64);
        const isGroup = await this.isGroupMember(info.uid, msg.to);
        if (isGroup) {
          const members = await this.groupMemberIds(msg.to);
          for (const uid of members) {
            if (uid === info.uid) continue;
            if (!this.sendToUser(uid, { type: "file-end", from: info.uid, to: msg.to, cid })) {
              await this.queueMediaEnd(uid, cid);
            }
          }
          return;
        }
        const delivered = this.sendToUser(msg.to, { type: "file-end", from: info.uid, to: msg.to, cid });
        if (!delivered) await this.queueMediaEnd(msg.to, cid);
        return;
      }

      case "file-cancel": {
        const cid = String(msg.cid || "").slice(0, 64);
        const isGroup = await this.isGroupMember(info.uid, msg.to);
        if (isGroup) {
          const members = await this.groupMemberIds(msg.to);
          for (const uid of members) {
            if (uid === info.uid) continue;
            if (!this.sendToUser(uid, { type: "file-cancel", from: info.uid, to: msg.to, cid })) {
              await this.dropMedia(uid, cid);
            }
          }
          return;
        }
        const delivered = this.sendToUser(msg.to, { type: "file-cancel", from: info.uid, to: msg.to, cid });
        if (!delivered) await this.dropMedia(msg.to, cid);
        return;
      }

      default:
        this.send(ws, { type: "error", code: "unknown_type", message: String(msg.type).slice(0, 32) });
    }
  }
}
