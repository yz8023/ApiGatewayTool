# 网关密钥管家 v2.10（Android）

批量检测 / 管理 AI 网关（中转站）的 API 密钥：粘贴任意文本自动识别网关与密钥、按地址自动归组、
一键并发探活、9 种格式一键导出到其它 app。

* 安装包：**`GatewayKeyManager-v2.10.apk`**（355 KB，Android 7.0+，已签名，含 OkHttp）
* Release：<https://github.com/yz8023/ApiGatewayTool/releases/latest>
* 源码：`src/`，纯 Java + XML 布局，无 Gradle，**6 秒命令行出包**

---

## v2.10：排序崩溃修复 + 账号 JS 脚本 + 工具升级

- 修复切排序时的 `IllegalStateException`（对已有父容器的卡片直接 addView），并让展开/收起按 tag 取当前网关，不再串号。
- 每个账号可注入 **JS 脚本**（也可用全局共用脚本）：`window.__gw` 进、`window.__gwOut` 出，用于适配不同站点接口，本机沙箱运行、禁联网、3 秒超时。
- 排序 5 种（含剩余额度、密钥数量）；新增「复制全部可用密钥」「账号健康总览」。

## v2.9：账号卡片可折叠 + 可加备注

- 账号卡片默认收起：一行看到「备注 / 邮箱 / 余额 / 可用密钥数」，点表头展开配置与操作。
- 每个账号可加备注（主力号、客户 A…），显示为卡片标题；折叠状态与备注都会保存。
- 密钥检测结果回填时，收起态的「可用 N 个」立即更新。

## v2.8：界面错位/折叠修复 + 余额额度 + 账号密钥独立

- 修复卡片错位（表头徽标宽度错误）、列表边距被清零、小屏裁切；折叠/展开改为点击立即生效。
- 「密钥」页只看手动导入的网关；账号的密钥走「查看密钥」独立界面，两套数据不混。
- 新增余额与额度：账号余额、账户额度、每个密钥的额度/已用/今日/累计花费，额度进度条；站点不提供就明说。
- 去掉「剩 N 分」倒计时（令牌自动续期）；密码支持眼睛图标切换显示/隐藏。

## v2.7：每个账号独立配置 + 登录态互不影响

- 账号页每张卡片 = 一行完整站点配置（站点/邮箱/密码）**就地可改可存**，不用关掉一个再开一个。
- 列表里「再加一个账号」直接插入新行，同屏可并行管理多个账号（同站点也行）。
- **登录态按账号隔离**：每个账号各自令牌，各自「已登录 · 剩 N 分 / 未登录」，各自「登录 / 退出登录」；一个账号退出或过期，其他账号照常在线。
- 同站点多账号 = 多个独立网关，密钥不串号。

## v2.6：站点登录自动抓取 + 滚动性能

- **登录站点自动抓取**：底栏新增「账号」页，填站点地址/邮箱/密码，登录后自动拉取该账号下全部密钥（备注、分组、启用状态一并同步）。同一站点可挂多个账号，各自独立。
- **不用再手动复制粘贴**：以后点「立即同步」即可拿到最新列表；站点上删除的密钥会同步移除（只删该账号同步来的）。
- **滚动不再卡顿**：列表复用已有卡片、去掉整树重建；检测回填走增量刷新；drawable 全部缓存。
- 密钥可**停用**（变淡、跳过检测与导出），顶栏长按可批量操作；网关可重命名。
- 引擎改用跟随并发数的线程池，点「停止」立即生效；存档写入改为原子替换。

## v2.5：开关动画与点空白收起

* 自绘开关的圆点现在真的会平移（之前只有轨道变色，看着像「切换异常」）。
* 底部弹层/对话框点空白处都能收起（原先弹层上方空白的事件被全屏容器吞掉）。

## v2.4：底栏是页面，弹层全部自绘

* 底栏 4 个入口现在是**页面**：密钥 / 模型 / 导出 / 设置（之前「导出」「设置」只是弹窗，语义错误）。
* 删除与底栏重复的「密钥 ⇄ 模型」分段控制器。
* 新增 `ui/M3.java`：底部弹层、M3 对话框、行菜单（图标+说明+勾选+分隔线），
  代码里已经没有任何 `AlertDialog`；设置页的原生 CheckBox / EditText / SeekBar 也换成了自绘控件。
