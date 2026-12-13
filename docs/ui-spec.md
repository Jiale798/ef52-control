# EF-52 投影仪控制台 · UI 设计规范 v2

> 适用：`com.dsh.ef52`（手机端控制台）+ `com.dsh.receiver`（投影仪接收端 HUD）
> 约束：纯 Java 手写 View、无 Gradle、无 androidx、无 Compose、无任何 UI 库
> 目标设备：1080p~1440p 直板 Android 手机，拇指单手操作，暗环境使用
> 本文只做设计与规格，不改任何 `.java` 源码。

---

## 0. 结论先行：M3 在这种条件下哪些能落地

本机没有 `androidx.compose.material3`，但有 **framework（API 21+）** 的 `GradientDrawable`、`StateListDrawable`、`PathInterpolator`、`android.graphics.drawable.RippleDrawable`。所以 M3 的"规范层"能落地大部分，"实现层"要自己补 30 行代码。

| M3 能力 | 能否落地 | 手写 View 的做法 |
|---|---|---|
| **Color roles**（26 个语义角色） | ✅ 完全可落地 | 定义 26 个 `static final int`，全部 0xFF 前缀；任何 View 只引用角色名，禁止写裸色值 |
| **Type scale**（15 档） | ✅ 可落地（取 9 档子集） | `setTextSize(TypedValue.COMPLEX_UNIT_SP, n)` + `setLineSpacing(extra, 1f)` 补行高 |
| **Shape scale**（0/4/8/12/16/24/28） | ✅ 完全可落地 | `GradientDrawable#setCornerRadius(dp)`，或自绘 `Path#addRoundRect` |
| **Elevation（阴影）** | ⚠️ 不建议用 | 深色下阴影几乎不可见（这是 M3 自己也承认的，深色改用 **tonal elevation**）。替代：surface tone 阶梯 + 1dp `outline-variant` 描边 |
| **State layers**（hover 8% / focus 12% / press 16%） | ✅ 完全可落地 | 两种做法：① `RippleDrawable` + `ColorStateList`（framework API21，**不需要 androidx**）；② 预算好叠加色的 `StateListDrawable`（本文 §2.6 给了全部合成后的十六进制） |
| **Motion tokens**（short/medium/long + easing） | ✅ 可落地 | `ValueAnimator` + `new PathInterpolator(0.2f, 0f, 0f, 1f)`（emphasized）；时长直接抄 `MotionTokens` 数值 50/100/150/200/250/300 |
| Dynamic color（取壁纸取色） | ❌ | 需要 androidx + API31 系统取色，放弃。改用固定品牌色 |
| `MaterialTheme` / `Typography` 对象 | ❌ | 用 `Tokens.java` 一个类 + 静态方法 `t.body()` 返回配置好的 `TextView` |
| Spring 动效物理（M3 Expressive 2025） | ❌ | 用 legacy cubic-bezier 近似，视觉差异可忽略 |

**三条落地原则**：色值只从 `Tokens` 取；尺寸只从 4dp 网格取；任何"按下没反应"的控件视为缺陷。

---

## 1. 设计原则（6 条）

1. **拇指优先，反向布局**
   主操作全部落在屏幕下 1/3 与右手拇指弧线内。顶部只放"读"，底部放"写"。这一条优先于"信息从上到下"的常规排版习惯。

2. **暗场不刺眼，但必须读得清**
   背景不做纯黑（`#000` 在 OLED 上滚动拖影、且和投影仪全屏画面混淆），用 `#0E1116` 蓝灰底。同时所有正文对比度 ≥ 7:1（高于 WCAG AA 的 4.5:1），因为用户在暗环境瞳孔放大，低对比反而更难读。

3. **状态永远可见，一眼可判**
   连接状态是全局状态，不属于某个 tab。它固定在顶栏，用「色点 + 文字 + 分辨率/帧率」三重编码，任何页面都能看到，回到 App 不需要找。

4. **一次只做一个决定**
   当前控制页 40+ 个同尺寸方块按钮平铺，用户每次都要重新找。规范要求：**同一屏只有一个 primary 动作**，其余降为 secondary/tertiary；低频命令收进分组卡片或第二层。

5. **每一次触摸都有回执**
   按下 → 16% 状态层；执行中 → 该行右侧 16dp 旋转弧；成功 → 绿色 `success` 行内提示 2s；失败 → 红色 `error-container` 行内条 + 重试。禁止只用 Toast 报告成功，也禁止静默失败。

6. **颜色永远不是唯一信息**
   已连接/未连接、开/关、成功/失败，都必须"色 + 图标/文字"双编码。色盲用户与投影偏色场景下仍可判读。

---

## 2. Design tokens

统一放在 `app/src/com/dsh/ef52/Tokens.java`（新建，纯常量与工厂方法，不碰现有逻辑）。命名对齐 M3 role 名，方便日后迁移。

### 2.1 颜色（深色为唯一主题）

| M3 role | Hex | 用途 | 对比度（实测） |
|---|---|---|---|
| `surface-container-lowest` | `#080B0F` | 日志底、输入框底、最凹陷层 | — |
| `surface`（= dim） | `#0E1116` | **窗口背景**（沿用现有 BG） | — |
| `surface-container-low` | `#12161C` | 分组底、列表条带 | — |
| `surface-container` | `#171C24` | **卡片**（沿用现有 CARD） | — |
| `surface-container-high` | `#1E242E` | 卡片内嵌块、分段控件槽 | — |
| `surface-container-highest` | `#262E3A` | 选中段、悬浮元素 | — |
| `surface-bright` | `#303A48` | 底部导航条、抽屉 | — |
| `on-surface` | `#E6EAF2` | 主文字 | 15.68:1 on surface / 14.18:1 on card |
| `on-surface-variant` | `#B3BDCC` | 次要文字、标签、未选中图标 | 9.97:1 / 9.01:1 |
| `on-surface-muted` | `#8A94A6` | 三级文字、单位、时间戳 | 6.18:1 |
| `outline` | `#6B7787` | 描边、分隔线（非文字） | 4.15:1（非文本 3:1 达标） |
| `outline-variant` | `#2C333E` | 卡片内分隔线、滑块未激活轨 | — |
| `outline-strong` | `#8A94A6` | 输入框边框（聚焦前 ≥3:1） | 6.18:1 |
| **`primary`** | `#7FD9F5` | 主按钮底、强调文字、激活图标 | 11.84:1 / 10.71:1 |
| `on-primary` | `#06202B` | 主按钮文字 | 10.52:1 |
| `primary-container` | `#0A2E3B` | 次级按钮（tonal）底、选中指示器 | — |
| `on-primary-container` | `#8FE0F8` | tonal 按钮文字 | 9.67:1 |
| `secondary` | `#A9C4CF` | 次级强调、非主路径图标 | ≥8:1 |
| `tertiary` | `#C7B8F0` | 「增强」类高级功能标记 | ≥7:1 |
| **`success`** | `#8FE0A8` | 已连接、成功、开 | 10.91:1 |
| `success-container` | `#12301D` | 成功条背景 | — |
| **`warning`** | `#FFC46B` | 降级、需注意、待确认 | 14.12:1 / 10.88:1 |
| **`error`** | `#FFB4AB` | 失败、危险按钮文字 | 10.07:1 |
| `error-container` | `#3A1210` | 错误条背景 | — |
| `on-error-container` | `#FFDAD6` | 错误条文字 | ≥9:1 |
| `scrim` | `#000000` @ 60% | 对话框遮罩、HUD 底衬 | — |
| `disabled` | `#69737F`（文字）/ `#1E242E`（底） | 不可用 | 3.55:1（仅用于"明确不可用"，不用来传信息） |

