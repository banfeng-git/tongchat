-- 通聊 · D1 结构
-- 只存账号/好友这类“用户数据”，聊天内容一律不入库。

CREATE TABLE IF NOT EXISTS users (
  id            TEXT PRIMARY KEY,
  username      TEXT NOT NULL UNIQUE,          -- 登录名（统一小写）
  public_id     TEXT,                          -- 对外展示/搜索的短 ID（8 位数字）
  display_name  TEXT NOT NULL,                 -- 昵称（可中文）
  avatar        TEXT NOT NULL DEFAULT '🙂',    -- 头像 emoji
  password_hash TEXT NOT NULL,
  password_salt TEXT NOT NULL,
  password_iter INTEGER NOT NULL DEFAULT 8000,
  role          TEXT NOT NULL DEFAULT 'user',  -- user | admin
  status        TEXT NOT NULL DEFAULT 'active',-- active | banned
  created_at    INTEGER NOT NULL,
  last_login_at INTEGER NOT NULL DEFAULT 0,
  last_seen_at  INTEGER NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_username ON users (username);
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_public_id ON users (public_id);
CREATE INDEX IF NOT EXISTS idx_users_status ON users (status);

-- 好友关系按 (user_a, user_b) 小 id 在前存储，保证一人一条
CREATE TABLE IF NOT EXISTS friends (
  id         TEXT PRIMARY KEY,
  user_a     TEXT NOT NULL,
  user_b     TEXT NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_friends_pair ON friends (user_a, user_b);
CREATE INDEX IF NOT EXISTS idx_friends_b ON friends (user_b);

CREATE TABLE IF NOT EXISTS friend_requests (
  id         TEXT PRIMARY KEY,
  from_id    TEXT NOT NULL,
  to_id      TEXT NOT NULL,
  message    TEXT NOT NULL DEFAULT '',
  status     TEXT NOT NULL DEFAULT 'pending',  -- pending | accepted | rejected | canceled
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_freq_to ON friend_requests (to_id, status);
CREATE INDEX IF NOT EXISTS idx_freq_from ON friend_requests (from_id, status);

-- 好友备注：每条关系各自一份，owner 给 friend 设置
CREATE TABLE IF NOT EXISTS friend_remarks (
  owner_id   TEXT NOT NULL,
  friend_id  TEXT NOT NULL,
  remark     TEXT NOT NULL DEFAULT '',
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (owner_id, friend_id)
);

-- 群聊：群资料 + 成员关系；聊天内容仍然不落库
CREATE TABLE IF NOT EXISTS chat_groups (
  id         TEXT PRIMARY KEY,
  name       TEXT NOT NULL,
  owner_id   TEXT NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS group_members (
  group_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  joined_at  INTEGER NOT NULL,
  PRIMARY KEY (group_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_group_members_user ON group_members (user_id);
