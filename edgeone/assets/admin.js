const TOKEN_KEY = "cloudchat.adminToken";
let token = localStorage.getItem(TOKEN_KEY) || "";
let page = 1;
let limit = 20;
let total = 0;
let query = "";
let statusFilter = "";
let refreshTimer = null;

const $ = (sel) => document.querySelector(sel);
const $$ = (sel) => Array.from(document.querySelectorAll(sel));

function setToken(value) {
  token = value || "";
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

let toastTimer = null;
function toast(text) {
  const el = $("#toast");
  el.textContent = text;
  el.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 2600);
}

async function req(path, { method = "GET", body } = {}) {
  const headers = {};
  if (body !== undefined) headers["content-type"] = "application/json";
  if (token) headers["authorization"] = `Bearer ${token}`;
  const res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  let data = {};
  if (text) {
    try {
      data = JSON.parse(text);
    } catch (_) {
      data = { error: text };
    }
  }
  if (!res.ok) {
    const err = new Error(data.error || `请求失败（${res.status}）`);
    err.status = res.status;
    throw err;
  }
  return data;
}

const fmtTime = (ts) => {
  if (!ts) return "—";
  const d = new Date(ts);
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

/* ---------------------------------- 登录 ---------------------------------- */

function showLogin(message) {
  $("#dashView").classList.add("hidden");
  $("#loginView").classList.remove("hidden");
  if (message) $("#loginError").textContent = message;
}

async function login() {
  const username = $("#adminUser").value.trim().toLowerCase();
  const password = $("#adminPass").value;
  $("#loginError").textContent = "";
  if (!username || !password) {
    $("#loginError").textContent = "请输入账号和密码";
    return;
  }
  const btn = $("#loginBtn");
  btn.disabled = true;
  try {
    const data = await req("/api/auth/login", { method: "POST", body: { username, password } });
    if (!data.user || data.user.role !== "admin") {
      setToken("");
      $("#loginError").textContent = "该账号没有管理员权限";
      return;
    }
    setToken(data.token);
    $("#adminName").textContent = `${data.user.displayName || data.user.username}（${data.user.username}）`;
    showDashboard();
  } catch (err) {
    $("#loginError").textContent = err.message;
  } finally {
    btn.disabled = false;
  }
}

function showDashboard() {
  $("#loginView").classList.add("hidden");
  $("#dashView").classList.remove("hidden");
  refreshAll();
  if (refreshTimer) clearInterval(refreshTimer);
  refreshTimer = setInterval(() => {
    if (!$("#dashView").classList.contains("hidden")) loadStats().catch(() => {});
  }, 20000);
}

/* ---------------------------------- 概览 ---------------------------------- */

function statCard(label, value, hint) {
  const card = document.createElement("div");
  card.className = "card";
  const small = document.createElement("small");
  small.textContent = label;
  const b = document.createElement("b");
  b.textContent = value;
  card.append(small, b);
  if (hint) {
    const h = document.createElement("div");
    h.className = "hint";
    h.textContent = hint;
    card.append(h);
  }
  return card;
}

async function loadStats() {
  const stats = await req("/api/admin/stats");
  const cards = $("#statCards");
  cards.innerHTML = "";
  const db = stats.database || {};
  const kv = stats.kv || {};
  const relay = stats.relay || {};

  cards.append(
    statCard("用户总数", db.users ?? "—", `正常 ${db.activeUsers ?? 0} · 封禁 ${db.bannedUsers ?? 0}`),
    statCard("在线连接", relay.connections ?? 0, `在线用户 ${relay.users ?? 0} 人 · 纯内存`),
    statCard("登录会话 (KV)", kv.sessions ?? 0, "sess:* 键数量"),
    statCard("好友关系", db.friends ?? 0, "D1 friends 表"),
    statCard("待处理申请", db.pendingRequests ?? 0, `累计 ${db.totalRequests ?? 0} 条`),
    statCard("管理员", db.admins ?? 0, "role=admin")
  );
}

/* ---------------------------------- 注册开关 ------------------------------ */

async function loadSettings() {
  const data = await req("/api/admin/settings");
  const el = $("#allowRegister");
  el.checked = !!data.allowRegister;
  $("#registerState").textContent = data.allowRegister
    ? "当前状态：允许注册"
    : "当前状态：已关闭注册，新用户无法注册";
}

async function saveRegisterSwitch(enabled) {
  await req("/api/admin/settings", { method: "PATCH", body: { allowRegister: enabled } });
  toast(enabled ? "已开启注册" : "已关闭注册");
  await loadSettings();
}

/* ---------------------------------- 用户 ---------------------------------- */

function userRow(u) {
  const tr = document.createElement("tr");

  const userCell = document.createElement("td");
  const wrap = document.createElement("div");
  wrap.className = "u";
  const ava = document.createElement("span");
  ava.className = "ava";
  ava.textContent = (u.avatar || "🙂").startsWith("preset:") ? "二次元" : (u.avatar || "🙂");
  const meta = document.createElement("div");
  const name = document.createElement("b");
  name.textContent = u.displayName || u.username;
  const sub = document.createElement("small");
  sub.textContent = `@${u.username} · ID ${u.publicId || "-"}`;
  meta.append(name, sub);
  wrap.append(ava, meta);
  userCell.append(wrap);

  const roleCell = document.createElement("td");
  const roleTag = document.createElement("span");
  roleTag.className = `tag${u.role === "admin" ? " admin" : ""}`;
  roleTag.textContent = u.role === "admin" ? "管理员" : "普通用户";
  roleCell.append(roleTag);

  const statusCell = document.createElement("td");
  const statusTag = document.createElement("span");
  statusTag.className = `tag ${u.status === "active" ? "ok" : "bad"}`;
  statusTag.textContent = u.status === "active" ? "正常" : "已封禁";
  statusCell.append(statusTag);

  const friendCell = document.createElement("td");
  friendCell.textContent = String(u.friendCount ?? 0);

  const createdCell = document.createElement("td");
  createdCell.textContent = fmtTime(u.createdAt);

  const loginCell = document.createElement("td");
  loginCell.textContent = fmtTime(u.lastLoginAt);

  const actionCell = document.createElement("td");
  const actions = document.createElement("div");
  actions.className = "row-actions";

  const toggleBan = document.createElement("button");
  toggleBan.textContent = u.status === "active" ? "封禁" : "解封";
  toggleBan.addEventListener("click", () => patchUser(u.id, { status: u.status === "active" ? "banned" : "active" }));

  const toggleRole = document.createElement("button");
  toggleRole.textContent = u.role === "admin" ? "取消管理员" : "设为管理员";
  toggleRole.addEventListener("click", () => patchUser(u.id, { role: u.role === "admin" ? "user" : "admin" }));

  const resetPass = document.createElement("button");
  resetPass.textContent = "改密码";
  resetPass.addEventListener("click", () => resetUserPassword(u));

  const del = document.createElement("button");
  del.className = "del";
  del.textContent = "删除";
  del.addEventListener("click", () => removeUser(u));

  actions.append(toggleBan, toggleRole, resetPass, del);
  actionCell.append(actions);

  tr.append(userCell, roleCell, statusCell, friendCell, createdCell, loginCell, actionCell);
  return tr;
}

async function loadUsers() {
  const rows = $("#userRows");
  rows.innerHTML = "";
  $("#tableEmpty").classList.add("hidden");

  try {
    const data = await req(
      `/api/admin/users?page=${page}&limit=${limit}&q=${encodeURIComponent(query)}&status=${statusFilter}`
    );
    total = data.total || 0;
    const users = data.users || [];
    if (!users.length) {
      $("#tableEmpty").classList.remove("hidden");
      $("#tableEmpty").textContent = page === 1 ? "没有匹配的用户" : "这一页没有数据";
    }
    users.forEach((u) => rows.append(userRow(u)));
    const pages = Math.max(1, Math.ceil(total / limit));
    $("#pageInfo").textContent = `第 ${page} / ${pages} 页 · 共 ${total} 人`;
    $("#prevPage").disabled = page <= 1;
    $("#nextPage").disabled = page >= pages;
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

async function patchUser(id, payload) {
  try {
    await req(`/api/admin/users/${encodeURIComponent(id)}`, { method: "PATCH", body: payload });
    toast("已更新");
    loadUsers();
    loadStats();
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

async function removeUser(u) {
  const label = u.displayName || u.username;
  if (!window.confirm(`确定删除用户「${label}」？\n会同时删除其好友关系、好友申请，并断开其在线连接，操作不可恢复。`)) return;
  try {
    await req(`/api/admin/users/${encodeURIComponent(u.id)}`, { method: "DELETE" });
    toast("用户已删除");
    loadUsers();
    loadStats();
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

async function resetUserPassword(u) {
  const label = u.displayName || u.username;
  const pass = window.prompt(`为「${label}」设置新密码（6-64 位）\n保存后该用户所有登录设备会退出。`, "");
  if (pass === null) return;
  if (pass.length < 6 || pass.length > 64) {
    toast("密码长度需为 6-64 位");
    return;
  }
  try {
    const data = await req(`/api/admin/users/${encodeURIComponent(u.id)}`, { method: "PATCH", body: { password: pass } });
    toast(`密码已重置，已退出 ${data.sessionsClosed || 0} 个登录会话`);
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

async function changeOwnPassword() {
  const oldPassword = window.prompt("请输入当前管理员密码：", "");
  if (oldPassword === null) return;
  const newPassword = window.prompt("请输入新密码（6-64 位）：", "");
  if (newPassword === null) return;
  if (newPassword.length < 6 || newPassword.length > 64) {
    toast("新密码长度需为 6-64 位");
    return;
  }
  try {
    await req("/api/auth/password", { method: "POST", body: { oldPassword, newPassword } });
    toast("密码已修改，其他设备的登录已失效");
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

/* ---------------------------------- 新增用户 ------------------------------ */

function openUserModal() {
  $("#newUsername").value = "";
  $("#newDisplayName").value = "";
  $("#newPassword").value = "";
  $("#userModalError").textContent = "";
  $("#userModal").classList.remove("hidden");
  $("#newUsername").focus();
}

function closeUserModal() {
  $("#userModal").classList.add("hidden");
}

async function createUser() {
  const username = $("#newUsername").value.trim().toLowerCase();
  const displayName = $("#newDisplayName").value.trim();
  const password = $("#newPassword").value;
  $("#userModalError").textContent = "";
  if (!username || !password) {
    $("#userModalError").textContent = "账号和初始密码必填";
    return;
  }
  const btn = $("#saveUserBtn");
  btn.disabled = true;
  try {
    await req("/api/admin/users", { method: "POST", body: { username, password, displayName } });
    toast("用户已创建");
    closeUserModal();
    loadUsers();
    loadStats();
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    $("#userModalError").textContent = err.message;
  } finally {
    btn.disabled = false;
  }
}

/* ---------------------------------- 清理 ---------------------------------- */

async function purge(target) {
  const labels = {
    sessions: "清理全部登录会话（所有用户需重新登录）",
    ratelimit: "清理登录限流计数",
    connections: "断开全部在线连接，释放中转服务内存",
    all: "一键清理：登录会话 + 限流计数 + 在线连接",
  };
  if (!window.confirm(`${labels[target]}，确定继续？`)) return;

  const el = $("#purgeResult");
  el.textContent = "执行中…";
  try {
    const data = await req("/api/admin/purge", { method: "POST", body: { targets: [target] } });
    const freed = data.freed || {};
    const before = data.before?.connections ?? "—";
    const after = data.after?.connections ?? "—";
    el.textContent = `完成：清理会话 ${freed.sessions || 0} 个、限流键 ${freed.rateLimits || 0} 个、断开连接 ${
      freed.connections || 0
    } 个；在线连接 ${before} → ${after}。`;
    toast("清理完成");
    loadStats();
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    el.textContent = err.message;
  }
}

/* ---------------------------------- 事件 ---------------------------------- */

function handleUnauthorized() {
  setToken("");
  if (refreshTimer) clearInterval(refreshTimer);
  refreshTimer = null;
  showLogin("登录已失效，请重新登录");
}

async function refreshAll() {
  try {
    await loadSettings();
    await loadStats();
    await loadUsers();
  } catch (err) {
    if (err.status === 401) return handleUnauthorized();
    toast(err.message);
  }
}

function bindEvents() {
  $("#loginBtn").addEventListener("click", login);
  $("#adminPass").addEventListener("keydown", (e) => {
    if (e.key === "Enter") login();
  });
  $("#adminUser").addEventListener("keydown", (e) => {
    if (e.key === "Enter") login();
  });

  $("#logoutBtn").addEventListener("click", async () => {
    await req("/api/auth/logout", { method: "POST" }).catch(() => {});
    setToken("");
    if (refreshTimer) clearInterval(refreshTimer);
    refreshTimer = null;
    showLogin("已退出");
  });

  $("#refreshBtn").addEventListener("click", refreshAll);
  $("#changePasswordBtn").addEventListener("click", changeOwnPassword);
  $("#addUserBtn").addEventListener("click", openUserModal);
  $("#cancelUserBtn").addEventListener("click", closeUserModal);
  $("#saveUserBtn").addEventListener("click", createUser);
  $("#userModal").addEventListener("click", (e) => {
    if (e.target === $("#userModal")) closeUserModal();
  });
  $("#newPassword").addEventListener("keydown", (e) => {
    if (e.key === "Enter") createUser();
  });

  $("#allowRegister").addEventListener("change", async (e) => {
    const enabled = e.target.checked;
    if (!window.confirm(enabled ? "允许新用户注册？" : "关闭注册？关闭后新用户将无法注册。")) {
      e.target.checked = !enabled;
      return;
    }
    e.target.disabled = true;
    try {
      await saveRegisterSwitch(enabled);
    } catch (err) {
      e.target.checked = !enabled;
      if (err.status === 401) return handleUnauthorized();
      toast(err.message);
    } finally {
      e.target.disabled = false;
    }
  });

  $("#searchBtn").addEventListener("click", () => {
    query = $("#userQuery").value.trim();
    statusFilter = $("#statusFilter").value;
    page = 1;
    loadUsers();
  });
  $("#userQuery").addEventListener("keydown", (e) => {
    if (e.key === "Enter") $("#searchBtn").click();
  });
  $("#statusFilter").addEventListener("change", () => $("#searchBtn").click());

  $("#prevPage").addEventListener("click", () => {
    if (page > 1) {
      page -= 1;
      loadUsers();
    }
  });
  $("#nextPage").addEventListener("click", () => {
    page += 1;
    loadUsers();
  });

  $$(".purge").forEach((btn) => {
    btn.addEventListener("click", () => purge(btn.dataset.target));
  });
}

async function boot() {
  bindEvents();

  const legacy = localStorage.getItem("cloudchat.token") || "";
  if (!token && legacy) setToken(legacy);

  if (!token) {
    showLogin();
    return;
  }

  try {
    const data = await req("/api/auth/me");
    if (!data.user || data.user.role !== "admin") {
      setToken("");
      showLogin("该账号没有管理员权限");
      return;
    }
    $("#adminName").textContent = `${data.user.displayName || data.user.username}（${data.user.username}）`;
    showDashboard();
  } catch (_) {
    setToken("");
    showLogin();
  }
}

boot();
