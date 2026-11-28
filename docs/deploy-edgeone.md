# 部署到 EdgeOne 国际版（可选）

EdgeOne 版本是**接入层**：静态后台和 `/api/*` 由 EdgeOne 托管/转发，数据与 WebSocket 仍在 Cloudflare。适合海外访问或作为 Cloudflare 之外的第二入口；不是把 D1 数据搬到 EdgeOne。

## 1. 前置

- 腾讯云 EdgeOne 账号，已开通 Pages/Makers
- 已按 `docs/deploy-cloudflare.md` 部署好 Cloudflare 后端
- 安装 CLI：

```bash
npm install -g edgeone
edgeone login
edgeone whoami
```

## 2. 构建部署目录

`edgeone/` 里是 EdgeOne 的静态页和 `edge-functions`。`scripts/build-edgeone.sh` 会把 `site/public` 同步进去：

```bash
bash scripts/build-edgeone.sh
```

## 3. 部署

```bash
edgeone makers deploy ./edgeone -n <项目名> -a overseas
```

- `-a overseas`：全球可用区（不含中国大陆）
- 默认域名形如 `https://<项目名>.edgeone.dev`
- 控制台会给出部署详情和临时预览链接

## 4. 访问限制

EdgeOne 免费版默认域名有以下限制：

- 加速区域含中国大陆：默认域名只提供 3 小时有效的预览链接，必须带 `eo_token`，超时 401
- 加速区域不含中国大陆：大陆网络直接访问 401，海外网络可访问
- 要大陆长期稳定访问，需要绑定**已备案的自定义域名**

## 5. 架构说明

- `edgeone/edge-functions/api/[[default]].js` 把 `/api/*` 反代到 `https://tongchat.pages.dev`
- `edgeone/edge-functions/api/config.js` 覆盖 `relayUrl`，让 App 的 WebSocket 继续连 Cloudflare
- 登录态、D1 数据、relay 都仍在 Cloudflare
- 如果以后要完全脱离 Cloudflare，需要把 D1 改成 EdgeOne KV/Blob，并另找 WebSocket 长连接方案；这不是当前仓库的实现

## 6. 绑定自定义域名

在 EdgeOne 控制台项目 → 域名管理中绑定域名，按控制台提示配置 CNAME。含中国大陆加速区必须完成 ICP 备案。
