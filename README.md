# 网关密钥管家 v2.0（Android）

把你原来那个网页版「AI 模型可用性测试」做成了**原生安卓 App**：更快的并发探测、原生文件导入导出、
自动识别任意文本里的网关地址和密钥、8 种格式一键复制到其它 app。

* 安装包：`GatewayKeyManager-v2.0.apk`（105 KB，深色主题，Android 7.0+，已签名，可直接安装）
* 源码：`ApiGatewayTool/`（纯 Java + 原生 View，无 Gradle，3 秒出包）

---

## 相比网页版做了什么

| 项目 | 网页版 (index.html) | 本 App v2.0 |
|---|---|---|
| 运行环境 | 浏览器，标签页切走就被限制 | 原生 App，后台也能跑 |
| 网络 | `fetch`，同域名并发受限、连接不复用 | OkHttp + 连接池 + HTTP/2 多路复用，**一次 TCP 握手跑完全部请求** |
| 并发 | 固定 8 | 1~32 可调，信号量精确控制，边测边刷新 UI（限流 6 次/秒，不卡） |
| 协议 | 只认 `chat/completions`，Responses-only 网关（如 omniai）永远失败 | **自动切换** `chat/completions` → `responses` → `anthropic messages`，探测成功后记住 |
| 失败判定 | 只看 HTTP 码 | 区分 认证失败 / 限流 / 额度 / 模型下架 / Cloudflare 拦截 / 协议不符 / DNS / TLS / 超时 |
| 导入 | 只能粘贴文本 | 粘贴 / **一键读剪贴板** / **选本地文件** / **从别的 app 分享进来** |
| 识别 | 单网关 + 平铺密钥 | 多网关自动分组配对、schema/图片/仓库等噪声链接自动剔除、`OPENAI_API_KEY` 这类字段也能识别 |
| 导出 | 只有一种 JSON，写死到剪贴板 | **8 种格式**，点一下复制，或存成文件 |
| 数据 | localStorage（清缓存就没了） | 应用私有 JSON + 原子写入 + 4 秒自动保存，可整库备份/还原 |
| 测速 | 只能测全部 | 单密钥重测、单网关测速、全部测速、手动补模型、一键清理不可用模型 |

## 效率对比（同一批密钥 / 同一网络）

* 网页版：每 8 个并发一轮，每个请求独立建连，20 个密钥 × 30 个模型 ≈ 数分钟，且页面会卡。
* App：48 线程池 + 32 连接复用，默认并发 8（可调到 32）：
  * 20 个密钥探活：**瞬时完成**（实测 4 个网关 / 混合超时场景 < 2 秒）
  * 单网关模型测速（30 个模型）：取决于上游，并发 8 时约 30~60 秒，并发 32 时约 10~20 秒
* 协议自动适配避免了"整组密钥全红"的假失败（这是网页版最大的坑）。

## 功能清单

**导入（三入口，全部自动识别）**
- 点 `＋导入`：自动读取剪贴板，粘贴即用；点 `识别并预览` 可看到分组结果、逐条勾选
- 长按 `导入` 或导入面板里的 `选择文件`：从手机存储选 `.json/.txt/.toml/.md`
- 在微信/浏览器/记事本里选中文本 → 分享到「网关密钥管家」

自动识别的内容：
```
{ "env": { "ANTHROPIC_BASE_URL": "https://api.keyruo.com",
           "ANTHROPIC_AUTH_TOKEN": "sk-..." } }      → 1 网关 + 1 密钥

export ANTHROPIC_BASE_URL="https://sub.omniai.cc/v1"  → 自动成组
export ANTHROPIC_AUTH_TOKEN="sk-..."

[model_providers.OpenAI]                              → 识别 base_url 与模型
base_url = "https://sub.omniai.cc/v1"

网关1：https://a.com/v1  密钥：sk-aaa... sk-bbb...    → 按上下文就近配对
网关2：https://b.com/v1  密钥：sk-ccc...
```
识别键支持：`sk-`、`sk-proj-`、`nvapi-`、`gsk_`、`hf_`、`fk-`、`r8_`、`AIza`、`xai-`、`Bearer xxx`、
`密钥：xxx`、`key=xxx`、JSON 字段（含 `OPENAI_API_KEY`），以及没有前缀的长随机串兜底。
网址会自动规范化：去掉 `/chat/completions`、`/models` 等后缀，补 `/v1`，剔除 schema / 图片 / 仓库链接。

