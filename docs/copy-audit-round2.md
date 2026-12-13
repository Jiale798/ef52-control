# 第二轮 · 文案-命令映射精确审计（增量）

**对象**：`/root/workspace/ef52ctl-dev/app/src`
**上一轮**：`docs/copy-audit.md`（§12 十条 P0）
**方式**：只读，未改任何 `.java`
**快照（important）**：本轮审计期间源码正在被并行修改（`ControlPage` 18:35:33、`EnhancePage` 18:36:31 各改过一次）。本文行号以 2026-12-13 **18:37** 的最终快照为准：

```
aff71d2237a8ad4a174f325b1971c6d9  ui/ControlPage.java     (18:35:33 改动)
263d309bcfcffaef033f5b6db31f1d11  ui/EnhancePage.java   (18:36:31 改动：删除重复的「重置校正」)
ad971142c8a271a326f4b0f4842d66f9  ui/StatusPage.java
8eb1148b665503045245ff2187d5af69  ui/CastPage.java
eeb02e13a9c68164f35103ac76c6f4d7  ui/ToolsPage.java
ec582dfd857afd01eb5031f59351b0ad  MainActivity.java
5bb425f427769e41b75074b8bc55fe2b  CastService.java
3659294122d7f114c965c500f50b1fb9  DisplayTuner.java
```

审计期间发生两次并行改动，均已纳入本文：
- `ControlPage.java`（18:35:33）：**「画面静音（黑屏）」按钮已删、触控板下方整行「返回」已删、滑块默认值 25→30**。
- `EnhancePage.java`（18:36:31）：**「重置校正」整块已删**，「读校正状态」改为整行按钮（`:106-115`），后续行号整体上移约 9 行。

若 Lead 手上的版本早于 18:37，请按文末「附：只读核查命令」重新确认行号。

---

## A. 十条 P0 复验总表

| # | P0 项 | 状态 | 证据（当前行号） |
| --- | --- | --- | --- |
| 1 | CastPage「系统投屏」死按钮 | ✅ 已修 | `CastPage.java:71-79` 真发 `android.settings.CAST_SETTINGS`，catch 后提示「本机没有独立的无线投屏设置页」；按钮改名「系统无线投屏」 |
| 2 | CastPage「可从状态栏停止」谎话 | ✅ 已修 | `CastPage.java:94` 改为「停止投屏请回到本页点「停止投屏」」，与 `CastService.java:406-410`（通知无 action）一致 |
| 3 | 电源键紧贴静音 + 无确认 | ✅ 已修 | `ControlPage.java:273-276` 电源独立整行，`:252-264` `confirmPower()` 二次确认 |
| 4 | EnhancePage 矛盾提示 | ✅ 已修 | `EnhancePage.java:117-122` 新 tip 只说「走 7272 通道 + 变焦调大小」，不再写"不能" |
| 5 | 「精简 17 项」数量错 | ✅ 已修 | `ToolsPage.java:91-94` 用 `PKGS.trim().split("\\s+").length` 动态拼 = 16；hint `:86` 也是 16 |
| 6 | 全局写操作无反馈 | ❌ 未修 | `PageHost.java:35` 仍是 `runPj(label, cmd, params)` 无 sink；`MainActivity.java:290-304` 成功分支只 `log()` |
| 7 | 亮度假「75%」+ 两步操作 | ✅ 已修 | `ControlPage.java:291` 初始「—」；`:295` 滑块；`:307/:310` 50%/100% 刻度；`:298` 拖动静默标「未应用」；`:326-333` 读亮度回填 |
| 8 | 五个数字看不懂 | ⚠️ 部分 | 校正值 ✅（`StatusPage.java:120-123` 用 `verdict()`）；刷新定时单位 ✅（`:456` 独立「小时」）；**画面偏好 35/6 ✗**（`ControlPage.java:377-378`）；**光源时长 ✗**（`StatusPage.java:19`）；**投射距离 ✗**（`:22`） |
| 9 | 「指针归中」不居中 | ✅ 已修 | `ControlPage.java:101-107` 调 `mouse.center()`；`MouseController.java:185-189` 真置 `width/2, height/2` |
| 10 | 重复入口 / FAIL / 单项读取 | ✅ 已修 | FAIL→「读取失败」`StatusPage.java:118`；单项读取卡片已删；触控板「返回」已删；增强页「重置校正」已于 18:36:31 删除，`EnhancePage.java:106-115` 现只剩「读校正状态」整行 |

