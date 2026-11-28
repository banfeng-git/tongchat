# 通聊 TongChat

原生安卓即时通信 App，配套 Cloudflare Pages 后台与 WebSocket 中转服务。

- 安卓端：Java + OkHttp WebSocket + Material 3
- 服务端：Cloudflare Pages Functions + D1 + KV
- 实时中转：Cloudflare Worker + Durable Object
- 网页端：只有后台管理，不提供聊天界面
- 可选接入：EdgeOne 国际版作为第二入口

> 演示环境：<https://tongchat.pages.dev>（仅后台）  
> 安卓安装包：见 [GitHub Releases](https://github.com/banfeng-git/tongchat/releases/latest)  
> 开源协议：[MIT](LICENSE)

![后台管理](screenshots/admin.png)

## 功能

**聊天**

- 文字、Emoji、图片、语音、视频、任意文件
- 表情键盘（最近使用 / 超级表情 / 小黄脸）
- 按住说话，上滑取消；语音点击播放
- 图片全屏查看、双指缩放、拖动、双击放大
- 视频 App 内播放，可保存到手机「下载」目录
- 链接卡片，App 内 WebView 打开
- 消息转发、输入中提示、已发送/未送达状态
- 对方离线时，文本/表情和 ≤4MB 媒体由 relay 临时暂存，上线后补发

**账号与好友**

- 注册、登录、自动登录、修改密码
- 8 位公开用户 ID，可按 ID 搜索加好友
- 好友申请、通过/拒绝、删除，WebSocket 实时同步
- 好友备注（仅自己可见）
- 8 个内置二次元头像
- 同一账号只保留最新一个登录态

**本地优先**

- 聊天记录只存手机私有目录：`filesDir/history/<用户id>/history.json`
- 媒体原文件在同目录 `media/`
- 关闭系统云备份（`allowBackup=false`）
- 已登录启动直接进入消息页，本地资料/好友/历史先渲染，token 后台校验
- 好友缓存缺失时，用本地聊天记录补出临时联系人

**后台**

- 用户统计、搜索、分页
- 封禁/解封、设/撤管理员、删除用户
- 手动新增用户、重置密码
- 注册开关
- 清理登录会话、限流计数、释放中转内存

## 架构

```
安卓 App
   │ HTTPS  /api/auth/*  /api/friends/*  /api/config
   ▼
Cloudflare Pages Functions ── D1（账号/好友/申请）── KV（登录态/限流）
   │ WebSocket（默认同源 /api/ws 代理，也可直连 relay）
   ▼
tongchat-relay Worker ── RelayRoom Durable Object（单 hub）
   · 内存中只有：在线连接表、好友上线关注表、好友校验 60s 缓存
   · 在线时收到帧立即转发；对端离线时文本/小媒体临时写入 DO storage，上线补发后删除
```

Pages 项目不能直接创建 Durable Object，所以 relay 单独部署，Pages 通过 `script_name` 绑定使用。

## 目录

```
tongchat/
├── android/                  # 安卓工程（Android Studio 可直接打开）
│   └── app/src/main/java/com/tongchat/app/
│       ├── AuthActivity.java       # 登录/注册
│       ├── HomeActivity.java       # 消息 / 联系人 / 我的
│       ├── ChatActivity.java       # 聊天、表情、录音、文件
│       ├── Session.java            # 全局会话、好友缓存、收发
│       ├── HistoryStore.java       # 本机历史与媒体持久化
│       ├── RelayClient.java        # WebSocket 重连
│       └── ...
├── site/
│   ├── public/                     # 后台页面
│   ├── functions/api/**            # REST API
│   ├── functions/_lib/             # 共享库
│   ├── schema.sql                  # D1 建表
│   └── wrangler.toml
├── relay-worker/
│   ├── src/index.js                # /ws 鉴权、/stats、/purge、/kick
│   ├── src/relay-room.js           # Durable Object
│   └── wrangler.toml
├── edgeone/                        # EdgeOne 国际版部署目录（可选）
├── scripts/
│   ├── deploy-cloudflare.sh        # 一键创建资源并部署
│   └── build-edgeone.sh            # 同步静态页到 edgeone/
├── docs/
│   ├── deploy-cloudflare.md
│   ├── deploy-edgeone.md
│   └── protocol.md
└── tests/relay-smoke.mjs
```

## 部署服务端

完整步骤见 **[docs/deploy-cloudflare.md](docs/deploy-cloudflare.md)**。

最短路径：

```bash
git clone https://github.com/banfeng-git/tongchat.git
cd tongchat

cd site && npm install && cd ..
cd relay-worker && npm install && cd ..

export CLOUDFLARE_API_TOKEN="你的 Cloudflare API Token"
export ADMIN_USERNAME="admin"
export ADMIN_PASSWORD="换一个强密码"
export RELAY_ADMIN_KEY="$(openssl rand -hex 24)"

bash scripts/deploy-cloudflare.sh
```

脚本会创建 KV、D1，自动写入两个 `wrangler.toml`，执行建表，部署 relay Worker 和 Pages，并设置管理员相关 secrets。

部署后：

- 后台：`https://<Pages 项目名>.pages.dev`
- 首次用 `ADMIN_USERNAME` / `ADMIN_PASSWORD` 登录，系统自动创建管理员
- App 已内置多个服务器地址，启动时自动测速选择，无需手动填写

手动部署、环境变量、常见问题见 `docs/deploy-cloudflare.md`。

### 部署到 EdgeOne（可选）

见 **[docs/deploy-edgeone.md](docs/deploy-edgeone.md)**。当前实现是 EdgeOne 接入 + Cloudflare 后端，不是把 D1 数据整体迁到 EdgeOne。

```bash
npm i -g edgeone
edgeone login
bash scripts/build-edgeone.sh
edgeone makers deploy ./edgeone -n <项目名> -a overseas
```

## 构建安卓 App

环境：JDK 17、Android SDK Platform 34、Build-Tools 34.0.0。

```bash
cd android
echo "sdk.dir=/你的/Android/sdk" > local.properties
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

App 默认内置以下候选地址，启动时并行请求 `/api/config`，选可用且最快的一个：

```text
https://tl.466949.xyz
https://tl.joernal.eu.org
https://tongchat.pages.dev
https://tongchat-edgeone.edgeone.dev
```

自建服务或本地调试时，用 `TONGCHAT_SERVERS` 覆盖候选列表（逗号分隔）：

```bash
./gradlew assembleDebug -PTONGCHAT_SERVERS="https://你的域名"
```

不传则用上面的内置列表。`TONGCHAT_BASE_URL` 只作为首次探测前的兜底地址。

正式发布时在 `android/app/build.gradle` 配 `signingConfigs` 和 keystore，再执行 `./gradlew assembleRelease`。

## 本地开发

```bash
# 终端 A：relay
cd relay-worker
printf 'ADMIN_KEY=local-admin-key\n' > .dev.vars
npx wrangler dev --port 8790 --persist-to ../.devstate

# 终端 B：Pages
cd site
printf 'ADMIN_USERNAME=root\nADMIN_PASSWORD=root123456\nRELAY_ADMIN_KEY=local-admin-key\n' > .dev.vars
npx wrangler d1 execute tongchat-db --local --persist-to ../.devstate --file=./schema.sql
npx wrangler pages dev public --port 8788 --persist-to ../.devstate
```

- 后台：<http://localhost:8788>（root / root123456）
- 模拟器：`./gradlew assembleDebug -PTONGCHAT_SERVERS="http://10.0.2.2:8788"`
- 真机：候选地址改成电脑局域网 IP，手机和电脑同一网络

WebSocket 协议见 **[docs/protocol.md](docs/protocol.md)**。

## 数据边界

| 数据 | 位置 | 说明 |
| --- | --- | --- |
| 账号、昵称、头像、角色、状态 | D1 `users` | 密码只存 PBKDF2-SHA256 摘要 + 盐 |
| 好友关系 | D1 `friends` | `(小 id, 大 id)` 唯一 |
| 好友申请 | D1 `friend_requests` | 接受/拒绝后更新状态 |
| 好友备注 | D1 `friend_remarks` | 只有本人可见 |
| 登录态、限流 | KV | `sess:<token>`、`rl:login:*` |
| 聊天记录 | 手机本机 | 服务端不持久化 |
| 在线连接 | Durable Object 内存 | 进程重启即清空 |
| 离线暂存 | Durable Object storage | 文本 300 条 / 7 天；≤4MB 媒体 10 个；补发后删除 |

服务端不保存聊天正文；媒体走 WebSocket 分片转发，不落 D1/KV。

## 已知限制

- 没有端到端加密；relay 在转发期间可接触明文帧
- 大文件（>4MB）需要双方同时在线
- 单文件 App 侧上限 20MB，服务端上限 64MB
- 单条文字上限 8000 字
- 群聊在 App 层已移除；服务端群表和历史数据仍保留，不再展示
- EdgeOne 免费版默认域名在大陆不可长期直接访问，需要已备案自定义域名

## 验证情况

- 服务端接口、KV/D1、relay WebSocket 均做过线上实测
- 安卓端做过编译、签名、接口级验证；仓库没有真机/模拟器自动化测试
- EdgeOne 国际版做过海外节点实测：首页、`/api/config`、`/api/auth/me`、`/api/friends`、POST 退出登录均返回 200

## License

[MIT](LICENSE)