> 与现有视觉的映射：`BG #0E1116`→`surface`，`CARD #171C24`→`surface-container`，`FG #E6E9EF`→`on-surface #E6EAF2`（微调 +0.1 亮度统一色相），`ACCENT #4FC3F7`→**保留为 `primary-emphasis`**（9.44:1，用于 24dp 图标和 2dp 指示条，比 `#7FD9F5` 更"电"），文字与主按钮底一律用 `#7FD9F5`。`OK/WARN/ERR` 三色替换为上表 `success/warning/error`（原 `#EF5350` 在 `#171C24` 上仅 4.6:1，白字压上去不足，弃用）。

### 2.2 字号阶梯（M3 type scale 子集，9 档）

| token | sp | 字重 | 行高 | 字距 | 用途 |
|---|---|---|---|---|---|
| `displaySmall` | 32 | 600 | 40 | -0.5 | 滑块大数值（亮度 75%）、HUD 帧率 |
| `headlineSmall` | 22 | 600 | 28 | 0 | 页面标题（控制 / 状态 …） |
| `titleLarge` | 20 | 600 | 28 | 0 | 卡片主标题、对话框标题 |
| `titleMedium` | 16 | 600 | 24 | 0.15 | 区块标题、开关行标签 |
| `bodyLarge` | 16 | 400 | 24 | 0.5 | 正文、按钮内文字（大号） |
| `bodyMedium` | 14 | 400 | 20 | 0.25 | **默认正文**、状态行、说明 |
| `bodySmall` | 12 | 400 | 16 | 0.4 | 辅助说明、单位、时间戳 |
| `labelLarge` | 14 | 600 | 20 | 0.1 | 按钮文字、分段控件、tab 选中 |
| `labelMedium` | 12 | 600 | 16 | 0.5 | 底部导航标签、徽标 |
| `labelSmall` | 11 | 600 | 16 | 0.5 | 角标（**不承载关键信息**，全文唯一允许 <12sp 的地方） |
| `monoSmall` | 12 | 400 | 18 | 0 | 日志、序列号、IP（`Typeface.MONOSPACE`） |

规则：
- 正文 **最小 14sp**；辅助信息最小 12sp；11sp 只用于角标。
- 所有字号必须 `COMPLEX_UNIT_SP`，禁止 `px`/`dp` 写字号（要跟系统字体缩放）。
- 行高用 `setLineSpacing(extraSp - fontHeight, 1f)` 近似；`extra ≈ 行高 - 字号`（例：bodyMedium 20-14 = 6sp）。
- 数字优先等宽：状态值、亮度、RGB 用 `MONOSPACE` 或 `setFontFeatureSettings("tnum")`，避免跳字。

### 2.3 间距阶梯（4dp 基础网格）

| token | dp | 典型用途 |
|---|---|---|
| `space-1` | 4 | 图标与文字、点与标签 |
| `space-2` | 8 | 卡内元素纵向间距、行内按钮间隔 |
| `space-3` | 12 | 卡片之间、列表行内左右缩进 |
| `space-4` | 16 | **卡片内边距**、页面左右边距 |
| `space-6` | 24 | 区块之间、页面上下留白 |
| `space-8` | 32 | 大分区之间、空状态上下 |
| `space-12` | 48 | 空状态/加载态垂直居中留白 |

页面统一：左右 `16dp`；内容首行距顶栏 `16dp`；滚动内容底部留 `24dp + 导航条高度`，保证最后一项不被遮。
**禁止**任何非 4 倍数间距（现有代码里 `dp(10)`、`dp(2)`、`dp(62)` 一律归到网格）。

### 2.4 圆角阶梯

| token | dp | 用途 |
|---|---|---|
| `radius-xs` | 4 | 徽标、色点、小 chip |
| `radius-sm` | 8 | 输入框、小按钮、日志块 |
| `radius-md` | 12 | 卡片（紧凑）、错误条、分段控件槽 |
| `radius-lg` | 16 | **主卡片**、滑块槽、对话框 |
| `radius-xl` | 24 | 底部抽屉 sheet 顶部 |
| `radius-full` | 999 | 主/次按钮、icon button、`pill`、方向键 |

按键与按钮一律 `radius-full`（胶囊），这是本 App 与"工程风方块"最大的视觉分野。

### 2.5 触控尺寸

| 元素 | 视觉尺寸 | 触控目标 | 说明 |
|---|---|---|---|
| 最小触控 | — | **48×48dp** | 硬底线（M3 + Android 无障碍一致要求） |
| 相邻触控间距 | — | ≥ 8dp | 防误触；方向盘相邻键用 12dp |
| 方向键（单臂） | 56×56 | 64×64 | 拇指主操作，比最小值放大 |
| 确定键（中心） | 72×72 | 72×72 | 最高频 |
| 主按钮 | 56 高，全宽 | 56 | ≥48 即可，56 更适合拇指 |
| 次按钮 | 48 高 | 48 | |
| icon button | 40×40 | 48×48 | 视觉可小，热区必须 48 |
| 滑块行 | 56 高 | 56（整行可拖） | 手柄 20dp，热区 48dp |
| 开关 | 52×32 | 48×48 + 整行可点 | 整行 `setOnClickListener` |
| 列表/状态行 | 44~48 高 | 整行 | 可复制行为整行可点 |
| 底部导航项 | 80 高 | 每项 ≥1/4 屏宽 | |

### 2.6 状态层（无库时的按下反馈）

