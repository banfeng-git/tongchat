#!/usr/bin/env bash
# 把 site/public 的静态页同步到 edgeone/，保留 edge-functions。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
cp -r site/public/. edgeone/
echo "edgeone/ 已同步 site/public"