**结论：7 条已修、3 条需继续（1 未修 + 2 部分）、0 条回退。** 另有 4 处本轮新引入或被改动带出的问题（见 §F）。

---

## B. 未修 / 部分修的逐条核对

### B-1（P0 #6，未修）全局写操作仍然只写日志

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `PageHost.java:35` | `void runPj(String label, String cmd, String params)` | 无成功回调 | 页面无法知道命令成没成，只能 fire-and-forget | 增加重载 `void runPj(String label, String cmd, String params, ResultSink sink)`，默认实现转调旧方法 |
| `MainActivity.java:290-304` | 成功 → `log("✓ label : r [CMD params]")` | — | 结果只进底部 62dp / 默认 2 行日志 | 成功也回调 sink，页面就地显示「✓ 已发送」2 秒 |
| `ControlPage.java:472-476` | `cmd()`：`b.setOnClickListener(v -> host.runPj(label, cmd, params))` | 见 §D 全表 | 这一个工厂方法覆盖了 **21 个按钮**，是"点了没反应"的总根源 | `cmd()` 内接 sink，把结果写到所属卡片标题右侧的小字位（每张卡加一个 `statusText`） |
| `ControlPage.java:317-323` | 「应用亮度」→ 立即 `val.setText("已应用")` 绿色 | `CONFIG_SET_LIGHT_OUTPUT` | 只是乐观 UI：命令失败时页面还是"已应用" | 改为 sink 成功后再变绿；失败显示「未生效：<原因>」 |

### B-2（P0 #8，部分）三个数字仍然读不懂

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `ControlPage.java:377` | 「画面偏好 35」 | `CONFIG_SET_PICTURE` `35` | 35 是内部预设编号，用户无法预测效果；且没有回读，不知道当前是哪个 | 先 `CONFIG_GET_PICTURE` 读回确认映射，再写「画面偏好 A（预设 35）」「画面偏好 B（预设 6）」；卡片底部小字「35 / 6 为投影仪预设编号，名称待与机身菜单对齐」 |
| `ControlPage.java:378` | 「画面偏好 6」 | `CONFIG_SET_PICTURE` `6` | 同上 | 同上 |
| `StatusPage.java:19` | 行「光源时长」→ 原样 `500 1260` | `CONFIG_GET_LIGHT_TIME` | 两个数字无单位、无解释；激光光源不存在"灯泡小时"概念，用户更无从判断 | 「已使用 500 小时（额定 1260 小时，原始值 500 / 1260）」——需先真机确认两段含义 |
| `StatusPage.java:22` | 行「投射距离」→ 原样数字 | `CONFIG_GET_MEASURE_DISTANCE` | 无单位，无法判断是 mm / cm / 0.01m | 「投射距离 3.20 米」（原始 320cm）或「320（单位待确认）」 |
| `StatusPage.java:59` | 「点「刷新全部」读取 17 项。」 | `runPjBatch` 遍历 `ITEMS` | 17 是字面量，ITEMS 一增就错 | 「点「刷新全部」读取投影仪的 N 项当前配置」，N 取 `ITEMS.length` |

### B-3（P0 #10 余项）增强页「重置校正」——复核已修，转为文案共享建议

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| ~~`EnhancePage.java:116-123`~~ | 已于 18:36:31 **整块删除** | — | ✅ 重复入口已消除，README 描述现在与代码一致 | — |
| `ControlPage.java:424-429` | 「重置全部校正？」正文优秀（已说明会弹投影仪自带界面、可能吞按键） | `CONFIG_SET_QC` `5` | 现为唯一入口，但文案仍写死在方法里，后续若再需要入口只能复制 | 抽 `Dialogs.RESET_QC` 常量，供任意入口复用 |
| `ControlPage.java:424-429` | 「重置全部校正？」正文很好（已说明会弹投影仪自己的界面、可能吞按键） | `CONFIG_SET_QC` `5` | 保留 | 抽常量共用，文案不动 |

---

## C. 数字一致性核对（文案数字 ↔ 代码参数）

