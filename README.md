# EF-52 控制台 v1.2

手机端遥控 EPSON EF-52（HB76）家用投影仪。纯 Java、无 Gradle、无 androidx，
javac → aapt → d8 → zipalign → apksigner 手动构建。

| 文件 | 装在哪 | 说明 |
| --- | --- | --- |
| `EF52-Control-v1.2.apk` | 手机 | 控制台：控制 / 状态 / 增强 / 投屏 / 工具 |
| `EF52-Receiver-v1.0.apk` | 投影仪 | 投屏接收端，全屏解码 TCP 9999 |
| `EF52-Cursor-v1.0.apk` | 投影仪 | 鼠标指针叠加层（v1.0 已有） |

## v1.2 做了什么：一次结构与视觉的重做

### 架构：1150 行的 MainActivity 拆成壳 + 页面

```
app/src/com/dsh/ef52/
  MainActivity.java      壳：顶栏 + tab + 日志 + PageHost 实现（约 570 行）
  ui/
    Theme.java           设计 token：26 色 + 10 档字号 + 间距 + 圆角 + 动效
    Ui.java              组件工厂：卡片 / 按钮 / chip / 滑块 / 开关 / 输入 / 状态胶囊
    Page.java            页面契约：key / title / build / onShow / onHide
    PageHost.java        页面访问宿主能力的唯一入口
    ControlPage.java     控制：触控板、方向键、音量、亮度、对焦、画面、校正、氛围灯
    StatusPage.java      状态：17 项配置一次读全，失败项标红
    EnhancePage.java     增强：自动校正、帧率、分辨率、内存
    CastPage.java        投屏：一键推流 + 状态
    ToolsPage.java       工具：精简/回滚/清理、自定义命令、Shizuku
  core（沿用）：PjctlClient / AdbClient / Remote / CastService / DisplayTuner / AutoKeystone
```

**关键约束**：页面不碰 Activity 的私有字段，只通过 `PageHost`（pj / adb / runPj /
runPjBatch / runAdb / mouse / startCast…）。后台任务统一走 `ExecutorService(3)`，
结果一律 `Handler.post` 回主线程；页面 View 缓存复用，切 tab 不再重建。

三个生命周期缺陷已修：
- 切 tab 时对**旧页**调 `onHide`（原来调错成新页，CastPage 的定时器切走后一直跑）
- `onDestroy` 遍历所有页面 `onHide`，清掉定时器与回调
- 页面 View 复用时先脱离旧父容器，避免 `already has a parent` 崩溃

### UI：Material 3 语汇，手写落地

没有 androidx，但 `RippleDrawable` / `GradientDrawable` / `PathInterpolator` /
`HapticFeedbackConstants` 都是 framework API 21+，所以以下都能真做：

- **色彩**：按 M3 role 命名，深色 tonal 阶梯（不用阴影）。正文 `#E6EAF2` 对比度
  15.7:1，次要文字 10.0:1，primary `#7FD9F5` 10.7:1，全部实测。
- **状态层**：按下用 primary 16% 的 `RippleDrawable`，圆角 mask 防溢出；按钮另加
  `KEYBOARD_TAP` 触觉反馈（暗环境下比视觉更明显）。
- **字号**：12/13/14/16/20/22/32sp 阶梯，正文 ≥14，等宽用于状态值与日志。
- **圆角**：8/12/16/24/full，按钮一律胶囊，和原来的方块工程风拉开差距。
- **触控**：最小 48dp，方向键 60dp，确定键 68dp。
- **信息密度**：控制页拆成「遥控 / 画面 / 校正」三段，每屏只留一组；
  状态页 17 项一屏可扫；卡片内一行最多 3 个按钮。
- **顶栏**：连接状态胶囊常驻（未连接/连接中/机型 · ADB），点击直接打开连接对话框。

设计规范全文见 `docs/ui-spec.md`（661 行，含对比度实测、组件规格、线框、无障碍清单）。
架构方案见 `docs/architecture.md`（929 行，含分层、状态与线程模型、错误模型、迁移步骤）。

### 功能（对照 v1.1 全保留）

- 控制：触控板（鼠标模式 / 手势）、方向键、音量/电源/播放、亮度 50–100、
  对焦、画面静音/对比/偏好、投影方式、RGB、梯形校正、氛围灯、刷新定时
- 状态：17 项配置（型号/序列号/光源时长/固件/校正值/色温…）
- 增强：梯形校正（含实测说明与步进微调）、帧率 50/60、分辨率 4K/2K/1080p/720p、
  内存清理、杀进程
