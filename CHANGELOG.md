# 更新日志

## v2.0
- 首个安卓原生版本：单页深色 UI，105 KB
- 智能导入（粘贴 / 剪贴板 / 文件 / 系统分享），多网关自动分组，噪声链接自动剔除
- 三协议自动适配：`chat/completions` → `responses` → `anthropic messages`
- 并发引擎：OkHttp 连接池 + HTTP/2 复用，1~32 并发可调，可随时停止
- 8 种导出格式（JSON / env / Claude Code settings / Codex toml / providers / CSV / url----key / Markdown）
- 模型测速、清理不可用模型、整库备份与还原
- 38 项逻辑测试

## v1.0（网页版）
- 原型：`index.html`，单文件浏览器版本