| 文案 | 代码事实 | 一致？ | 备注 / 建议 |
| --- | --- | --- | --- |
| `ToolsPage.java:92`「一键精简 N 项」= **16** | `PKGS` 16 个包（`:21-30`） | ✅ | 已是动态拼接，正确；`:86` hint 也写 16 |
| `ToolsPage.java:29` `com.espon.spaces.musicplayer` | 清单内其余全是 `com.epson.*` | ⚠️ 待验 | `espon` 疑拼错。真机 `pm list packages \| grep -i music` 核实；`for` 循环会静默吞掉失败，必须改对 |
| `ToolsPage.java:99-101`「一键回滚」实际启用 **17** 个 | `ROLLBACK_PKGS = PKGS + " com.sdmc.tms"` | ✅ 数字对，⚠️ 文案没提 17 | 确认文案应写「会重新启用 17 个应用（含遥控器服务 sdmc.tms）和三项动画」 |
| `DisplayTuner.java:25`「4K 2160p」 | `wm size 3840x2160` + `wm density 640` | ✅ | — |
| 「2K 1440p」 | `2560x1440` / `426dpi` | ✅ | density 640×2560/3840=426.6→426，等比正确 |
| 「1080p」 | `1920x1080` / `320` | ✅ | — |
| 「720p」 | `1280x720` / `213` | ✅ | 640×1280/3840=213.3→213，正确 |
| `EnhancePage.java:128`「面板只有 50 / 60」 | `FPS_LIST={50,60}`；`peak/min_refresh_rate=50/60`；面板 `3840x2160@50/60` | ✅ | 数字全对；缺"当前是哪个"（见 §D） |
| `ControlPage.java:307/:310`「50%」「100%」 | `Ui.slider(c, 50, 30)` + 取值 `progress+50` → 50–100 | ✅ | 与 `CONFIG_SET_LIGHT_OUTPUT` 参数同为 50–100 |
| `ControlPage.java:295` 滑块默认 30 → **80%** | `CONFIG_GET_LIGHT_OUTPUT` 真值未读 | ⚠️ | 初始大号显示是「—」✅，但滑块停在 80% 位置，看起来像"当前 80%"。建议初始 `setProgress(0)` 或读回后按真值定位 |
| `ControlPage.java:371-373`「关/中/高」 | `CONFIG_SET_DYNAMIC_CONTRAST` `0/1/2` | ⚠️ 未验证 | EPSON 同类机型常见 0=关 1=低 2=中 3=高，**可能少一档且「中」实际是「低」**。读回 `CONFIG_GET_DYNAMIC_CONTRAST` 逐档确认后按值生成按钮 |
| `ControlPage.java:377-378`「35 / 6」 | `CONFIG_SET_PICTURE` `35` `6` | ✅ 数字一致，❌ 语义 | 见 B-2 |
| `ControlPage.java:437-442`「氛围灯 开/关」「亮度低/高」 | `3 1 48` / `3 0 48` / `9 40 48` / `9 200 48` | ⚠️ | 「低/高」对应 40/200 但界面不显示；`48`（第三参数，疑色温/颜色）完全未解释；只有两档不可连续调 |
| `ControlPage.java:403-412`「放大/缩小/四向」 | `1 ±104`、`2 ±13 0`、`2 0 ±13` | ⚠️ | 104 / 13 是内部步进，界面不显示"一次动多少"；点一次只走一步，无连发、无回读 |
| `EnhancePage.java:249`「已放大 3 步」 | `opticalZoom()` 里 `for (i<3)` 按 3 次 | ✅ | 但「变焦放大」按钮本身没写"一步=3 键"，两处文案不同步 |
| `CastPage.java:93`「720p~1080p / 30fps / 2.5~8 Mbps」 | `clampDim ≤1920`、`KEY_FRAME_RATE 30`、`bitrateFor` 2.5M/5M/8M | ✅ | 三个数字全部与实现吻合 |
| `EnhancePage.java:158`「恢复出厂 1080p」 | `wm size 1920x1080; wm density 320` | ✅ 值对，❌ 措辞 | 与 `DisplayTuner.java:69` 注释「这台投影仪的出厂状态：1920x1080/320dpi」一致 |
| `StatusPage.java:59`「17 项」 | `ITEMS.length == 17` | ✅ 当天正确 | 字面量，建议改 `ITEMS.length` |

---

## D. 文案-命令全量映射（按页，重点是"写的效果 ≠ 发的命令"）