**检测**
- `一键全部检测`：所有网关所有密钥并发探活，进度条 + 实时结果，随时点「停止」
- 每个密钥：⚡ 单独重测、⧉ 一键复制、点密钥值弹菜单（编辑/删除）
- 状态三色：**可用**（绿）/ **受限**（黄：限流、额度、协议不符）/ **不可用**（红），附延迟与原因
- 网关 ⋮ 菜单：改协议（自动/chat/responses/anthropic）、拉模型、测全组、导出、删除

**模型**
- 拉取列表（自动挑最健康的那把 key 去拉）
- `⚡ 测速全部模型`：结果带延迟与颜色，长按看详情（HTTP 码、失败原因）
- `复制可用模型`、`＋ 模型` 手动补、`清理不可用` 一键删掉测出来的死模型

**导出（点一下即复制；也可存成文件）**
1. 通用 JSON 数组（`key + base_url`，可再导回本 App / 各种中转站脚本）
2. `export` 环境变量（Claude Code、Python、Node、shell）
3. Claude Code `settings.json`
4. Codex `config.toml`（`model_providers` 段，含 `wire_api = "responses"`）
5. CC-Switch / 网关 `providers` 数组
6. CSV 表格
7. 纯文本 `url----key`（一行一个，方便再导回来）
8. Markdown 清单 · 可用模型清单

导出时可勾选「只导出可用密钥」，可只导某几个网关。

**设置**：并发数（1~32 滑块）、超时秒数、是否用 `/models` 快速探活、导入后是否自动检测。

## 安装

1. 把 `GatewayKeyManager-v2.0.apk` 传到手机（微信文件传输 / 数据线 / 网盘都行）
2. 点击安装，允许「安装未知来源应用」
3. 打开 → 点 `＋导入`，直接从剪贴板粘贴（首次会提示读取剪贴板）

> 已用 debug 证书签名；如需上架或长期更新，把 `tools/build.sh` 里的 keystore 换成你自己的即可。

## 自己改 / 重新打包

```bash
export ANDROID_HOME=/path/to/android-sdk     # 需 build-tools + platform
bash ApiGatewayTool/tests/run-tests.sh       # 逻辑测试，~1 秒，38 项
bash ApiGatewayTool/tools/build.sh           # 出包，~6 秒
# 产物：ApiGatewayTool/build/GatewayKeyManager.apk
```

代码结构：

```
src/com/gw/app/
  Model.java        数据结构 + JSON 序列化（Provider / Key / Ping / Settings / Store）
  SmartParser.java  智能识别：URL 规范化/名称推导/密钥提取/多网关配对/JSON 解析
  Net.java          OkHttp 网络层：探活、模型列表、三协议自动适配的模型测速
  Engine.java       并发引擎：线程池 + 信号量 + 可取消 + 主线程回调
  Exporter.java     8 种导出格式
  App.java          全局状态 + 原子持久化
  MainActivity.java 单页 UI（纯代码构建视图，零 XML 布局）
  ui/               配色/字体/按钮/对话框/导入面板/导出面板/分享
tests/              不需要模拟器的逻辑测试
tools/build.sh      aapt2 → javac → d8 → zip → zipalign → apksigner
```

## 已验证

* 逻辑测试 38 项全过（URL 规范化、剪贴板文本识别、多网关分组、JSON 导入、8 种导出、存储往返）
* 真实网关实测：
  * `api.keyruo.com` → 可用，模型 `gpt-6.1-sol` 走 chat/completions 正常
  * `sub.omniai.cc` → `/models` 正常，但只支持 **Responses API**；App 自动切换协议后测速通过
  * 无效 key → 正确判定「认证失败 401」；错误域名 → 「域名解析失败」
* APK：`aapt2 badging` 正常、`apksigner verify` 通过、`dexdump` 可解析
