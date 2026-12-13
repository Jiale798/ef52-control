# EF-52 命令审计表（真机验证）

- 目标机：EPSON EF-52 / 型号 `HB76` / Android 13 / 物理面板 3840×2160
- 地址：`192.168.0.136`（pjctl 8080 / ADB 5555）
- 审计时间：2026-12-13 15:06–15:35（Asia/Shanghai）
- 方法：每条命令发出后记录 HTTP 状态 + `resultCode` + `response`；**写操作一律「先读 → 写 → 回读 → 恢复 → 再回读」**。
  判定标准：`resultCode=0(SUCCESS)` **且** 回读值/可观测副作用真的变化 = 有效；只 SUCCESS 而读回不变 = **无效**。
- 未改动任何 `.java` 文件。

> 说明：pjctl 请求全部返回 `HTTP 200`（首次 401 为 Digest 质询，自动重试后 200），下表不再重复，只在异常处标注。

---

## 1. pjctl 只读命令（CONFIG_GET_*）

| 命令 | 期望效果 | 实测结果 | 是否有效 | 备注 |
|---|---|---|---|---|
| `CONFIG_GET_PRODUCT_NAME` | 返回型号 | `HB76` | ✅ 有效 | rc=0 |
| `CONFIG_GET_PJ_SNO` `1` | 返回序列号 | `XEQK591750L` | ✅ 有效 | 参数 `1` 必需 |
| `CONFIG_GET_LIGHT_TIME` | 光源使用时长 | `502 1828` | ✅ 有效 | 两位值含义未定（疑似 小时+分钟/次数） |
| `CONFIG_GET_LIGHT_OUTPUT` `0` | 当前亮度 | `80` | ✅ 有效 | 参数 `0` 必需 |
| `CONFIG_GET_PJ_STANDBY_MODE` | 待机模式 | `0` | ✅ 有效 | |
| `CONFIG_GET_MEASURE_DISTANCE` | 投射距离 | `1383.750000`（mm） | ✅ 有效 | |
| `CONFIG_GET_PJ_VER` `0` | 固件版本 | `67013464LJWWV123` | ✅ 有效 | |
| `CONFIG_GET_QC` | 梯形校正四角 | `4 32 1905 34 1801 1050 109 1050` | ✅ 有效 | 首值为模式位，其后为四角 x/y |
| `CONFIG_GET_AUTO_FOCUS` `0` | 自动对焦开关 | `1` | ✅ 有效 | |
| `CONFIG_GET_FOCUS` `POS` | 镜头位置 | `166` | ✅ 有效 | 数值为相对脉冲，重置校正后参考系会变 |
| `CONFIG_GET_COLOR_TEMP` | 色温档 | `1` | ✅ 有效 | |
| `CONFIG_GET_COLOR_GAIN` `0` | RGB 增益 | `100 100 100` | ✅ 有效 | |
| `CONFIG_GET_PROJECTION` | 投影方式 | `0` | ✅ 有效 | |
| `CONFIG_GET_PICTURE` | 画面偏好 | `35` | ✅ 有效 | |
| `CONFIG_GET_DYNAMIC_CONTRAST` | 动态对比 | `2` | ✅ 有效 | |
| `CONFIG_GET_VMUTE` | 画面静音状态 | `0` | ✅ 有效 | 只读没问题，问题在 SET（见 §2） |
| `CONFIG_GET_AUTO_CORRECTION` | 自动校正开关 | `1` | ✅ 有效 | |
| `CONFIG_GET_REFRESH` | 刷新定时（小时） | `3` | ✅ 有效 | **源码未使用此读接口**，但可用 |
| `CONFIG_GET_AMBIENT_LIGHT`（无参） | 氛围灯状态 | `resultCode=1` / `configResultCode=FAIL` | ❌ 失败 | 源码/UI 未调用，实际不存在这个签名 |
| `CONFIG_GET_AMBIENT_LIGHT` `0` | 氛围灯状态 | `0 070 0 4 0 254 4 200 1 0 0 0` | ✅ 有效 | **带 `0` 才可用**；用于氛围灯回读验证 |

## 2. pjctl 写命令（CONFIG_SET_* / NOTIFY_*）