### D-1 控制页 · 触控板 / 遥控

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `ControlPage.java:90` | 「鼠标模式 开 / 鼠标模式 关」 | `toggleMouseMode()` → 投影仪 7777 指针叠加层 + ADB 点击 | 状态词当按钮；且 `MainActivity:371` 有 1500ms 防抖，连点被静默丢弃 | 「切换到鼠标模式 / 切换到方向键模式」，右侧小字「当前：鼠标」 |
| `ControlPage.java:101-107` | 「指针归中」 | `mouse.center()` | ✅ 行为已正确；`posLabel` 同步刷新 | 保留 |
| `ControlPage.java:110` | `960,540  @1920x1080` | `MouseController.posText()` | 两个数字 + `@尺寸` 混排，用户不知道在读什么 | 「指针位置：画面中心（960, 540）· 画面 1920×1080」 |
| `ControlPage.java:136-137` | 「↑」「↓」 | ADB `input roll 0 ∓3` | 与触控板滑动方向易混；无标题 | 加小标题「页面滚动」，按钮「滚 ↑ / 滚 ↓」 |
| `ControlPage.java:213-233` | 「▲◀确定▶▼」「首页」「返回」「菜单」 | `NOTIFY_KEYEVENT` 19/21/23/22/20、3/4/82 | 全部只写日志；「菜单」= keycode 82 是投影仪设置键，用户不知道 | 「菜单（投影仪设置）」；按键成功时给一次轻震动或角标提示 |
| `ControlPage.java:268-270` | 「音量 −」「音量 +」「声音静音」 | 25 / 24 / 164 | ✅ 撞名已修（原「静音」） | 保留 |
| `ControlPage.java:273-276` | 「电源 / 待机」 | `NOTIFY_KEYEVENT` 26（确认后） | ✅ 位置与确认已修；但确认文案里「**灯泡机**」术语与机型不符——EF-52 是激光光源（`CONFIG_GET_LIGHT_TIME` 即"光源时长"） | 「会关闭投影画面；激光光源关机后风扇仍要散热 10 秒左右，确定？」 |
| `ControlPage.java:280` | 「播放 / 暂停」`weight 1.4` | 85 | 360dp 屏可用文字宽 ≈53dp，6 字必截断 | 改「播放」或图标 ⏯ |

### D-2 控制页 · 画面分段（当前代码 location）

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `ControlPage.java:365` | hint「画面静音（黑屏）：此机型 pjctl 接口不生效，请用遥控器「画面静音」键」 | `CONFIG_GET_VMUTE` 读回恒 0 | ✅ 与"按钮已删"一致；但 `StatusPage:32` 仍把「画面静音」列为 17 项之一，读回永远是 0，用户会以为"没开" | 状态页该行改「画面静音（接口无效，恒 0）」或直接移出列表 |
| `ControlPage.java:346` | 「自动对焦」 | `NOTIFY_AUTO_FOCUS` | 实测合焦状态下纹丝不动（README 已记录），用户会认为按钮坏了 | 「自动对焦（合焦时看不出变化）」；或点后自动串一次 `CONFIG_GET_FOCUS POS` 并显示「焦点 42」作为间接证据 |
| `ControlPage.java:347-348` | 「焦点 +」「焦点 −」 | `CONFIG_SET_FOCUS` `INC` / `DEC` | 没说"+"是变清晰还是变模糊，也没说朝远/朝近 | 「焦点 +（朝远）」「焦点 −（朝近）」，并在卡片显示「焦点 42/100」 |
| `ControlPage.java:352` | 「读焦点位置」 | `CONFIG_GET_FOCUS` `POS` | **只写日志**，卡片里没有任何回显 | 结果写到卡片标题行：「焦点位置 42」 |
| `ControlPage.java:353` | 「**对焦到底**」 | `CONFIG_SET_FOCUS` `MAX` | 生造词：中文"到底"= 究竟，不是"到底部"；MAX 是内部量，用户不知道对应远还是近 | 「焦点位置拉到 MAX（到尽头）」+ 小字「若画面反而更糊，点另一个尽头」 |
| `ControlPage.java:354` | 「**对焦到顶**」 | `CONFIG_SET_FOCUS` `MIN` | 同上，且「顶」与「底」在这里物理上无法区分 | 「焦点位置拉到 MIN（另一尽头）」 |
| `ControlPage.java:371-373` | 「对比 关/中/高」 | `CONFIG_SET_DYNAMIC_CONTRAST` `0/1/2` | ①「对比」= 动态对比还是对比度？②三档映射未实测，可能少一档 | 标题「动态对比」；按钮「关 / 低 / 中 / 高」按 `GET_DYNAMIC_CONTRAST` 实际档位生成；加「当前：中」 |
| `ControlPage.java:377-379` | 「画面偏好 35 / 6」「读画面」 | `CONFIG_SET_PICTURE` 35/6；`CONFIG_GET_PICTURE` | 见 B-2；「读画面」也只写日志 | 见 B-2 + 「读画面」结果回填到该行 |
| `ControlPage.java:387-392` | 「正投 / 背投 / 吊装正投 / 吊装背投」 | `CONFIG_SET_PROJECTION` `0/1/2/3` | 误触即画面翻转，无确认、无当前值标记 | 每项后加「✓ 当前」；点击弹「画面会翻转，确定切到『吊装正投』？」 |