M3 标准不透明度：hover `0.08` / focus `0.12` / pressed `0.16` / disabled 文字 `0.38`、底 `0.12`（[StateLayerOpacity 参考](https://pub.dev/documentation/flutter_mcp_ui_core/latest/flutter_mcp_ui_core/StateLayerOpacity-class.html)）。深色下叠加色用 `primary`（M3 深色 state layer 取主色槽）。

**方案 A（首选，零依赖）**：framework 的 `RippleDrawable`，API 21 起就有，不需要 androidx：

```java
// 任何按钮 View 的 background
ColorStateList csl = ColorStateList.valueOf(0x297FD9F5); // primary @ 16%
GradientDrawable.Orientation o; // 忽略
GradientDrawable shape = new GradientDrawable();
shape.setShape(GradientDrawable.RECTANGLE);
shape.setCornerRadius(dp(999));
shape.setColor(0xFF171C24);
view.setBackground(new android.graphics.drawable.RippleDrawable(csl, shape, null));
```

**方案 B（备选，`RippleDrawable` 被定制 ROM 阉割时）**：预算合成色的 `StateListDrawable`。以下是已经算好的叠加结果，直接抄：

| 底色 | hover (8%) | focus (12%) | **pressed (16%)** |
|---|---|---|---|
| `surface` `#0E1116` | `#172128` | `#1C2931` | `#20313A` |
| `surface-container` `#171C24` | `#1F2B35` | `#23333D` | **`#283A45`** |
| `surface-container-high` `#1E242E` | `#26323E` | `#2A3A46` | `#2E414E` |
| `primary` `#7FD9F5`（叠加白） | `#89DCF6` | `#8EDEF6` | **`#93DFF7`** |
| `primary-container` `#0A2E3B`（叠加 primary） | `#133C4A` | `#184351` | **`#1D4959`** |
| `error-container` `#3A1210`（叠加 error） | `#4A1F1C` | — | **`#5A2C29`** |

**方案 C（自绘 View，如方向盘/滑块）**：`onDraw` 末尾按 `isPressed()` 画半透明圆角矩形：

```java
if (isPressed()) { p.setColor(0x297FD9F5); canvas.drawRoundRect(r, rw, rw, p); }
```

> 触觉反馈：方向盘与主按钮按下时 `performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)`。这是暗环境下"按到了"的最强信号，且不影响视觉。

### 2.7 动效

| token | 时长 | 缓动 | 用途 |
|---|---|---|---|
| `motion-short2` | 100ms | linear | 按下态、颜色过渡 |
| `motion-short4` | 200ms | standard `(0.2,0,0,1)` | 展开/收起、状态条出现 |
| `motion-medium1` | 250ms | emphasized decelerate `(0.05,0.7,0.1,1)` | 页面切换、卡片入场 |
| `motion-medium2` | 300ms | emphasized decelerate | 对话框、底部抽屉 |
| `motion-long1` | 450ms | linear | 加载弧旋转周期（连续） |

实现：`new PathInterpolator(0.2f, 0f, 0f, 1f)`（framework，API 21+）。**不要用 `AccelerateDecelerateInterpolator` 当默认值**，观感廉价。硬限制：任何动效不得阻塞输入；页面切换用"内容淡入 0→1 + 位移 8dp"，不要做整屏横移（手写 View 里做不干净）。

---

## 3. 组件规格

所有组件都用一个工厂方法产出（`Tok.card(ctx)` / `Tok.btnPrimary(ctx, "开始投屏")`），保证只有一处定义。

| # | 组件 | 尺寸 | 内边距 | 文字 | 圆角 | 状态 / 反馈 |
|---|---|---|---|---|---|---|
| 1 | **卡片 Card** | 全宽，高 = 内容 | 16 四边；卡间 12 | 标题 `titleMedium` on-surface | 16 | 无阴影；底色 `surface-container`；可选内嵌 1dp `outline-variant` 分隔；按下（整卡可点时才加）→ `#283A45` |
| 2 | **区块标题** | 高 24；上边距 24，下边距 8 | 左 4（与卡内文字对齐时用 16） | 左侧 3×12dp `primary` 竖条 + `titleMedium` on-surface | 2（竖条） | 静态；竖条色 `primary-emphasis #4FC3F7` |
| 3 | **主按钮 Filled** | 高 56，最小宽 88 | 左右 24 | `labelLarge` 14/20 600，`on-primary #06202B` | full | default `#7FD9F5` → press `#93DFF7`；disabled 底 `#1E242E` 文字 `#69737F`；loading = 文字替换为 16dp 旋转弧 + 保留宽度；整屏只允许 1 个 |
| 4 | **次按钮 Tonal** | 高 48 | 左右 20 | `labelLarge`，`on-primary-container #8FE0F8` | full | 底 `primary-container #0A2E3B`；press 底 → `#1D4959`；1.5dp `outline` 变体（Outlined）用于危险操作外的中性动作 |
| 5 | **危险按钮** | 高 48 | 左右 20 | `labelLarge`，`on-error-container #FFDAD6` | full | 底 `error-container #3A1210`；press 底 → `#5A2C29`；**必须二次确认** |
| 6 | **Icon button** | 视觉 40×40，热区 48×48 | — | 图标 24dp | full | 默认图标 `on-surface-variant`；press 圈 `#20313A`；选中图标 `primary-emphasis` + 底 `primary-container` |
| 7 | **分段控件 Segmented** | 容器高 44，内 2dp 槽；每段最小宽 72、高 40 | 段内左右 12 | `labelLarge`（选中）/`bodyMedium`（未选） | full | 槽 `surface-container-high`；选中段底 `surface-container-highest` + 文字 `primary` + 顶部 2dp 指示条；切换动画 200ms 位移；**≥3 段时禁用在窄屏换行**，改为横向 `HorizontalScrollView` |
| 8 | **滑块 Slider** | 行高 56；轨道 4dp 高；手柄 20dp 圆 | 行左右 16；值区右对齐宽 56 | 左标签 `bodyMedium` on-surface-variant；值 `titleMedium` 右对齐等宽 | 轨道 full | 激活轨 `primary`，未激活 `outline-variant`；手柄 `primary` + 中心 2dp `on-primary` 点；拖拽时值文字升到 `titleLarge` 且变 `primary`；两端 48dp 内边距防误触；`setMax` 后必须 `setProgress` 并回读 |
| 9 | **开关行 Switch row** | 高 56，整行可点 | 左 16 右 16 | 主 `titleMedium`；副 `bodySmall` on-surface-variant（可省） | 容器 12（若包在卡内则 0） | 开关 52×32，圆角 full；开 = 轨 `primary` + 钮 `on-primary`，关 = 轨 `outline-variant` + 钮 `#8A94A6`；右侧附 `开/关` 文本（不能只靠颜色）；整行 press → `#20313A` |
| 10 | **状态行 Status row** | 高 44（含副行则 56） | 左右 16，行内上下 4 | 左 `bodyMedium` on-surface-variant；右值 `bodyMedium` on-surface 等宽 | 0（用分隔线） | 分隔线 1dp `outline-variant`；4 类值色：正常 on-surface / 成功 `success` / 警示 `warning` / 失败 `error`，且**必须配 8dp 色点或前缀词**；整行可点 → 复制，点击后该行右侧出现 `已复制` 2s |
| 11 | **日志区 Log** | 最小高 120，最大 40% 屏高；超出滚动 | 12 | `monoSmall` 12/18 等宽 | 12 | 底 `surface-container-lowest` + 1dp `outline-variant`；行色按级别 info `on-surface-variant` / ok `success` / warn `warning` / err `error`；新日志自动滚底；用户上滑后出现 `↓ 回到最新` 浮标（高 32，胶囊，`surface-container-highest`）；**最多保留 500 行**，超出丢头部 |
| 12 | **空状态 Empty** | 垂直居中，上下 48 | 左右 32，居中 | 标题 `titleMedium` + 说明 `bodyMedium` on-surface-variant（≤2 行） | — | 图标 48dp（`outline` 色，非彩色）；可选 1 个次按钮；文案给"下一步动作"，不写"暂无数据" |
| 13 | **加载态 Loading** | 行内弧 16dp；区块骨架条 3 条（高 12/12/8，圆角 full，宽 100%/70%/40%） | 同宿主 | 不写字，或 `bodySmall 读取中…` | full | 线性不确定进度条高 2dp、`primary` 30% 底 + 30% 亮段循环 900ms；**只在操作 >400ms 时出现**，避免闪烁；必须提供"取消"（`AsyncTask` 不支持时用标志位 + 关闭 socket） |
| 14 | **错误态 Error** | 行内条高自适应，最小 44 | 12 四边 | `bodyMedium` `on-error-container`，左侧 16dp `error` 图标 | 12 | 底 `error-container`；右侧 `重试` 文字按钮 `error` 色；**同一错误 3s 内只显示一次**；不可恢复错误升级为满宽条 + 复制错误码 |
| 15 | **连接状态 Pill** | 高 28，胶囊 | 左右 12 | `labelMedium` 12/16 600 | full | 已连接 = `success` 点 + `已连接 1080p60`，底 `success-container`；连接中 = `warning` 点闪烁（800ms）+ `连接中…`；断开 = `error` 点 + `未连接`，底 `error-container`；点击跳状态页；**永远出现在顶栏，任何 tab 都在** |
| 16 | **对话框 Dialog** | 宽 = 屏宽-48，最大 480 | 24 四边 | 标题 `titleLarge`；正文 `bodyMedium` | 24 | 底 `surface-container-high`；遮罩 `scrim`；按钮右对齐，危险动作用 `error` 文字色；**只在不可撤销操作使用**（重置校正、强制停止） |

**全局规则**：
- 卡片内的按钮组：一行最多 3 个，超过就换成"更多 ⋯"或无框列表项。
- 同一行内按钮宽度：主次不等宽（主 2 : 次 1），不再全部 `weight=1`。
- 所有 `TextView` 的 `height` 用 `wrap_content` + `minHeight`，否则系统字体放大到 1.3x 会被裁字。

---

## 4. 信息架构

### 4.1 现状问题

5 个平级 tab（控制/状态/增强/投屏/工具）里，"增强"和"工具"是**一次性调机功能**（自动梯形校正、帧率、分辨率、Shizuku 卸载预装），"控制/投屏"是**每次看片都用**。两者混在同一层导航，导致高频动作被低频功能稀释；且 5 个 tab 在窄屏上单项仅 72dp 宽，触控达标但标签易断行。

### 4.2 建议：4 个 tab（3–5 的上限内，M3 Navigation Bar 允许 3–5 个目的地）

```
[ 控制 ]  [ 状态 ]  [ 投屏 ]  [ 工具 ]
   常用     查阅      常用      低频
```

- **控制**（默认落地页）：遥控 + 音量/亮度/对焦，屏内用分段控件分「遥控 / 画面 / 校正」
- **状态**：17 项数据 + 刷新 + 复制
- **投屏**：一键推流 + 参数 + 日志
- **工具**：`增强`（梯形/帧率/分辨率/内存）与 `原有工具`（Shizuku/自定义命令）用**顶部二级分段控件**切换：`[ 调机 ] [ 系统 ]`

理由：投屏与遥控是同一使用时段内的两个动作，必须同层；调机只在初次安装/搬家后动一次，可以两层。

### 4.3 图标方案（无库、无 vector drawable 依赖）

三种手段，按优先级：

1. **自绘 Path 图标（推荐，主用）**
   一个 `IconView extends View`，24dp 画布，`Paint.Style.STROKE`、`strokeWidth=2dp`、`CAP_ROUND`、`JOIN_ROUND`，颜色 `setColorFilter(role)`。几何描述写死成 `float[][]`（点序列）或 `Path` 构造块。优点：完全可控、可染色、任意 dpi 清晰、无字体差异。

   | 图标 | 24×24 网格描述 |
   |---|---|
   | 控制/方向 | 外圈 `M12,3 L21,12 L12,21 L3,12 Z`（菱形），中心 `M12,9 L15,12 L12,15 L9,12 Z` |
   | 状态/仪表 | `M4,18 A8,8 0 0 1 20,18`（半圆弧）+ 指针 `M12,18 L16,11` |
   | 投屏 | 矩形 `(3,5)-(21,17)` r=2 + 右下 WiFi 弧 2 条 |
   | 工具/扳手 | `M14,4 a4,4 0 0 1 5,5 l-9,9 -4,1 1,-4 z` 简化折线 |
   | 返回 | `M15,5 L8,12 L15,19` |
   | 首页 | `M4,11 L12,4 L20,11 L20,20 L4,20 Z` |
   | 播放/暂停 | 三角 `M8,5 L19,12 L8,19 Z` / 双竖条 |
   | 音量 | 喇叭梯形 + 2 条弧 |
   | 对焦 | 十字准星 + 4 角刻度 |

2. **Unicode 几何字符（仅用于方向盘/箭头类）**
   `▲ ▼ ◀ ▶ ● ✕` 在 `sans-serif` 里字形稳定、可染色、任意缩放不失真。**限制**：这些字符的视觉重量随字体不同，行高需 `includeFontPadding=false` + `setIncludeFontPadding` 后手动居中（`gravity=CENTER` + 固定 `height`）。
   - 允许：`▲▼◀▶ ● ✕ ✓ ＋ −`
   - 禁止：任何 emoji（🔌📺🔊）——emoji 渲染为彩色位图，无法 `setColorFilter` 染成主题色，且各 OEM 字形差异大（三星/小米/华为三套画风），在深色底上会形成突兀的彩色斑块。

3. **形状 Drawable（少量）**
   状态点、分隔线、竖条用 `GradientDrawable`（OVAL / RECTANGLE + cornerRadius），零成本。

**图标尺寸规范**：24dp（标准）、20dp（行内）、32dp（方向盘图标）、48dp（空状态）。图标与文字的间距固定 4dp 或 8dp。每个图标必须配 `setContentDescription("...")`；纯装饰图标设 `null` 并把 `importantForAccessibility=NO`。

---

## 5. 关键页面线框

> 统一骨架：`顶栏 44dp`（固定）+ `内容 ScrollView` + `底部导航 80dp`（固定）。内容区视口 ≈ 屏高-124dp。

### 5.1 控制页（默认页 · 拇指区优先）

```
┌──────────────────────────────────────────────┐ 44dp 顶栏 surface-bright
│ EF-52  ●已连接 1080p60            ⚙  ⋯     │  pill 可点→状态页
├──────────────────────────────────────────────┤ ← 以上"只读"，以下"操作"
│  ┌ 遥控 ┬ 画面 ┬ 校正 ┐                      │ 44dp 分段控件
│                                              │
│              ┌───────────┐                   │
│              │     ▲     │                   │ D-pad 外径 232dp
│              │  56×56    │                   │ 圆心距底 ≈ 300dp
│      ┌───────┤           ├───────┐           │
│      │   ◀   │  ┌─────┐  │   ▶   │           │ 单臂 56×56（热区 64）
│      │ 56×56 │  │  ●  │  │ 56×56 │           │ 中心确定 72×72
│      └───────┤  │ 确定 │  ├───────┘           │
│              │  └─────┘  │                   │
│              │     ▼     │                   │
│              └───────────┘                   │
│                                              │
│   ┌──────┐ ┌──────┐ ┌──────┐ ┌──────┐        │ 48dp 高，4 等分
│   │ 返回 │ │ 菜单 │ │ 首页 │ │ 静音 │        │ 间距 8dp
│   └──────┘ └──────┘ └──────┘ └──────┘        │
│                                              │
│   音量  ──────────●──────────             42 │ 56dp 行
│   亮度  ──────●──────────────            75% │ 56dp 行
│                                              │
│   触控板（鼠标模式）              [ 开关 ]    │ 开关行 56dp
│  ┌────────────────────────────────────────┐  │ 仅在"遥控"段展开
│  │                                        │  │ 高 140dp
│  └────────────────────────────────────────┘  │
├──────────────────────────────────────────────┤
│  ▣ 控制    ◔ 状态    ▢ 投屏    ⚒ 工具        │ 80dp 导航条
└──────────────────────────────────────────────┘
```

交互说明：
- **默认落地在「遥控」段**。D-pad 圆心尽量低：`gravity=bottom` + 距导航条 24dp，实机拇指无需换握。
- D-pad 支持"单击 + 长按连发（400ms 后每 120ms）"，只对 ▲▼◀▶ 生效；长按时 `performHapticFeedback` 每 3 次触发一次，避免连续震。
- 方向键区支持**整块触摸板手势**：`TouchpadView` 内滑动 = 移动指针（现有能力），单击 = 确定，双击 = 双击，长按 = 长按。为避免与单击冲突，滑动手势阈值 12dp。
- 顶部 pill 是唯一常驻状态入口；任何页面点它都跳到状态页并自动刷新。
- 「画面」段：亮度滑块（50–100）、RGB 三点输入、画面偏好、动态对比（分段控件 关/中/高）、画面静音开关行。去掉"应用亮度"按钮——滑块 `onStopTrackingTouch` 即下发，防抖 300ms。
- 「校正」段：对焦（自动对焦主按钮 + −/+ 两个 icon button + 位置读数）、梯形（放大/缩小 + 四向微调，2×3 网格，每键 56dp）、重置校正（危险按钮，二次确认）。
- 离开页面时若滑块正在拖拽，先提交再销毁 View，避免"没生效"（现有 `switchTab` 直接 `removeAllViews` 会丢这个动作）。

### 5.2 状态页（17 项数据）

```
┌──────────────────────────────────────────────┐
│ 状态                            ⟳ 刷新全部   │ 44dp
├──────────────────────────────────────────────┤
│  ● 已连接     ◐ 光机正常     ◑ 校正 已生效   │ 3 个 pill 横排 40dp
│                                              │
│ ┌ 设备 ────────────────────────────────────┐ │ 卡片 r16 p16
│ │ 型号            EPSON EF-52              │ │ 44dp 行
│ │ 序列号          XXXX1234      ⧉          │ │ 等宽 + 可复制
│ │ 固件版本        1.23                     │ │
│ │ 待机模式        节能                     │ │
│ └──────────────────────────────────────────┘ │
│ ┌ 光机 ────────────────────────────────────┐ │
│ │ 亮度            75 %                     │ │
│ │ 光源时长        128 h                    │ │
│ │ 投射距离        1840 mm                  │ │
│ │ 自动对焦        开                       │ │ ← 开=success 文字+✓
│ │ 焦点位置        POS 42 / RANGE 0-99      │ │
│ │ 色温            标准                     │ │
│ │ RGB 增益        100 100 100              │ │
│ └──────────────────────────────────────────┘ │
│ ┌ 画面 ────────────────────────────────────┐ │
│ │ 投影方式        正投                     │ │
│ │ 画面偏好        35                       │ │
│ │ 动态对比        中                       │ │
│ │ 画面静音        关                       │ │
│ │ 自动校正        开                       │ │
│ │ 校正值          (12 项)        展开 ⌄    │ │ ← 折叠长列表
│ └──────────────────────────────────────────┘ │
│                                              │
│  最近刷新 21:04:11 · 全部读取用时 3.2s       │ 12sp muted
├──────────────────────────────────────────────┤
│  ▣ 控制    ◔ 状态    ▢ 投屏    ⚒ 工具        │
└──────────────────────────────────────────────┘
```

交互说明：
- **17 项按语义分 3 组卡片**（设备 4 / 光机 7 / 画面 6），不再是一整块等宽 `TextView` 转储。分组是本次最大的可读性改善。
- 每行 `label 左 / value 右`，值 `MONOSPACE` 等宽右对齐，纵向形成"数值列"，扫读速度快 2 倍以上。
- 未知/读取失败的值显示 `—` 而不是 `null`；该行整行变 `warning` 色并在顶部 pill 里累计"2 项未读到"。
- 校正值 12 项默认折叠（"展开 ⌄"），点开展开为 2 列网格。避免单卡片过长淹没其他组。
- 刷新中：卡片切换为 3 条骨架条（120/100/60 宽），已读到的分组立即显示，未读到的继续骨架——**不要整页转圈**。
- 点击任意行复制该行 `label: value`，出现 2s 内联 `已复制`。
- 「刷新全部」是唯一的 primary 动作，放顶栏右侧（图标 + 文字）。

### 5.3 增强页（并入「工具 → 调机」）

```
┌──────────────────────────────────────────────┐
│ 工具                                   ⓘ    │
│  ┌ 调机 ┬ 系统 ┐                             │ 分段控件
├──────────────────────────────────────────────┤
│ ● ADB 已连接  192.168.1.42:5555   [连接][详情]│ 状态行 + 2 次按钮
│                                              │
│ ┌ 梯形校正 ──────────────── [自动校正] ────┐ │ 主按钮在卡头右侧
│ │ 校正状态      开关 1 · 值 12 · 开机校正 开│ │
│ │  [读取状态]  [重置校正]  ← 危险按钮右侧   │ │
│ └──────────────────────────────────────────┘ │
│ ┌ 帧率 ────────────────────────────────────┐ │
│ │  ┌ 50Hz ┬ 60Hz ┬ 自动 ┐     当前 60Hz     │ │ 分段控件 + 值
│ └──────────────────────────────────────────┘ │
│ ┌ 分辨率 ──────────────────────────────────┐ │
│ │  ┌ 4K ┬ 2K ┬ 1080p ┬ 720p ┐               │ │ 4 段，横向可滚
│ │  当前 Override 1920×1080 · 物理 3840×2160 │ │ bodySmall
│ │  [恢复物理分辨率]                         │ │ 次按钮，全宽
│ └──────────────────────────────────────────┘ │
│ ┌ 内存 ────────────────────────────────────┐ │
│ │ 可用 1.2 GB / 3.8 GB    [一键清理]        │ │
│ │ 包名 [com.example.app        ] [强制停止] │ │ 输入框 + 次按钮
│ └──────────────────────────────────────────┘ │
│                                              │
│ 执行日志                            [清空]   │
│ ┌──────────────────────────────────────────┐ │
│ │ ▸ 自动校正：NOTIFY_AUTO_CORRECTION → 200 │ │ 日志区
│ │ ▸ 读校正：开关=1 值=12 开机=开            │ │
│ │ ▸ 帧率：peak_refresh_rate=60 → 已生效     │ │
│ └──────────────────────────────────────────┘ │
├──────────────────────────────────────────────┤
│  ▣ 控制    ◔ 状态    ▢ 投屏    ⚒ 工具        │
└──────────────────────────────────────────────┘
```

交互说明：
- 一次性操作（自动校正、清理内存）是**主按钮**；读取类（读取状态）降为次按钮，不再与主操作同权重。
- 危险操作（重置校正、强制停止）用 `error-container` 底 + 二次确认对话框，且在卡片最右/最下，不与主操作相邻。
- 帧率/分辨率改为分段控件（单选），当前值显示在段右侧而非按钮文字里（现有做法把状态写进按钮 label，切换后标签过期）。
- 日志区常驻底部，**切页不清空**（现有 `switchTab` 置空 `enhanceOut` 会让用户回来看不到结果）。改为写入一个成员 `StringBuilder` + 切页时重建。
- 「系统」段放原有 Shizuku/自定义命令/复制卸载清单，结构与"调机"一致：状态行 + 输入 + 主按钮 + 日志。

### 5.4 投屏页

```
┌──────────────────────────────────────────────┐
│ 投屏                                    ⟳   │ 44dp
├──────────────────────────────────────────────┤
│ ┌ 投屏状态 ────────────────────────────────┐ │ 主卡片 r16
│ │  ● 推流中                                │ │ titleLarge + 色点
│ │  1280×720 · 5 Mbps · 30 fps · 延迟 62ms  │ │ bodyMedium 等宽
│ │  已持续 00:12:41                         │ │
│ └──────────────────────────────────────────┘ │
│                                              │
│         ┌──────────────────────────┐         │
│         │       开始投屏           │         │ 主按钮 56，全宽-32
│         └──────────────────────────┘         │ 推流中变为"停止投屏"
│         [ 系统无线投屏 ]  [ 高级设置 ⋯ ]     │ 2 个次按钮 48 高
│                                              │
│ ┌ 参数 ────────────────────────────────────┐ │
│ │ 分辨率    自动（≤1920 长边）      改 ⌄    │ │ 折叠
│ │ 码率      5 Mbps                         │ │
│ │ 帧率      30 fps                         │ │
│ │ 接收端    com.dsh.receiver · 已拉起      │ │
│ └──────────────────────────────────────────┘ │
│                                              │
│ 推流日志                            [清空]   │
│ ┌──────────────────────────────────────────┐ │
│ │ 21:03:02 握手 EF52CAST 1 1280 720        │ │ 12/18 等宽
│ │ 21:03:03 首帧已发送                       │ │
│ │ 21:03:40 丢帧 2（网络抖动）  warn 色      │ │
│ └──────────────────────────────────────────┘ │
├──────────────────────────────────────────────┤
│  ▣ 控制    ◔ 状态    ▢ 投屏    ⚒ 工具        │
└──────────────────────────────────────────────┘
```

交互说明：
- 主按钮是**唯一的开始/停止入口**，状态互斥（推流中不显示"开始"，避免双触发）。
- 系统屏幕录制授权弹窗是系统行为，无法美化；在按钮按下后立即把按钮切为 `loading`（"等待授权…"），减少用户以为没反应而连点。
- 状态卡里的持续时长每秒递增（`postDelayed` 1000ms，且 `switchTab` 时 `removeCallbacks`，现有 `castTicker` 已具备该机制）。
- 断线自动重连期间状态点为 `warning` 闪烁 + 文案"重连中（第 2 次）"，不要显示"失败"（现有实现已经区分主动停止，继续保持）。
- 「高级设置」折叠：手动选分辨率/码率/帧率，默认折叠，避免误导普通用户。

### 5.5 工具「系统」段（补充，供实现参考）

```
┌──────────────────────────────────────────────┐
│ 工具                                   ⓘ    │
│  ┌ 调机 ┬ 系统 ┐                             │
├──────────────────────────────────────────────┤
│ ● Shizuku 已授权  uid=2000   [检查][授权]    │
│ ┌ 预装清理 ────────────────────────────────┐ │
│ │  [一键清理]  [回滚]                      │ │ 主 2 : 次 1
│ └──────────────────────────────────────────┘ │
│ ┌ 自定义命令 ──────────────────────────────┐ │
│ │ [pm list packages -3                  ]  │ │ 输入框 48 高 mono
│ │  [执行]                                  │ │
│ └──────────────────────────────────────────┘ │
│ 输出                                         │
│ ┌──────────────────────────────────────────┐ │
│ │ （等宽滚动区，最多 40% 屏高）             │ │
│ └──────────────────────────────────────────┘ │
│  [复制卸载清单] [复制保留清单] [复制回滚]    │ │ 3 次按钮，换行
└──────────────────────────────────────────────┘
```

---

## 6. 拇指可达性

- **分区**（屏高 h，1080p 手机约 800dp 逻辑高）：
  - `0 ~ 0.4h`：只读区（顶栏、状态 pill、页面标题）。
  - `0.4h ~ 0.75h`：可及区（卡片列表、次要动作）。
  - **`0.75h ~ 1.0h`：主操作区**（D-pad、主按钮、滑块）。单手使用时最舒适的是**底部 1/3 + 持机侧边弧线**，超出一半屏高的位置需要换握（[Hoober 触控研究](https://alistapart.com/article/how-we-hold-our-gadgets/) 与 2025 更新的复述：[75% 的手机交互用单拇指](https://feed.muz.li/category/blog/)）。
- **主操作位置**：D-pad 圆心在距底 `≈180~220dp` 处（避开导航条 80dp + 安全距离）。主按钮（开始投屏/自动校正）不做"吸底悬浮"——会遮挡导航条；放在内容区可见范围内且保证滚动到底时仍可见。
- **最小点击区**：48×48dp 硬底线；D-pad 单臂 64、中心 72；相邻热区间距 ≥8dp（方向盘用 12dp 防"想按确定按到上"）。
- **长列表组织**：状态页 17 项用"3 组卡片 + 折叠"，单卡片最多 7 行；日志区固定高度内部滚动，不拉长页面；任何情况下**不让用户为了找主操作而滚过一屏半**。
- **手势冲突**：`TouchpadView` 的滑动与页面 `ScrollView` 的滑动必须隔离——触摸板区域内 `requestDisallowInterceptTouchEvent(true)`，否则拖指针会带动页面滚动（这是现有实现最容易出的 bug 之一）。
- **左右手**：D-pad 居中，不偏向任何一侧；如后续要加"单手模式"，用顶栏 `⋯` 里的开关把 D-pad 整体 `translationX` 偏到持机侧 ±40dp，不做双布局。

---

## 7. 无障碍与可读性

### 7.1 对比度（实测值，全部为本文 token 实际计算，非估算）

| 组合 | 比值 | 判定 |
|---|---|---|
| `on-surface #E6EAF2` / `surface #0E1116` | **15.68:1** | AAA 富余 |
| `on-surface #E6EAF2` / `surface-container #171C24` | **14.18:1** | AAA |
| `on-surface-variant #B3BDCC` / `surface-container` | **9.01:1** | AAA |
| `primary #7FD9F5` / `surface-container` | **10.71:1** | AAA |
| `on-primary #06202B` / `primary #7FD9F5` | **10.52:1** | AAA |
| `error #FFB4AB` / `surface-container` | **10.07:1** | AAA |
| `success #8FE0A8` / `surface-container` | **10.91:1** | AAA |
| `warning #FFC46B` / `surface-container` | **10.88:1** | AAA |
| `outline #6B7787` / `surface`（非文本） | **4.15:1** | 达标（≥3:1） |
| `disabled #69737F` / `surface-container` | 3.55:1 | 仅限"不可用"状态 |

标准依据：正文 4.5:1、大字（≥18pt 或 ≥14pt 粗体）3:1（[WCAG 1.4.3](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html)）；UI 组件边界与状态 3:1（[非文本对比度](https://developer.chrome.com/docs/modern-web-guidance/guides/visual-design/color)）。本方案把正文目标抬到 **7:1 以上**，因为暗环境 + 投影仪余光会进一步压低有效对比。

### 7.2 检查清单

- [ ] 所有正文 ≥ 14sp，辅助 ≥ 12sp，11sp 只用于角标；单位与数值分离（`75` 用 titleMedium，`%` 用 bodySmall）。
- [ ] 字号用 `SP`，布局用 `wrap_content` + `minHeight`，系统字体放大到 1.3x/2.0x 不裁字、不重叠（逐页验证状态页、日志区、分段控件标签）。
- [ ] 所有可点元素热区 ≥ 48×48dp；相邻热区间 ≥ 8dp。
- [ ] 状态不只靠颜色：已连接 = 绿点 + "已连接" + 分辨率文本；开/关 = 色 + `开/关` 字；错误 = 红 + 图标 + 文案。
- [ ] 每个 icon button 有 `contentDescription`（例："音量加"）；纯装饰图标 `importantForAccessibility=NO`。
- [ ] 方向键用 4 个独立 `Button`，不用"整块 Canvas 自绘"（自绘会丢失 TalkBack 的节点粒度）；若自绘，必须实现 `ExploreByTouchHelper` 或至少给父容器 `contentDescription` + 点击分流。
- [ ] `switchTab` 切换页面时把焦点移到新页标题（`title.setFocusableInTouchMode(true); title.requestFocus()`），TalkBack 用户不会"卡在旧页"。
- [ ] 日志区内容变化不主动朗读（`accessibilityLiveRegion=NONE`），只有错误提升为 `assertive` 播报。
- [ ] 触觉反馈：所有"按了会改变远端设备状态"的按键都有 `KEYBOARD_TAP` 震动；用户可在系统设置里关掉，不依赖它。
- [ ] 动画时长 ≤ 300ms；系统开启"移除动画"（`Settings.Global.ANIMATOR_DURATION_SCALE=0`）时全部动效降为瞬时（读 `ValueAnimator.areAnimatorsEnabled()`）。
- [ ] 危险操作必须二次确认，且确认对话框里的动词具体（"重置全部校正"而非"确定"）。
- [ ] 页面上没有任何"只有长按才能用"的功能；长按只作为加速器，单击必须有完整路径。

---

## 8. 投屏接收端 HUD（投影仪全屏画面）

场景：手机推流到投影仪，用户正看大屏。HUD 的职责是**告知链路状态**，绝不能抢画面注意力。原则：**默认不可见，只在事件发生时短暂出现**。

### 8.1 组成

```
┌────────────────────────────────────────────────────────────┐
│  ╭─────────────────────────╮                    (安全区 5%) │
│  │ ● 投屏中  1280×720 30fps│  ← 状态胶囊：左上，距边 5%      │
│  ╰─────────────────────────╯                               │
│                                                            │
│                                                            │
│                    ┌──────────────────────┐                │
│                    │   已连接 · 5 Mbps    │  ← 事件 toast   │
│                    └──────────────────────┘     底部居中    │
│                                                            │
│                                       62ms ▮▮▮▮▯  ← 右下  │
└────────────────────────────────────────────────────────────┘
```

| 元素 | 位置 | 尺寸 | 样式 | 行为 |
|---|---|---|---|---|
| 状态胶囊 | 左上，距边 5% | 高 40dp（1080p 下 ≈ 40px×dpi） | 底 `#000` 60%、文字 18sp、`#E6EAF2`、圆角 full；左侧 8dp 状态点 | 连接建立后显示 3s，然后淡出（200ms）到 20% 不透明度，5s 后完全隐藏 |
| 事件 toast | 底部居中，距底 8% | 高 48dp | 同上底衬，文字 20sp | 每次状态变化显示 2.5s：`已连接`、`重连中（第 n 次）`、`推流已停止`、`分辨率已切换 720p` |
| 链路指标 | 右下，距边 5% | 文字 16sp 等宽 + 5 格信号条 | 同底衬 | 异常（延迟 >150ms 或丢帧）时**转为常显**，颜色 `warning`；恢复后 10s 隐藏 |
| 断流提示 | 居中 | 全屏 30% 黑遮罩 + 中心文字 24sp | `信号中断，正在重连…` | 断开 >2s 才显示，避免抖动闪烁；重连成功立即消失 |

### 8.2 硬性规则

1. **必须有安全区**：投影仪普遍有 3~8% 过扫描（overscan），所有 HUD 元素距边 ≥5% 屏宽。1080p 下 ≈ 96px。
2. **不画常驻进度条/边角水印**：投影仪长时间显示静止高亮元素会留残影（尤其 LCD 面板），因此 HUD 必须能完全隐藏，且隐藏时是"完全不绘制"而非 `alpha=0`（省 GPU + 避免残影）。
3. **底衬用 scrim 不用描边**：画面上任何亮部都可能吞掉文字，因此 HUD 一律垫 `#000` 60% 圆角底，不做投影（投影在投影仪上等于两次失真）。
4. **颜色只做辅助**：`●` 点 + 文案同时表达状态；色弱观众与偏色投影（EF-52 的"动态对比"会压暗暗部）下仍可读。
5. **文字大小按"观看距离"而非"像素密度"**：用户距 100 寸画面 ~3m，HUD 正文不小于屏高的 1.6%（1080p ≈ 17px ≈ 18sp 逻辑）。状态胶囊文字 18sp、toast 20sp、断流提示 24sp。
6. **不接收遥控、不显示遥控 UI**：HUD 纯展示层，`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`，避免抢走 `SurfaceView` 的触摸（接收端是纯播放端）。
7. **与手机端一致的状态词汇**：手机端"重连中（第 2 次）"、HUD 也必须是同一句，避免用户在两块屏上读到两种说法。
8. **首帧前不显示黑屏**：握手到首帧之间（通常 <1s）显示深灰底 `#0E1116` + 中心小号 `等待画面…`，而不是纯黑（纯黑会让用户以为投影仪关机）。

---

## 9. 参考来源

**Material Design 3 官方 / 平台规范**
1. Color roles（26 个语义角色与分组）— https://m3.material.io/styles/color/roles
2. Shape：corner radius scale（0/4/8/12/16/20/28/32/48）— https://m3.material.io/styles/shape/corner-radius-scale
3. Shape 总览（M3 Expressive 2025 新增角半径 token）— https://m3.material.io/styles/shape
4. Easing and duration tokens — https://m3.material.io/styles/motion/easing-and-duration/tokens-specs
5. Motion tokens 数值（short1=50 … long4=600，emphasized 曲线）— https://android.googlesource.com/platform/frameworks/support/+/0f002d9ff8b439c32611f6a04e72955b6946161a/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/MotionTokens.kt
6. Type scale 默认值（displayLarge 57/64 … labelSmall 11/16）与"色调高度"（tonal elevation）— https://developer.android.google.cn/jetpack/compose/designsystems/material3
7. Navigation bar 规格（3–5 个目的地、80dp 高、64×32 激活指示器）— https://github.com/material-components/material-components-android/blob/master/docs/components/BottomNavigation.md
8. Slider 规格（track/handle/stop indicator，M3 Expressive 变体）— https://github.com/material-components/material-components-android/blob/master/docs/components/Slider.md

**深色主题与 elevation**
9. 深色下 elevation 用"更亮的 surface"而非阴影（surface-0 #121212 → surface-5 #2c2c2c 的 5%~11% 白叠加）— https://github.com/curiositech/windags-skills/blob/main/skills/dark-mode-design-expert/references/elevation-strategies.md
10. M3 深色 baseline 角色值（surface #141218 / surfaceContainerLowest #0F0D13 / outline #938F99 / error #F2B8B5）— https://flutter.googlesource.com/mirrors/packages/+/refs/heads/main/packages/material_ui/tool/gen_defaults/temporarily_excluded/generated/color_scheme_defaults.g.dart

**状态层与交互反馈**
11. State layer 不透明度（hover 0.08 / focus 0.12 / pressed 0.16 / disabled 0.38）— https://pub.dev/documentation/flutter_mcp_ui_core/latest/flutter_mcp_ui_core/StateLayerOpacity-class.html
12. `RippleDrawableCompat`：原文明确它"不提供按下涟漪动画"，这正是需要用 framework 原生 `RippleDrawable` 而非 compat 的原因 — https://developer.android.google.cn/reference/com/google/android/material/ripple/RippleDrawableCompat

**触控目标与拇指可达性**
13. 最小触控目标 48×48dp；触控目标建议 7–10mm — https://m1.material.io/layout/metrics-keylines.html
14. `minimumInteractiveComponentSize`（48dp 是系统在触摸输入层的下限）— https://developer.android.google.cn/reference/kotlin/androidx/compose/material3/minimumInteractiveComponentSize.modifier
15. Hoober：49% 单手、36% 单手持握另一手操作、15% 双手；拇指承担主要操作 — https://alistapart.com/article/how-we-hold-our-gadgets/
16. 2025 更新复述：75% 交互用单拇指，舒适区为屏幕下 1/3 + 持机侧弧线，顶部 40% 是"死区" — https://feed.muz.li/category/blog/
17. 手机遥控 TV App 实录（按键热区 ≥48dp、触控板相对位移、绝对坐标失败）— https://blog.zlion.top/posts/design-a-tv-remote-app/

**对比度与无障碍**
18. WCAG 2.2 SC 1.4.3 Contrast (Minimum)：正文 4.5:1、大字 3:1 — https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html
19. WCAG 技术 G145（大字 3:1 的适用条件：≥18pt 或 ≥14pt 粗体）— https://www.w3.org/WAI/WCAG22/Techniques/general/G145
20. 非文本对比度 3:1（组件边界、状态指示）— https://developer.chrome.com/docs/modern-web-guidance/guides/visual-design/color

**设备状态类 UI 的文案与布局参考**
21. HarmonyOS 实时状态控件规范（状态文字 18sp、副标题 12sp、功能按钮 48×48、深色模式 86%/60% 不透明度分层）— https://device.harmonyos.com/cn/docs/devicepartner/devicepartner-guides/uxdesign-component-5-0000001209981469

---

## 附录 A：落地顺序建议（不改逻辑的前提下）

1. 新建 `Tokens.java`：26 个颜色常量 + 9 个字号常量 + 间距/圆角/时长常量 + `TextView t(ctx, role)`、`Button btn(ctx, style)` 等工厂（**只新增文件，不碰现有类**）。
2. 顶栏 + 底部导航条替换现有 `tabBar`（`switchTab` 的 key 从 5 个减到 4 个，`enhance`/`tools` 合并）。
3. 逐页替换：先状态页（纯展示、风险最低）→ 控制页（重排 D-pad）→ 投屏页 → 工具页。
4. 每个页面替换后跑一遍 §7.2 清单，重点验证：字体放大 1.3x、TalkBack 焦点、48dp 热区、按下反馈。
5. HUD 独立于手机端，最后做，只依赖接收端自己的状态回调。

## 附录 B：最小可复制的工厂方法签名（示意，非正式代码）

```java
// Tokens.java
static int dp(Context c, float v);                  // 统一 dp 换算
static TextView label(Context c, String s, String role, float sp, int weight);
static GradientDrawable round(float radiusDp, int fill, int strokeDp, int strokeColor);
static void press(View v, int baseHex, int pressHex, int radiusDp); // 方案B状态层
static void ripple(View v, int baseHex, int radiusDp);              // 方案A，API21+
static Button primary(Context c, String s);
static Button tonal(Context c, String s);
static View sectionHeader(Context c, String s);      // 3dp 竖条 + titleMedium
static View statusRow(Context c, String k, String v2, int tone);
static View sliderRow(Context c, String label, int min, int max, int val, Callback cb);
```

---

## 附录 C：与现有 `app/src/com/dsh/ef52/ui/Theme.java` 的对齐

> 编写本文时，实现侧已并行产出 `ui/Theme.java` + `ui/Ui.java`（token 常量 + 控件工厂），结构方向与本规范一致。**本文的 `Tokens` 即对应 `Theme`，本文的工厂方法即对应 `Ui.*`。** 下面是口径差异与需要修正的 5 处（对比度为实测值）。

| 项 | 实现现值 | 本规范建议 | 原因 |
|---|---|---|---|
| `ON_SURFACE_FAINT` | `#6B7684`（card 上 **3.70:1**，surface 上 4.10:1） | `#8A94A6`（6.18:1） | 3.70:1 低于正文 4.5:1 底线；该色用于时间戳/单位等"仍要读"的文字 |
| `LABEL` / `MONO` | `11f` | label `12f`、mono `12f`（行高 18） | 11sp 在 1080p 手机上已接近可读下限，日志与分段控件标签都是高频阅读内容 |
| `BTN_H` | `46` | `48`（视觉 48，热区 ≥48） | 46dp 低于 48dp 最小触控目标；若坚持 46，必须靠 `minHeight(48)` 或外层 padding 补足热区 |
| `OUTLINE` | `#2E3742`（surface 上 **1.57:1**） | 分隔线用 `#2C333E`；**需要被看见的边框（输入框、次按钮描边）用 `#6B7787`（4.15:1）** | 非文本对比度需 ≥3:1；1.57:1 的边框在暗环境等于不可见 |
| `STATE_LAYER` | `0x1FFFFFFF`（白色 12%） | 按下用 `primary` 16%：`0x297FD9F5`；hover 8% `0x147FD9F5`；focus 12% `0x1F7FD9F5` | M3 深色 state layer 取主色槽；白色叠加在 `primary-container` 上会变灰、在 `primary` 上会褪色 |
| `R_CARD` / `R_BUTTON` | `18` / `22` | 16 / full | 18 与 22 不在 M3 圆角阶梯上；按钮做胶囊（full）才能脱离"方块工程风" |
| `SECTION` | `12f` | `titleMedium 16f`（或 labelLarge 14 全大写） | 12sp 的区块标题与 bodySmall 同级，层级不成立 |

其余取值（`PRIMARY #7DD3FC`、`ON_PRIMARY #06202E`、`SUCCESS #7BD88F`、`WARNING #FFD180`、`ERROR #F2B8B5`、间距 S1–S6、`TOUCH_MIN 48`）实测对比度 9.8~14.2:1，可直接沿用；`PRIMARY` 与本文 `#7FD9F5` 属同一色相，二选一即可：推荐统一为 `#7DD3FC`，省一次改动（其 `onPrimary/primary` 为 10.05:1，同样达标）。