| 命令 | 期望效果 | 实测结果 | 是否有效 | 备注 |
|---|---|---|---|---|
| `CONFIG_SET_LIGHT_OUTPUT` `60` | 亮度变 60 | 读回 `80 → 60` | ✅ 有效 | 已恢复 **80**，全程未出现黑屏 |
| `CONFIG_SET_VMUTE` `1` | 画面静音（黑屏/冻结） | rc=0，读回 `0 → 0`；截图大小 2036KB、md5 连续 4.5s 不变 | ❌ **无效** | 连发两次同样无效；投影仪画面照常输出 |
| `CONFIG_SET_VMUTE` `0` | 取消静音 | 读回 `0 → 0` | ➖ 无法判定 | 本来就没静音，SET 1 从未生效 |
| `CONFIG_SET_DYNAMIC_CONTRAST` `0` | 对比关 | `2 → 0` | ✅ 有效 | |
| `CONFIG_SET_DYNAMIC_CONTRAST` `1` | 对比中 | `0 → 1` | ✅ 有效 | |
| `CONFIG_SET_DYNAMIC_CONTRAST` `2` | 对比高 | `1 → 2` | ✅ 有效 | 已恢复 2 |
| `CONFIG_SET_PICTURE` `6` | 画面偏好 6 | `35 → 6` | ✅ 有效 | |
| `CONFIG_SET_PICTURE` `35` | 画面偏好 35 | `6 → 35` | ✅ 有效 | 已恢复 35 |
| `CONFIG_SET_PROJECTION` `1` | 背投 | `0 → 1` | ✅ 有效 | |
| `CONFIG_SET_PROJECTION` `2` | 吊装正投 | `1 → 2` | ✅ 有效 | |
| `CONFIG_SET_PROJECTION` `3` | 吊装背投 | `2 → 3` | ✅ 有效 | |
| `CONFIG_SET_PROJECTION` `0` | 正投 | `3 → 0` | ✅ 有效 | 已恢复 0 |
| `CONFIG_SET_COLOR_GAIN` `100 100 100` | RGB 增益 | 与当前值相同，读回不变 | ➖ 无法判定 | 同值写入，不能区分"命令无效"与"无变化" |
| `CONFIG_SET_COLOR_GAIN` `90 95 100` | 改变增益 | `100 100 100 → 90 95 100` | ✅ 有效 | 用差异值补证命令本身有效 |
| `CONFIG_SET_COLOR_GAIN` `100 100 100`（恢复） | 复原 | `90 95 100 → 100 100 100` | ✅ 有效 | 已恢复 |
| `CONFIG_SET_FOCUS` `INC` | 焦点步进 + | `166 → 167 → 168` | ✅ 有效 | 单步约 +1 |
| `CONFIG_SET_FOCUS` `DEC` | 焦点步进 − | `168 → 158` | ✅ 有效 | 步长不稳定（−1 ~ −10，镜头运动中读数） |
| `CONFIG_SET_FOCUS` `MAX` | 对焦到底 | `158 → 189`（后续读到 58，仍在动） | ✅ 有效 | **不是绝对极值**，只是大幅移动 |
| `CONFIG_SET_FOCUS` `MIN` | 对焦到顶 | `189 → 159` | ✅ 有效 | 同上，未到极值 |
| `CONFIG_SET_QC` `1 104` | 放大 | `4 32 1905 34 1801 1050 109 1050` → `0 30 1919 32 1813 1057 106 1057` | ✅ 有效 | |
| `CONFIG_SET_QC` `1 -104` | 缩小 | → `39 52 1880 54 1782 1039 137 1039` | ✅ 有效 | 步进不严格对称，回不到原值 |
| `CONFIG_SET_QC` `2 0 -13` | 上移 | 有余量时 `38 39 …`（y −13）；满幅（0/1079 贴边）时**读回不变** | ⚠️ 条件有效 | 满幅无余量时 SUCCESS 但无效 |
| `CONFIG_SET_QC` `2 0 13` | 下移 | 有余量时 y +13；满幅时不变 | ⚠️ 条件有效 | 同上 |
| `CONFIG_SET_QC` `2 -13 0` | 左移 | 有余量时 x −13；满幅时不变 | ⚠️ 条件有效 | 同上 |
| `CONFIG_SET_QC` `2 13 0` | 右移 | 有余量时 x +13；满幅时不变 | ⚠️ 条件有效 | 同上 |
| `CONFIG_SET_QC` `5` | 重置全部校正 | → `0 0 1919 0 1919 1079 0 1079`（全画幅） | ✅ 有效 | **有强副作用**，见 §5 |
| `CONFIG_SET_AMBIENT_LIGHT` `3 1 48` | 氛围灯开 | `…4 0 254…` → `…4 196 254…` | ✅ 有效 | 第 5 字段 0→196（点亮） |
| `CONFIG_SET_AMBIENT_LIGHT` `3 0 48` | 氛围灯关 | → 第 5 字段回 0 | ✅ 有效 | |
| `CONFIG_SET_AMBIENT_LIGHT` `9 40 48` | 亮度低 | 第 5 字段=39、第 8 字段 200→40 | ✅ 有效 | |
| `CONFIG_SET_AMBIENT_LIGHT` `9 200 48` | 亮度高 | 第 5 字段=200、第 8 字段=200 | ✅ 有效 | 已恢复为「关 + 200」 |
| `CONFIG_SET_REFRESH` `0 4` | 刷新定时 4h | 读回 `3 → 4` | ✅ 有效 | 已恢复 `0 3`（读回 3） |
| `NOTIFY_AUTO_FOCUS` | 触发自动对焦 | 镜头位置 `58 → 119 → 179 → 239 → 264` 后稳定（12s 内不变） | ✅ 有效 | 第一次测（POS=166 已合焦）看不出变化，先失焦再测才证实 |
| `NOTIFY_AUTO_CORRECTION` | 触发自动梯形校正 | 人为用 `2 0 -13` 扭曲后发送，QC 连续 3 次读回完全不变 | ❌ **无效** | 与 `EnhancePage` 里那句提示一致（该提示是准确的） |
| `CONFIG_SET_AUTO_CORRECTION` `0` / `1` | 关/开自动校正 | `1 → 0`、`0 → 1` | ✅ 有效 | **UI 未提供此写命令**，只有 GET |