### D-3 控制页 · 校正 / 氛围灯

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `ControlPage.java:403-404` | 「放大」「缩小」 | `CONFIG_SET_QC` `1 104` / `1 -104` | 一次 104 单位不可感知；无回读；改完只能看画面猜 | 「放大一步」「缩小一步」+ 卡片顶部「当前：已缩放 12%」（读 `CONFIG_GET_QC`） |
| `ControlPage.java:407-412` | 「上移/下移/左移/右移」 | `2 0 ∓13` / `2 ∓13 0` | 同上；且**满幅无余量时命令返回 SUCCESS 但画面不动**（README 已记录），用户会以为按钮坏了 | 「上移一步（13 像素）…」+ 提示「已在边界时画面不会变化」 |
| `ControlPage.java:415` | 「重置全部校正」 | `CONFIG_SET_QC` `5` | ✅ 有确认、文案优秀 | 保留 |
| `ControlPage.java:437-442` | 「氛围灯 开/关」「**亮度**低/高」 | `CONFIG_SET_AMBIENT_LIGHT` `3 1 48` / `3 0 48` / `9 40 48` / `9 200 48` | ①「亮度」与本页「光源亮度」撞名；②只有两档；③`48` 无解释；④无回读 | 卡片改名「机身氛围灯」；按钮「灯 开 / 灯 关」「灯暗（40）/ 灯亮（200）」，并加「颜色固定」说明 |
| `ControlPage.java:447-459` | 「自动刷新」+ 输入框(默认 4) +「小时」+「设置」 | `CONFIG_SET_REFRESH` `"0 4"` | ①输入框 hint 也是「小时」，与 `:456` 独立「小时」**重复**（hint 被文本遮住，白留一行）；②"自动刷新"刷什么？面板？关机？语义不明；③无回执 | 去掉 `hours` 的 hint；标题「自动刷新间隔」+ 小字「每 N 小时重新初始化画面输出」；点设置后回显「已设为 4 小时」 |

### D-4 增强页

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `EnhancePage.java:66` | 「**点下面按钮打开投影仪菜单**」 | 该按钮已在 18:17 被替换为「变焦放大/缩小」 | **陈旧文案指向不存在的按钮**（本轮新发现，P0 级：整张卡的第一句话就错） | 「点「一键自动梯形校正」自动修正；画面大小用下面的变焦按钮调」 |
| `EnhancePage.java:70-87` | 「一键自动梯形校正」 | `CONFIG_GET_PJ_SNO` → `MiniAppClient.autoKeystone`(TCP 7272) → `CONFIG_GET_QC` | ✅ 与实现一致；结果 `kState` 回显 | 保留；`ok` 时再加一句「若仍有梯形，请用机身菜单微调」 |
| `EnhancePage.java:91-97` | 「变焦放大」「变焦缩小」 | `am start …zoomshift/.ZoomActivity` → `input keyevent 22/21` ×3 | ①一次点击=3 个按键，文案未说；②依赖 ZoomActivity 抢到焦点，否则方向键落到别处；③无变焦位置回读；④每点一次都 `am start` 一次 | 「变焦放大（3 步）」「变焦缩小（3 步）」；首次点击前加提示「会先打开投影仪变焦界面」；连点用节流避免重复 `am start` |
| `EnhancePage.java:99-104` | 「退出变焦界面」 | `input keyevent 4` + `keyevent 3`（HOME） | 发 HOME 会把投影仪前台应用踢到桌面，可能中断正在播的内容 | 「退出变焦界面（回投影仪桌面）」；或只发一次 BACK，第二次才 HOME |
| `EnhancePage.java:106-115` | 「读校正状态」 | `AutoKeystone.read`（QC + 自动校正 + 开机校正） | ✅ 结果回 `kState` | 保留 |
| ~~`EnhancePage.java`（原 116-123）~~ | 已于 18:36:31 删除 | — | ✅ 已修 | — |
| `EnhancePage.java:128` | 「面板只有 50 / 60 两个模式」 | `mActiveModeId` 未读 | 只有说明没有状态 | 「当前 60 Hz · 面板仅支持 50 / 60」 |
| `EnhancePage.java:138` | 「自动」 | `settings delete peak/min_refresh_rate` | 与两个频率并排，像是"第三档帧率" | 「恢复自适应（解除 50/60 锁定）」单独一行 |
| `EnhancePage.java:158` | 「恢复出厂 1080p」 | `wm size 1920x1080; wm density 320` | 「出厂」易被理解成"恢复整机出厂设置（清数据）" | 「恢复默认分辨率（1920×1080）」 |
| `EnhancePage.java:167-177` | 「0°/90°/180°/270°」，副标题「0° 正常 · 180° 吊装倒挂 · 90°/270° 调试用」 | `settings put system user_rotation 0..3`；`accelerometer_rotation 0` | 文案诚实 ✅；但 180° 会让整个系统界面倒挂，**无确认**；90/270 拉伸变形也只是文字提示 | 0/180 加确认「画面会整体倒转，确定？」；90/270 按钮加「⚠ 会变形」前缀 |
| `EnhancePage.java:191-193` | 「一键清理内存」 | `sync; am kill-all; pm trim-caches; am kill-all` | 会杀掉所有后台应用（正在播的视频会断），无确认 | 「清理后台内存（会关掉后台应用）」，加确认 |
| `EnhancePage.java:203-209` | 「强制停止该应用」 | `am force-stop <pkg>` | 危险、无确认；空值提示「先填包名」没说填哪 | 「确定强制停止 `<包名>`？该应用会立即退出。」 |
| `EnhancePage.java:232` | 「未连接（5555，需投影仪已授权本机公钥）」 | — | 开发者术语 | 「未连接 · 需在投影仪上允许本机调试（一次性）」 |