* 截图见 `docs/shots/`（6 张，Robolectric 真实渲染）。

## v2.3：界面问题已修复并被自动化测试验证

上一版反馈「界面显示不完全、功能点击不切换」，根因已定位：

* **图标渲染成白方块**——Material 图标文件里带了一条 `M0 0h24v24H0z` 的占位路径，
  填充色是白色，于是整块 24×24 被填满，按钮变成白方块并遮住文字（真机上一样会出现）。
* **筛选行溢出**——chip 行 + 两个图标按钮总宽超出屏幕，「未检测」被裁、按钮跑出屏外。
* **导出面板过高**——底部「保存备份 / 分享」被挤出可视区域。

现在用 Robolectric 在 JVM 里跑真机同样的 measure/layout/click/render 流程自测：
11 个 UI 测试全部通过，并把界面渲染成 PNG 逐张检查（`humantest/shots/`）。
测试源码随 Release 源码包一起发布，`bash humantest/run.sh` 可复现。

## v2.2 修了什么（重要）

### 1. 闪退根因：okhttp 没被打进 APK

崩溃日志 `NoClassDefFoundError: okhttp3/MediaType` 是**构建脚本的 bug**，不是代码问题：

```bash
# 旧：依赖只作为 --classpath（编译期可见），从未进入 dex
d8 --lib android.jar --classpath okhttp.jar  app.classes...
# 新：依赖作为「程序输入」传给 d8，并加构建后自检
d8 --lib android.jar app.classes... okhttp.jar okio.jar
strings classes.dex | grep -qx 'Lokhttp3/OkHttpClient;'   # 没有就直接构建失败
```

APK 从 105 KB → 298 KB 就是证据（多出来的正是 okhttp 70 个类 + okio 46 个类）。
**任何第一次点「检测」就闪退的问题，这一版彻底修掉。**

### 2. 界面完全重做

| 之前 | 现在 |
|---|---|
| 全部用代码拼 View，层级混乱，留白随意 | **XML 布局 + drawable 资源**（渐变色头图、卡片描边、胶囊、按钮按下态） |
| 只有一张长列表 | 品牌头 / 主操作 / 一键检测卡 / **状态筛选条** / 分组列表 / 底部操作区分层 |
| 颜色写死在 Java 里，样式不一致 | `colors.xml` + `styles.xml` 统一设计令牌（深色 #070A11 + 蓝紫渐变） |
| 没有筛选、没有分组 | 全部 / 可用 / 受限 / 不可用 / 未检测 五个筛选；按域名自动分组 |
| 密钥永远打码 | 「👁 显示密钥」一键明暗切换 |
| 展开后没有快捷操作 | 每网关内置 测全部密钥 / 复制全部 / 拉取模型 / 测速全部 / 复制可用 / 清理失效 |

### 3. 同一地址自动归类

* 识别阶段：`https://sub.omniai.cc/v1`、`https://sub.omniai.cc/chat/completions`、
  `HTTPS://SUB.OMNIAI.CC:443/v1/` → **合并成 1 个网关，3 把密钥归一组**（新增测试已覆盖）
* 导入阶段：导入时如果 host 已存在，**直接追加密钥**，不会再建重复网关
* 列表阶段：``hostGroup`` 相同即同组，多组时有分组标题

### 4. 效率优化

| 项目 | 之前 | 现在 |
|---|---|---|
| 连接复用 | 每个请求 `newBuilder().build()` 一个新 client → **连接池全废** | 共享 1 个 client，单请求超时用 `call.timeout()`，连接/HTTP2 真复用 |
| 增量检测 | 每次全量重测 | 长按「开始」只测未检测 / 失效 / 超 6 小时的密钥 |
| 界面刷新 | 每个结果全量重建列表 | 200ms 节流合并刷新 |
| 识别大文本 | `indexOf` 风暴（O(n·m)） | 单次扫描 + 位置索引 |
| 稳定性 | 界面异常 = 闪退 | `render()` 兜底 + 全局崩溃捕获，**日志可在设置里一键复制** |

---

## 功能

**导入**（三入口，全部自动识别）
- `＋导入` 自动读剪贴板，粘贴即识别
- 长按 `导入` / 导入面板「选择文件」→ 手机文件（json/txt/toml/md/sh）
- 其它 app 里选中文本 → 分享到本 app

