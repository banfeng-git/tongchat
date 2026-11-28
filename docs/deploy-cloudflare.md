# 部署到 Cloudflare

本项目由三部分组成：Cloudflare Pages（后台页面 + HTTP API）、relay Worker（WebSocket 中转 + Durable Object）、D1（账号/好友/申请）、KV（登录态/限流）。

## 0. 前置

- Cloudflare 账号（免费套餐可用，Durable Object 需使用 SQLite 迁移）
- Node.js 18+
- 安装依赖：

```bash
git clone https://github.com/<your-name>/tongchat.git
cd tongchat
cd site && npm install && cd ..
cd relay-worker && npm install && cd ..
```

## 1. 一键脚本（推荐）

脚本会创建 KV、D1，自动把资源 ID 写进两个 `wrangler.toml`，建表并依次部署 relay 和 Pages。

```bash
export CLOUDFLARE_API_TOKEN="你的 Cloudflare API Token"
export ADMIN_USERNAME="admin"
export ADMIN_PASSWORD="换成一个强密码"
export RELAY_ADMIN_KEY="$(openssl rand -hex 24)"

bash scripts/deploy-cloudflare.sh
```

API Token 至少需要 `Pages:Edit`、`Workers:Edit`、`D1:Edit`、`KV:Edit` 权限。也可以不用 Token，先执行 `npx wrangler login`，再运行脚本。

部署完成后：

- 后台：`https://<Pages 项目名>.pages.dev`
- 首次用 `ADMIN_USERNAME` / `ADMIN_PASSWORD` 登录后台或 App，系统会自动创建管理员账号
- relay 地址：`https://<relay Worker 名>.<你的子域>.workers.dev`

## 2. 手动部署

### 2.1 创建 KV 与 D1

```bash
npx wrangler kv namespace create tongchat-kv
npx wrangler d1 create tongchat-db
```

把返回的 `id` 和 `database_id` 分别填入：

- `site/wrangler.toml`
- `relay-worker/wrangler.toml`

两个部署单元必须共用同一个 KV 和 D1。

### 2.2 建表

```bash
cd site
npx wrangler d1 execute tongchat-db --remote --file=./schema.sql
```

### 2.3 部署 relay

```bash
cd relay-worker
npx wrangler secret put ADMIN_KEY    # 与后面的 RELAY_ADMIN_KEY 保持一致
npx wrangler deploy
```

> 免费套餐的 Durable Object 必须使用 `new_sqlite_classes`，仓库里的迁移配置已经写好；改成 `new_classes` 会报 10097。

### 2.4 部署 Pages

```bash
cd site
npx wrangler pages project create tongchat --production-branch main

npx wrangler pages secret put ADMIN_USERNAME --project-name tongchat
npx wrangler pages secret put ADMIN_PASSWORD --project-name tongchat
npx wrangler pages secret put RELAY_ADMIN_KEY --project-name tongchat

npx wrangler pages deploy public --project-name tongchat --branch main
```

`RELAY_ADMIN_KEY` 必须与 relay 的 `ADMIN_KEY` 相同，否则后台清理/踢人接口会 401。

### 2.5 让 App 连上

App 已内置多个候选地址，启动时自动选可用且最快的；不需要在 App 里填服务器地址。自建服务时用 `-PTONGCHAT_SERVERS="https://你的域名"` 重新构建 APK。默认走同源 `/api/ws`，不需要额外配 relay 地址。

如果想让 App 直连 relay，在 `site/wrangler.toml` 中设置：

```toml
[vars]
RELAY_WS_URL = "wss://<relay 域名>/ws"
```

然后重新部署 Pages。App 会从 `/api/config` 读取 `relayUrl`。

## 3. 本地开发

```bash
# 终端 A
cd relay-worker
printf 'ADMIN_KEY=local-admin-key\n' > .dev.vars
npx wrangler dev --port 8790 --persist-to ../.devstate

# 终端 B
cd site
printf 'ADMIN_USERNAME=root\nADMIN_PASSWORD=root123456\nRELAY_ADMIN_KEY=local-admin-key\n' > .dev.vars
npx wrangler d1 execute tongchat-db --local --persist-to ../.devstate --file=./schema.sql
npx wrangler pages dev public --port 8788 --persist-to ../.devstate
```

- 后台：`http://localhost:8788`（root / root123456）
- 模拟器 App：用 `./gradlew assembleDebug -PTONGCHAT_SERVERS="http://10.0.2.2:8788"` 构建
- 真机：候选地址改成电脑局域网 IP，且手机与电脑同一网络

## 4. 常见问题

- **App 一直“未连接”**：先确认 `/api/config` 能访问，再确认 relay 的 `ADMIN_KEY` 与 Pages 的 `RELAY_ADMIN_KEY` 一致。
- **登录提示会话失效**：同一账号只保留最新一个登录态，另一台设备登录会踢掉旧 token。
- **D1 报 no such table**：重新执行 2.2 的建表命令，注意加 `--remote`。
- **Pages 部署成功但后台 404**：确认 `pages_build_output_dir = "public"`，部署命令带 `public`。