### D-5 状态页 / 投屏页 / 工具页 / 外壳

| 文件:行号 | 现状文案 | 实际命令 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `StatusPage.java:19/22` | 「光源时长」「投射距离」 | `CONFIG_GET_LIGHT_TIME` / `CONFIG_GET_MEASURE_DISTANCE` | 裸数字（见 B-2） | 见 B-2 |
| `StatusPage.java:32` | 「画面静音」 | `CONFIG_GET_VMUTE` | 接口无效，恒 0 | 「画面静音（接口无效）」或移出 17 项 |
| `StatusPage.java:84` | 值列 `maxLines(2)` | — | 8 个数字的校正值/14 位序列号被省略 | 长值改 3 行或整行展示 |
| `CastPage.java:50` | 常驻胶囊「TCP 9999」（蓝点） | 常量 | 伪装成状态；蓝点=已连接语义 | 「等待投影仪连接 / 已连接 192.168.0.136」 |
| `CastPage.java:53/:107` | 「一键投屏」/ 投屏中「投屏中…」 | `startCast()`：ADB 拉接收端 → MediaProjection 授权 → 前台服务 | "一键"实际 3 步；失败时不知卡在哪；禁用态灰字像"加载中" | 「开始投屏」+ 副文案「需允许录屏，投影仪需开机」；投屏中改「● 正在投屏」（状态色，不用 disabled 灰） |
| `CastPage.java:71-79` | 「系统无线投屏」 | `startActivity("android.settings.CAST_SETTINGS")` | ✅ 已修 | 保留 |
| `CastPage.java:93` | 「720p~1080p / 30fps / 2.5~8 Mbps」 | 见 §C | 数字全对，但对家庭用户是工程参数 | 降为小字，主文案「画质按手机屏幕自动适配，局域网直连」 |
| `MainActivity.java:657-662` | 「状态: / 已发帧: N 约 X KB / 推流: WxH @Ddpi（手机原比例）/ 目标: IP:9999」 | `CastService.state/frames/sentBytes` | 不回答"投影仪上到底有没有画面"；dpi 无意义；"已发帧"无单位 | 三段式：「① 手机：正在抓屏 / ② 投影仪：已连接·正在显示 / ③ 已推送 12.3 MB」 |
| `MainActivity.java:127-130` | 标题「EF-52 控制台」+ 副标题「EPSON HB76 · 4K 投影仪」 | — | 两个名字并列，用户不知道是不是同一台 | 「EPSON EF-52（机型 HB76）· 4K 激光投影」 |
| `MainActivity.java:135` | 「未连接」 | — | 是唯一连接入口却无"可点"暗示 | 「未连接 · 点此连接」（PRIMARY 描边） |
| `MainActivity.java:469` | `setChip("HB76 · ADB")` | — | 无 IP；「ADB」是内部术语 | 「HB76 · 192.168.0.136」+ 小图标表示"增强功能可用" |
| `MainActivity.java:478` | 「连接失败」 | — | 无原因、无重试引导 | 「连接失败 · 点此重试」+ toast 说明同 WiFi |
| `MainActivity.java:493-498` | `refreshTop()` | — | **全工程无调用**（`grep refreshTop` 只有定义与接口）。ADB 连上/断网后胶囊不更新 | 在 `runAdb` 成功、`connect()` 失败、`onResume` 调用；`remote.ready()` 实时判断 |
| `ToolsPage.java:29` | （无文案，代码内包名） | `pm disable-user` | `espon` 疑拼错，静默失败 | 真机核实；`for` 循环加 `\|\| echo "失败: $p"` |
| `ToolsPage.java:99-101` | 「一键回滚」 | `pm enable` ×17 + 动画恢复 | 无确认（与"精简"谨慎度不对称） | 「会重新启用 17 个应用（含遥控器服务）和动画，确定回滚？」 |
| `ToolsPage.java:104-107` | 「清理缓存」确认框 | `trim-caches` + `rm` + **`logcat -c`** | 确认框没提会清空系统日志 | 补「并清空系统日志（排障记录会丢失）」 |
| `ToolsPage.java:116-121` | 「执行」 | 任意 shell 命令（uid 2000） | 无确认 | 「将在投影仪上执行：`<cmd>`，确定？」；含 rm/uninstall/reboot 时红色警告 |
| `ToolsPage.java:131` | 「检测」 | `onShow()` | 与本页切换自动刷新完全重复 | 删除，或改「重新检测（15:02）」 |
| `ToolsPage.java:141` | 「看 uid」 | ADB `uid` | 术语；结果打到最下方「输出」卡 | 「查看 Shizuku 权限级别」，结果就地显示 |
| `ToolsPage.java:157` | 「EF-52 控制台 v1.2」 | — | 版本号与 `MainActivity.java:100` 启动日志各一份 | 抽常量 |