## 3. NOTIFY_KEYEVENT 按键

| 命令 | 期望效果 | 实测结果 | 是否有效 | 备注 |
|---|---|---|---|---|
| `NOTIFY_KEYEVENT` `3` | 回桌面 | 焦点 `EPMenuMainActivity → com.ktcp.launcher` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `4` | 返回 | 菜单打开时焦点 `EPMenuMainActivity → launcher`（菜单关闭） | ✅ 有效 | 在网格内时只回退一层，不关菜单 |
| `NOTIFY_KEYEVENT` `19` | 上 | 焦点框 `[315,184][505,377] → [315,0][505,169]` | ✅ 有效 | uiautomator 焦点框对比 |
| `NOTIFY_KEYEVENT` `20` | 下 | 焦点框 `[315,0][505,169] → [315,184][505,377]` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `21` | 左 | 焦点框 `[520,0][710,169] → [315,0][505,169]` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `22` | 右 | 焦点框 `[315,0][505,169] → [520,0][710,169]` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `23` | 确定 | 焦点从侧栏 `[115,621][245,762]` 进入卡片网格 `[315,0][505,169]` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `24` | 音量 + | 媒体音量 `54 → 55` | ✅ 有效 | `cmd media_session volume --stream 3 --get` |
| `NOTIFY_KEYEVENT` `25` | 音量 − | `55 → 54` | ✅ 有效 | |
| `NOTIFY_KEYEVENT` `26` | 电源 | **按任务要求未测** | ⏭ 未测 | 可能关机 |
| `NOTIFY_KEYEVENT` `82` | 打开投影仪菜单 | 焦点 → `com.epson.projector.product.app.settings.EPMenuMainActivity`，截图 md5 同时变化 | ✅ 有效 | 打开后可用 3 回桌面 |
| `NOTIFY_KEYEVENT` `85` | 播放/暂停 | rc=0，但无活跃媒体会话，`dumpsys media_session` 无状态变化 | ➖ 不可观测 | 无播放中的 App，无法证明生效与否 |
| `NOTIFY_KEYEVENT` `87` | 下一首 | 同上 | ➖ 不可观测 | 同上 |
| `NOTIFY_KEYEVENT` `88` | 上一首 | 同上 | ➖ 不可观测 | 同上 |
| `NOTIFY_KEYEVENT` `164` | 静音 | `STREAM_MUSIC Muted: false → true`，音量 54→0；再发恢复 | ✅ 有效 | 与 `CONFIG_SET_VMUTE`（画面静音）不是一回事 |

## 4. ADB（投影仪 shell）

