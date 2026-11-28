# WebSocket 协议

全部为 JSON 文本帧，客户端 ↔ relay 直连；媒体按 32KB 分片，base64 编码后放在 `data` 字段。

## 客户端 → 服务端

```json
{"type":"watch","ids":["friendId"]}
{"type":"msg","to":"friendId","msg":{"id":"...","kind":"text|emoji","text":"..."}}
{"type":"file-start","to":"friendId","cid":"...","kind":"image|voice|video|file","name":"...","mime":"...","size":123,"total":4,"width":0,"height":0,"duration":0}
{"type":"file-chunk","to":"friendId","cid":"...","seq":0,"data":"base64..."}
{"type":"file-end","to":"friendId","cid":"..."}
{"type":"file-cancel","to":"friendId","cid":"..."}
{"type":"typing","to":"friendId","on":true}
{"type":"ping"}
```

## 服务端 → 客户端

- `ready`
- `presence-init`
- `presence`
- `msg`
- `file-start` / `file-chunk` / `file-end` / `file-cancel`
- `undelivered`
- `typing`
- `error`，`code` 可能是 `not_friend`、`rate_limited`
- `kicked`
- `pong`

## relay 做什么

1. 校验 token：KV `sess:<token>`
2. 校验双方是好友：D1 查询 + 60s 内存缓存
3. 转发帧给对端在线连接
4. 对端离线时暂存文本/小媒体，上线补发后删除

分片本身不在服务端缓存，只在接收端按 `cid` 重组。