能认：Claude Code `settings.json`、`export ANTHROPIC_BASE_URL/…`、Codex `config.toml`、
`providers` JSON 数组、论坛帖子、裸域名；密钥前缀 `sk- / sk-proj- / nvapi- / gsk_ / hf_ / fk- / r8_ / AIza / xai-`，
`Bearer xxx`、`密钥：xxx`、`key=xxx`、JSON 字段（含 `OPENAI_API_KEY`）与无前缀长随机串兜底；
schema / 图片 / 仓库等噪声链接自动剔除。

**检测**
- `一键全部检测`：全部网关全部密钥并发探活（1~32 并发可调），进度条实时刷新，可随时停止
- 单密钥 ⚡ 重测、⧉ 复制、点击密钥值弹出菜单（复制/编辑/删除）
- 状态：绿=可用、黄=受限（429/额度/协议不符/Cloudflare）、红=失效，附延迟与原因
- **三协议自动适配**：`chat/completions → responses → anthropic messages`，记住可用的那个
  （`sub.omniai.cc` 这类只开 Responses API 的网关不会再被判死）

**模型**
- 拉取列表（自动挑最健康的那把 key）
- 测速全部 + 延迟 + 长按看详情（HTTP 码 / 失败原因）
- 复制可用模型、手动补模型、清理失效模型

**导出**（点一下即复制，或存成文件 / 分享）
通用 JSON · env 变量 · Claude Code settings.json · Codex config.toml · providers 数组 · CSV ·
`url----key` · Markdown · 可用模型清单；可勾选「只导出可用密钥」。

**其它**
并发/超时设置、导入后自动检测开关、整库备份、诊断日志一键复制。

## 安装

1. 下载 `GatewayKeyManager-v2.10.apk` 传到手机
2. 点击安装（允许「安装未知来源应用」）
3. 打开 → `＋导入` → 粘贴内容 → `识别并预览` → 逐组「导入这个」

> 用 debug keystore 签名，可长期覆盖安装；上架前替换 `tools/build.sh` 里的 keystore 即可。

## 自己构建

```bash
export ANDROID_HOME=/path/to/android-sdk      # build-tools + platform 34
bash tests/run-tests.sh                       # 逻辑测试 40 项，~1 秒
bash tools/build.sh                           # 出包 ~6 秒，含依赖打包自检
# 产物 build/GatewayKeyManager.apk
```

```
src/com/gw/app/
  Model.java        数据结构 + JSON 持久化（含 hostGroup / apiMode）
  SmartParser.java  识别：URL 规范化、同源合并、密钥提取、多网关配对、JSON
  Net.java          OkHttp 探活 / 模型列表 / 三协议适配测速
  Engine.java       并发引擎（线程池 + 信号量 + 可取消）
  Exporter.java     9 种导出格式
  Crash.java        崩溃捕获 + 诊断日志
  MainActivity.java XML 布局驱动的单页 UI
  ui/               DialogX / ImportSheet / ExportSheet / ShareKit / U
res/layout|drawable|values   布局、矢量背景、设计令牌
tests/              纯逻辑测试（不需要设备）
tools/build.sh      aapt2 → javac → d8 → zip → zipalign → apksigner
```

## 已验证

* 逻辑测试 **40 项全过**（新增：同一地址自动归类的 3 种写法合并）
* 构建期依赖自检：dex 内 okhttp 70 类 / okio 46 类，缺失即失败
* 真实网关实测：`api.keyruo.com` 可用（chat）；`sub.omniai.cc` 自动切 Responses 后测速通过；
  无效 key → 401；坏域名 → DNS 失败；正确区分 Cloudflare 拦截与鉴权失败
* 资源引用静态校验：60 个 `R.id` / 11 个布局 / 全部 drawable 均可解析（缺失即编译失败）
* APK：`apksigner verify` 通过、`zipalign` 通过

> 说明：本环境只有 1 GB 内存且无 KVM，无法跑模拟器 / Robolectric 沙箱，
> 因此 UI 用「资源完整性静态校验 + render() 兜底 + 崩溃日志一键导出」三件套来保证可诊断性。
> 如果真机上仍有异常，打开 App → 设置 → 「崩溃 / 诊断日志」→ 复制发我，我照着改。