### D-6 触控板组件

| 文件:行号 | 现状文案 | 实际行为 | 问题 | 建议新文案 |
| --- | --- | --- | --- | --- |
| `TouchpadView.java:13-15` 类注释 | 「按键模式：滑动=方向键，单击=确定，双击=返回，长按=菜单」 | `:131` 只在鼠标模式调 `scheduleLongPress()`；`:182` 非鼠标模式只保留单击 | 注释与代码不符，误导后续维护 | 「按键模式：滑动=方向键，单击=确定（双击/长按不响应）」 |
| `TouchpadView.java:114` | 画布「滑动 = 方向   单击 = 确定」 | 同上 | 没提长按无效、没提怎么切鼠标模式 | 「滑动=方向 · 单击=确定 · 长按无效」 |

---

## E. 已被真机证伪的按钮专项（当前状态复核）

| 命令 | 真机结论（README「命令审计结论」） | 当前代码 | 结论 |
| --- | --- | --- | --- |
| `CONFIG_SET_VMUTE` | 无效，读回恒 0 | 按钮已删 ✅（`ControlPage` 现无 VMUTE 调用）；hint `:365` 仍说明它无效 ✅；但 `StatusPage:32` 仍展示该值 | 文案已诚实，仅状态页需标注 |
| `NOTIFY_AUTO_CORRECTION` | 空实现 | 未再使用；改走 7272 ✅（`EnhancePage:75-86`） | 一致 |
| `CONFIG_SET_FOCUS MAX/MIN` | 有效（未列入无效项） | 按钮「对焦到底/到顶」 | 命令有效、**文案错**（见 D-2） |
| `NOTIFY_AUTO_FOCUS` | 有效，但合焦时看不出 | 「自动对焦」无任何说明 | 需补文案 |
| `CONFIG_SET_QC` | 有效；满幅无余量时回 SUCCESS 但无变化 | 四向按钮无提示 | 需补"边界不变"说明 |
| `CONFIG_GET_AMBIENT_LIGHT` | **必须带参数 "0"** | 代码里没有调用该 GET；只有 SET | 若后续加"读氛围灯"，务必带 `"0"` |
| `wm size` / `peak_refresh_rate` | 有效 | 已用 | 一致 |

---

## F. 本轮新引入 / 被带出的问题（4 处）