| 命令 | 期望效果 | 实测结果 | 是否有效 | 备注 |
|---|---|---|---|---|
| `wm size` | 读取分辨率 | `Physical 3840x2160 / Override 1920x1080` | ✅ 有效 | |
| `wm size 1280x720` | 改渲染分辨率 | Override `1920x1080 → 1280x720` | ✅ 有效 | 已恢复 1920x1080 |
| `wm density` | 读取密度 | `Physical 320 / Override 426` | ✅ 有效 | |
| `wm density 320` | 改密度 | Override 行消失（320 等于物理值 → 覆写被清除） | ✅ 有效 | 已恢复 426 |
| `settings put system peak_refresh_rate 50` | 限帧 50Hz | 读回 `60 → 50` | ✅ 有效 | 已恢复 60（`min_refresh_rate` 也是 60） |
| `settings get system peak_refresh_rate` | 读帧率 | `60` | ✅ 有效 | |
| `dumpsys meminfo` | 读内存 | `Total RAM 1,870,784K / Free 922,604K / Used 1,357,512K` | ✅ 有效 | |
| `am kill-all` | 清后台 | `MemAvailable 322,612 → 577,212 kB`（+254MB） | ✅ 有效 | |
| `pm trim-caches 100G` | 清缓存 | `/data` 可用 `52,394,824 → 52,493,624 kB`（+98MB） | ✅ 有效 | 输出为空，需自己量 df |
| `am force-stop com.ktcp.aiagent` | 强停应用 | 旧 pid `2196` 消失；2s 后以新 pid `12777` 重启 | ⚠️ 有效但会复活 | 该包有常驻服务；无服务的包停住后不再起 |
| `am force-stop com.cibn.tv` | 强停应用 | 该包审计时已不在运行（pid 为空），无法对比 | ➖ 未取到样本 | 结论以 aiagent 那组为准 |
| `am start -n …settings/.EPMenuMainActivity` | 打开投影仪菜单 | 焦点 → `EPMenuMainActivity`，返回 `Starting: Intent {…}` | ✅ 有效 | |
| 连续第二次 `am start` 同一 Activity | 源码注释称会 ANR | 焦点仍在 `EPMenuMainActivity`，随后按键 3 正常回桌面 | ⚠️ 未复现 ANR | 源码注释与实测不符 |

---

## 5. 无效 / 不可验证命令清单

**确认无效（返回 SUCCESS 但读回与副作用都不变）**

1. `CONFIG_SET_VMUTE 1`（画面静音开）——读回恒为 `0`，投影画面无任何变化（截图 2036KB、md5 4.5s 不变）。**UI 上「静音 开 / 静音 关」两个按钮点了没反应，是最容易误导用户的失效项。**
2. `NOTIFY_AUTO_CORRECTION`（自动校正）——在人为扭曲校正值的状态下发送，`CONFIG_GET_QC` 三次读回完全不变。

**条件有效（取决于当前状态，容易误判为无效）**

3. `CONFIG_SET_QC` 的四个方向 `2 ±13 …` —— 画面贴满全幅（四角顶到 0/1919/1079）时没有余量，返回 SUCCESS 但读回不变；先缩小留出余量后才生效。UI 没有提示这个前提。

**不可观测（命令本身 SUCCESS，但环境里没有可验证的副作用）**

4. `NOTIFY_KEYEVENT 85 / 87 / 88`（播放暂停、上一首、下一首）——投影仪当前没有活跃媒体会话，无法判断是否生效。
5. `NOTIFY_KEYEVENT 26`（电源）——按任务要求未测。

**人为制造的差异作对照**：`CONFIG_SET_COLOR_GAIN "100 100 100"` 与当前值相同，读回必然不变；用 `90 95 100` 复测证明该命令本身有效。

---

## 6. 命令与 UI 文案不符的地方

