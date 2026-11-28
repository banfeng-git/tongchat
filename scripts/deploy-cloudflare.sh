#!/usr/bin/env bash
# 用法：CLOUDFLARE_API_TOKEN=xxx ADMIN_USERNAME=admin ADMIN_PASSWORD=xxx RELAY_ADMIN_KEY=xxx bash scripts/deploy-cloudflare.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WR="$ROOT/site/node_modules/.bin/wrangler"
PROJECT_NAME="${PROJECT_NAME:-tongchat}"
RELAY_NAME="${RELAY_NAME:-tongchat-relay}"
KV_TITLE="${KV_TITLE:-tongchat-kv}"
DB_NAME="${DB_NAME:-tongchat-db}"

: "${CLOUDFLARE_API_TOKEN:?请设置 CLOUDFLARE_API_TOKEN}"
: "${ADMIN_USERNAME:?请设置 ADMIN_USERNAME}"
: "${ADMIN_PASSWORD:?请设置 ADMIN_PASSWORD}"
: "${RELAY_ADMIN_KEY:?请设置 RELAY_ADMIN_KEY}"

cd "$ROOT/site"
echo "== whoami =="
"$WR" whoami

echo "== 创建 KV =="
KV_OUT="$("$WR" kv namespace create "$KV_TITLE" 2>&1)"
echo "$KV_OUT"
KV_ID="$(printf '%s\n' "$KV_OUT" | grep -o 'id = "[^"]*"' | head -n1 | cut -d'"' -f2)"
[ -n "$KV_ID" ] || { echo "无法解析 KV id"; exit 1; }

echo "== 创建 D1 =="
DB_OUT="$("$WR" d1 create "$DB_NAME" 2>&1)"
echo "$DB_OUT"
DB_ID="$(printf '%s\n' "$DB_OUT" | grep -o 'database_id = "[^"]*"' | head -n1 | cut -d'"' -f2)"
[ -n "$DB_ID" ] || { echo "无法解析 D1 database_id"; exit 1; }

echo "== 写入绑定 ID =="
python3 - "$ROOT" "$KV_ID" "$DB_ID" <<'PY'
import sys, pathlib
root, kv, db = sys.argv[1], sys.argv[2], sys.argv[3]
for name in ("site/wrangler.toml", "relay-worker/wrangler.toml"):
    p = pathlib.Path(root) / name
    text = p.read_text(encoding="utf-8")
    text = text.replace("REPLACE_WITH_KV_NAMESPACE_ID", kv).replace("REPLACE_WITH_D1_DATABASE_ID", db)
    p.write_text(text, encoding="utf-8")
    print("updated", p)
PY

echo "== 建表 =="
"$WR" d1 execute "$DB_NAME" --remote --file=./schema.sql

echo "== 部署 relay Worker =="
cd "$ROOT/relay-worker"
printf '%s' "$RELAY_ADMIN_KEY" | "$WR" secret put ADMIN_KEY
"$WR" deploy

echo "== 创建 Pages 项目 =="
cd "$ROOT/site"
"$WR" pages project create "$PROJECT_NAME" --production-branch main || true

echo "== 写入 Pages secrets =="
printf '%s' "$ADMIN_USERNAME" | "$WR" pages secret put ADMIN_USERNAME --project-name "$PROJECT_NAME"
printf '%s' "$ADMIN_PASSWORD" | "$WR" pages secret put ADMIN_PASSWORD --project-name "$PROJECT_NAME"
printf '%s' "$RELAY_ADMIN_KEY" | "$WR" pages secret put RELAY_ADMIN_KEY --project-name "$PROJECT_NAME"

echo "== 部署 Pages =="
"$WR" pages deploy public --project-name "$PROJECT_NAME" --branch main

echo "== 完成 =="
echo "后台: https://$PROJECT_NAME.pages.dev"
echo "管理员: $ADMIN_USERNAME / (你设置的密码)"