| # | 位置 | 问题 | 建议 |
| --- | --- | --- | --- |
| F-1 | `EnhancePage.java:66` | 卡片首句仍是「点下面按钮打开投影仪菜单」，但菜单按钮已在 18:17 换成变焦按钮 → 第一句话就指错 | 见 D-4 首行 |
| ~~F-2~~ | ~~`EnhancePage.java:116-123`~~ | 18:36:31 已删除，README 与代码现已一致 | ✅ 关闭 |
| F-3 | `ControlPage.java:450` + `:456` | 输入框 hint「小时」与右侧独立「小时」重复；hint 被默认值 "4" 遮住，等于白写 | 去掉 hint（`Ui.numberInput(c, "")`），保留右侧单位 |
| F-4 | `ControlPage.java:295` | 滑块默认 `progress=30` → 停在 80% 位置，虽大号字是「—」，位置本身仍在暗示"当前 80%" | 初始 `progress=0`，或读回真值后 `setProgress(v-50)` |

另：`EnhancePage.java:241-251` 的 `opticalZoom()` 每次点击都 `am start` 变焦界面再按 3 次方向键，连点会产生多次 `am start` + 9 次按键。建议加 800ms 节流，避免用户以为"点一次没反应"而连点。

---

## G. P0 落地顺序建议

按「改动小 → 风险低 → 用户可感知」排序，前 7 条都是一行级或纯文案改动，可一次性提交：

| 序 | 改动 | 位置 | 验收 |
| --- | --- | --- | --- |
| 1 | 改掉指向已删按钮的首句 | `EnhancePage.java:66` | 进增强页，梯形卡片第一句不再提"打开菜单" |
| 2 | 「对焦到底/到顶」改名 + 自动对焦补说明 | `ControlPage.java:353-354`、`:346` | 不再出现"到底/到顶"这种中文歧义词 |
| 3 | 「画面偏好 35/6」加语义前缀与说明小字 | `ControlPage.java:377-378` | 用户能说出"这是投影仪的两个预设" |
| 4 | 状态页「光源时长 / 投射距离」加单位与解释；`17 项` 改动态 | `StatusPage.java:19/22/59` | 两行值不再是无单位裸数字 |
| 5 | 状态页「画面静音」标注接口无效 | `StatusPage.java:32` | 不再让用户对着恒 0 的值猜 |
| 6 | 去掉重复的「小时」hint，滑块初值归零 | `ControlPage.java:450`、`:295` | 输入框只有右侧一个单位；滑块不暗示假当前值 |
| 7 | `ToolsPage` 包名核实 + 失败可见 | `ToolsPage.java:29`、`:36` | 真机 `pm list packages` 对照；循环内失败会打印「失败: 包名」 |
| 8 | 顶栏接线 `refreshTop()` + 胶囊加 IP / 重试 | `MainActivity.java:469/478/493` | 连上 ADB 后胶囊立刻出现标记；断网变红；失败态可点重试 |
| 9 | 全局写操作反馈（`runPj` 加 sink，`cmd()` 接 sink） | `PageHost.java:35`、`MainActivity.java:290-304`、`ControlPage.java:472-476` | 随机点 5 个 `cmd()` 按钮，4 个能在卡片内看到「✓ 已发送」 |

**放到 P1（量不大但涉及交互设计）**：投影方式/画面旋转/一键回滚/自定义命令/清理内存 的二次确认；动态对比档位实测后重排；氛围灯两档→连续；校正步进显示与长按连发；投屏状态三段式；触控板注释与画布提示。

---

## 附：本轮核查用到的只读命令

```bash
# 命令-文案全量对照（不发网络请求，纯静态）
grep -n 'cmd("\|key("\|runPj\|runPjTask\|runAdb' -r app/src/com/dsh/ef52/ui/
# 数量一致性
python3 -c "print(len(open('app/src/com/dsh/ef52/ui/ToolsPage.java').read().split('PKGS =')[1].split(';')[0].replace('+','').split('\"')[1::2]))"
# 已被证伪的命令是否仍在调用
grep -rn "VMUTE\|NOTIFY_AUTO_CORRECTION" app/src/
# 死接口
grep -rn "refreshTop" app/src/
```

> 说明：本轮全程只读。`docs/copy-audit.md` 保持上一轮内容不变；两份文档冲突时，以本文的行号与结论为准（快照时间 18:37，EnhancePage 于 18:36:31 后行号已重排）。