1. **「静音 开 / 静音 关」（控制页 · 画面）写的是 `CONFIG_SET_VMUTE`，实测完全无效**，而真正能静音的是 `NOTIFY_KEYEVENT 164`（实测 `Muted: false→true`）。UI 把"画面静音"和"声音静音"混为一个概念，且选中的那条命令不通。
2. **「一键精简 17 项」（工具页）实际只禁用 16 个包**：`PKGS` 里是 16 个包名，按钮文案和确认框都写 17；同一页提示又说 `com.sdmc.tms` 已移除，三处数字对不上。
3. **「恢复出厂 1080p」（增强页）** 执行 `wm size 1920x1080; wm density 320`，而本机当前 override density 是 **426**，物理密度才是 320——按钮会**改掉用户设定的密度**，不是"恢复出厂"该有的语义。
4. **「对焦到底 / 对焦到顶」** 实为 `CONFIG_SET_FOCUS MAX / MIN`，实测只是"大幅移动"（189 / 159），并未到达极值；`焦点 + / 焦点 −` 每步只 ±1~10，两者量级差 3~30 倍，四个按钮看起来对称其实不对称。
5. **亮度滑杆**：SeekBar 默认 `progress=25` → 标签写「75%」，但设备实际亮度是 **80**；滑杆范围 50–100 与真实取值区间一致，但初始显示值与设备状态不符（进页面不读设备值）。
6. **「打开投影仪校正菜单」注释称重复 `am start` 会 ANR**——实测连开两次不 ANR，按 3 能正常回桌面，注释已过期。
7. **`CONFIG_GET_AMBIENT_LIGHT` 无参数会 FAIL**：氛围灯只有带参数 `0` 才能读（`0 070 0 4 0 254 4 200 1 0 0 0`）。目前 UI 没有读氛围灯的入口，所以没暴露，但 `EnhancePage` 里"为什么不能一键自动校正"那段提示暗示读接口可用，容易让人踩坑。
8. **「重置全部校正」对话框的警告是准确的**，但没写全：它拉起的 `PatternUiActivity` 会**吞掉所有遥控按键**（3 / 4 / 23 / 82 全部无效），必须 `am force-stop com.epson.projector.product.app.pattern` 才能退出，期间校正值还在持续漂移。建议补上"可能需要 ADB 收尾"。
9. **`CONFIG_SET_AUTO_CORRECTION` 可用但 UI 只读不写**（实测 `1↔0` 均生效），状态页显示"自动校正 1"却没有开关。

---

## 7. 收尾状态核对（全部已恢复）

| 项 | 测前 | 测后 | 结论 |
|---|---|---|---|
| 亮度 `LIGHT_OUTPUT` | 80 | **80** | ✅ 已恢复（中途设 60，未出现黑屏） |
| 画面静音 `VMUTE` | 0 | **0** | ✅ 从未变化（命令无效） |
| 投影方式 `PROJECTION` | 0 | **0** | ✅ |
| 动态对比 `DYNAMIC_CONTRAST` | 2 | **2** | ✅ |
| 画面偏好 `PICTURE` | 35 | **35** | ✅ |
| RGB 增益 `COLOR_GAIN` | 100 100 100 | **100 100 100** | ✅ |
| 刷新定时 `REFRESH` | 3 | **3** | ✅ |
| 自动校正 `AUTO_CORRECTION` | 1 | **1** | ✅ |
| 氛围灯 `AMBIENT_LIGHT` | `0 070 0 4 0 254 4 200 1 0 0 0` | `0 070 0 4 0 254 4 200 1 0 0 0 0`（关 + 亮度 200） | ✅ 语义一致，末尾多一个 0 字段 |
| 对焦 `FOCUS POS` | 166 | **165**（自动对焦收敛后稳定） | ✅ 数值参考系因校正重置改变，已用自动对焦回到合焦状态 |
| 梯形校正 `QC` | `4 32 1905 34 1801 1050 109 1050` | **`0 0 1919 0 1919 1079 0 1079`**（全画幅默认） | ⚠️ **原校正值不可复原**，见下 |
| `wm size` / `wm density` | 1920x1080 / 426 | **1920x1080 / 426** | ✅ |
| `peak_refresh_rate` / `min_refresh_rate` | 60 / 60 | **60 / 60** | ✅ |
| 音量 / 静音 | 54 / false | **54 / false** | ✅ |

**关于校正值的说明（重要）**：测前投影仪带一点梯形/缩放校正（`4 32 1905 34 1801 1050 109 1050`，比全幅略内缩）。按任务要求"测完用 `5` 重置"，`5` 的定义就是清空全部校正，因此最终落在全画幅 `0 0 1919 0 1919 1079 0 1079`——**这是重置的必然结果，原值无法通过步进命令反向拼回**（`1 ±104`、`2 ±13` 都是增量式且不对称）。当前画面为满幅、无畸变；若原来那点内缩是配合幕布调的，需要人工再校一次。

---

## 8. 过程中遇到的坑（供后续复用）

- `/tmp/adb1.py` 里 `HOST/PORT` 是全局变量，直接被 pjctl 客户端覆盖成 `8080` 后，ADB shell 会连到 HTTP 端口并报 `OSError: closed`——审计脚本必须给 pjctl 单独命名（`PHOST/PPORT`）。
- 读屏/焦点验证：`uiautomator dump /sdcard/u.xml` + `dumpsys window | grep mCurrentFocus` 在这台机器上都可用，是判断方向键/菜单键是否生效的最可靠手段（比截图 md5 稳）。
- `screencap` 抓的是 framebuffer：画面静音（VMUTE）若生效会体现为画面内容变化（截图大小/md5 变化），可作为证据；但**不受镜头光学对焦影响**，不能用它判断画面是否清晰。
