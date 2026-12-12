# UI 自测（Robolectric，不需要模拟器）

真机同款流程在 JVM 里跑：加载布局 → 真实点击 → measure/layout → 渲染 PNG。

```bash
bash tools/humantest/dl.sh     # 一次性下载 27 个 jar（约 460 MB）
bash tools/build.sh            # 先生成一个 base.apk 供资源加载
bash tools/humantest/run.sh    # 11 个 UI 测试 + 截图输出到 shots/
```

测试内容：
- `UiTest` — 列表结构、网关卡片、展开密钥、分段切到「模型」、5 个筛选 chip、显示明文、排序循环、空状态
- `LayoutTest` — measure+layout 之后逐控件检查可见性/零尺寸/越界，FAB 与底部导航是否重叠
- `DeviceTest` — 360dp 小屏下文本是否被裁、导出/设置/帮助/导入/更多 五个弹层能否铺开
- `ShotTest` — `GraphicsMode.NATIVE` 真实渲染成 PNG（`shots/*.png`）

需要：JDK 11+、Android SDK platform 34 的 `android.jar`（`run.sh` 里 `AJ=` 可改）。