- 投屏：MediaProjection → H.264 → TCP 9999，按手机比例推流，接收端等比显示
- 工具：精简 17 项 / 回滚 / 清缓存 / 自定义命令 / Shizuku

## 实测记录（HB76 / XEQK591750L）

- pjctl：`CONFIG_GET_PRODUCT_NAME`=HB76，未知命令返回 HTTP 400 `UnKnown request id`
- **自动梯形校正：这个固件不支持远程触发。** `NOTIFY_AUTO_CORRECTION` 返回 SUCCESS
  但连续轮询 `CONFIG_GET_QC` 完全不变，也不动镜头；另外探测了 26 个候选命令全部
  400 `UnKnown request id`；`CONFIG_SET_QC` 只接受 `1 <步进>` / `2 <dx> <dy>` / `5 重置`，
  写完整四角坐标读回也不生效。自动校正只能在投影仪遥控器或机身菜单里做。
  v1.2 的按钮改成「打开投影仪校正菜单」：`am start -n
  com.epson.projector.product.app.settings/.EPMenuMainActivity`，菜单直接弹在投影画面上，
  再用遥控器方向键进「安装 / 梯形校正」。设置 App 里只有 `ResetCorrectionActivity`
  一个独立页面（实测启动后焦点不切换，不可靠），梯形校正本身是主菜单里的自绘子页，
  没法用 Intent 精确定位。
- 帧率：`settings put system peak/min_refresh_rate` 真会切 `mActiveModeId`（50↔60）
- 分辨率：`wm size` Override 1920x1080 ↔ 1280x720 ↔ 恢复，物理面板 3840x2160
- 投屏接收端：监听 `[::]:9999`，横屏 1280x720 → surface 1920x1080，
  竖屏 864x1920 → surface 486x1080，新连接会顶掉旧连接

## 构建

```bash
bash build.sh
# d8 默认 /root/tools/android-14/lib/d8.jar，可用 D8=... 覆盖
# 依赖 /usr/lib/android-sdk/platforms/android-23/android.jar
```

编译参数用 `--release 8` 而不是 `-bootclasspath android-23`：后者缺少
`java.lang.invoke`，javac 编 lambda 会报 `MethodHandles not found`。

## 命令审计结论（真机逐条实测 83 项）

- **唯一无效 2 条**：`CONFIG_SET_VMUTE`（画面静音，读回恒 0，已删按钮）、
  `NOTIFY_AUTO_CORRECTION`（空实现，已改用 7272 WebSocket 一键校正）。
- **条件有效**：`CONFIG_SET_QC` 四向移动在满幅无余量时返回 SUCCESS 但无变化（到边界了）。
- 其余 GET/SET/NOTIFY 全部有效。`NOTIFY_AUTO_FOCUS` 需在失焦状态下才看得出（合焦时纹丝不动）；
  `CONFIG_GET_AMBIENT_LIGHT` 必须带参数 "0"。
- **重置校正（CONFIG_SET_QC 5）会弹出投影仪自带的满屏校正界面**（screenfit 包），
  该界面会吞掉遥控器按键，需在投影仪旁按返回键退出。

## 文案审计修复（41 条）

- 死按钮「系统投屏」改为真实跳转 `android.settings.CAST_SETTINGS`
- 「精简 17 项」改为动态拼 16，回滚仍含 sdmc.tms
- 「指针归中」由 `moveBy(0,0)` 改为真正的 `center()`
- 电源键移出并加待机二次确认；「静音」拆成「声音静音」；无效的「画面遮罩」删除
- 亮度区去掉假的「75%」默认值，加 50/100 刻度与「未应用/已应用」标记，读亮度回填
- 校正值改用 `verdict()` 结论；刷新间隔单位可见；失败项 FAIL 改「读取失败」
- 删除重复入口：增强页重置校正、状态页单项读取
- 修正矛盾提示（一键校正已可用，不再写「不能」）

## 注意

- pjctl 的 Digest 账号是同平台固定值，8080 不要映射到公网。
- 接收端 9999 无鉴权，局域网内任何设备都能推流。
- targetSdk 28；Android 14 起 MediaProjection 前台服务需要 `foregroundServiceType`，
  届时需换 android-34 平台 jar 重新编译。
- 投屏中旋转手机会自动重建编码器与虚拟屏，推流尺寸跟着转（竖屏↔横屏自适应满幅）。
