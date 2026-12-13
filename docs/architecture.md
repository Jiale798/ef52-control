# EF-52 控制台 · 架构优化方案

> 目标工程：`/root/workspace/ef52ctl-dev/app`（手机端控制台，v1.1）
> 约束：纯 Java 8 · 无 Gradle · 无 Kotlin · 无 androidx · javac + aapt + d8 + zipalign + apksigner · 编译平台 android-23 · minSdk 23 / targetSdk 28 · 手写 View · 单 Activity + 5 个运行时构建的 tab 页
> 本文只做设计与迁移规划，**不改任何 `.java` 文件**。
>
> 两个快照（本文按后者写）：
> - **重构前**：`MainActivity` 1488 行 / 130 个方法 / 9 处 `runOnUiThread` / 2 处裸 `new Thread`（全工程 7 处）/ 编译产物 105 个匿名内部类。
> - **当前（13:26）**：`MainActivity` **574 行**，`ui/` 已抽出 `Theme`(71) + `Ui`(348) + `Page`/`PageHost` + 5 个页面（~1000 行）；线程换成 `Executors.newFixedThreadPool(3)`；`state/` 目录**已建但为空**；`CastService` 的 4 个 `public static` 仍在。
> 也就是说：**UI 层已经瘦下来了，状态层和任务层还没做**——本文的重心正是这两层，加上错误模型与收尾顺序。

---

## 1. 结论摘要

1. **只借 UDF + state holder 的理念，不搬 MVVM/MVI 的类**：官方明确「state holder 可以用 ViewModel，也可以用一个普通类」[^1]，这正是本项目的许可证——`ViewModel`/`LiveData`/`Flow` 全都依赖 androidx 或协程，而「单向数据流 + 不可变 UI 状态 + 普通类持有者」一行 androidx 都不需要。
2. **状态按片切、只放跨页的三片**：`ConnState`（pjctl/ADB/Shizuku）、`DeviceStatus`（17 项 CONFIG_*）、`CastState`（投屏运行态），每片一个 `Value<T>`（自写 ~60 行 ≈ LiveData 的粘性 + 主线程派发 + 合并通知）。`CastService.running/state/frames/sentBytes` 这 4 个 `public static volatile` 全部下线。
3. **UI 只有一条更新路径**：`Repo/Job → StateStore/LogBus → 主线程监听器 → 页面渲染快照`。页面内不再出现 `runOnUiThread`/`ui.post`，「后台任务直接 setText 到某个 View」从机制上不可能。
4. **任务层换 `TaskRunner`**：`adb=1 / io=4 / sched=1` 三个**有界**池 + `JobHandle` 取消 + owner 批量取消 + deadline；现在的 `Executors.newFixedThreadPool(3)` 无界、无取消、无 owner、无超时。
5. **防「Activity 销毁后回调」用四层**：owner 取消 → handle 标志 → owner 注册表 → **回调只写 store，不写 View**（最后这层让前两层失效也不会出事）。
6. **错误统一成 `AppError(kind, httpStatus, cmd, detail, retryable)`**：`PjctlClient.post()` 现在把所有失败压成一根 `lastError` 字符串再 `return null`，改造后抛类型化异常；401 握手在客户端内部消化，用户看到 `userMessage()` + `action()`，日志看到 `detail`。
7. **UI 组件化已完成，不推翻**：`Theme`（token）+ `Ui`（348 行静态工厂）已经把卡片/按钮/输入框/滑块/状态行收口；本轮只补 `OutputPane`、`TabBar`、`BasePage`、`Ui.buttonRow` 四件，并把「不引库」的约定钉进类注释。
8. **「构建期可发现」靠 `javac -Xlint:all` + `tools/arch-check.sh`**：无 Gradle 就没有 lint/ArchUnit，用 5 条 grep（禁 androidx、禁裸线程、禁可变 static、禁反向依赖、禁页面内切线程）当架构闸门，接进 `build.sh`。
9. **剩余迁移 4 步，每步可编译可回滚**：①生命周期收口（`BasePage` + 修 `switchTab` 漏调 `onHide` + 删 `CastPage` 双 ticker）②状态层（`Value`+`StateStore`+服务推状态）③任务层（`TaskRunner` 顶掉 `pool`，`run*` 签名不动）④错误层+日志层。拆页那一步上一轮已经完成。

---

## 2. 架构分层图

```
UI 层  ui/  ───────────────────────────────────────────────────────────
  MainActivity（壳：顶栏 chip / TabBar / 日志条 / 生命周期 / 授权转交）
   ├ ControlPage  StatusPage  EnhancePage  CastPage  ToolsPage
   ├ Theme（设计 token）+ Ui（静态工厂：card/section/button/input/slider/…）
   └ OutputPane（待补）· TabBar（待补）· TouchpadView（自绘）
        ▲ 观察快照（主线程、只读）              │ 事件方法调用（不碰 IO）
        │                                      ▼
state 层  state/  ─────────────────────────────────────────────────────
  StateStore
   ├ conn()   : Value<ConnState>      连接：pjctl / adb / shizuku + 最近错误
   ├ device() : Value<DeviceStatus>   17 项 CONFIG_* + 抓取时间
   └ cast()   : Value<CastState>      投屏运行态 + 帧数/字节/尺寸/目标
  Value<T>：get / set / update / observe（粘性 + 主线程派发 + 合并通知）
        ▲ 写状态（任意线程，谁都能写，主线程统一派发）
        │
数据 / 领域层  ─────────────────────────────────────────────────────────
  repo/     ProjectorRepo   AdbRepo   CastRepo     ← 协议细节 + 错误归一 + 回写状态
  协议      PjctlClient + PjctlApi · AdbClient + Remote · ShizukuRunner
  服务      CastService（前台投屏）· MouseController（指针 7777 + input tap）
  领域      AutoKeystone（校正探测）· DisplayTuner（帧率/分辨率/内存）
        ▲ 提交 / 取消                    │ 回调（T 或 AppError）
        │                                ▼
基础层  ───────────────────────────────────────────────────────────────
  task/    TaskRunner  Job  Task  JobHandle  Callback  CancelledException
  error/   ErrKind  AppError  ErrorPresenter
  log/     LogBus  LogEntry
  compat/  Api26（startForegroundService / NotificationChannel 反射收口）
  util/    Dispatcher  MainDispatcher  Strings  Numbers
```

### 2.1 一次「点按钮」的完整数据流

```
[UI]   Button.onClick
         │  page.sendFps(60)                    ← 事件向上，只表达意图
         ▼
[UI]   TaskRunner.submit(owner, Pool.ADB, "帧率→60", job, cb)
         │
         ▼
[task] 单线程 adb 池取出 → Task.check() → AdbRepo.exec("settings put ...")
         │                                              │
         │                                     Remote（串行 + 断线重连一次）
         ▼                                              ▼
     成功：cb.onOk(String)                    失败：抛 AppError(ADB_AUTH / ADB_IO / TIMEOUT)
         │                                              │
         └──────────────► store.conn().set(...)  ◄──────┘
                          log.add(LogEntry)
                                │
                                ▼
[state] Value.set：synchronized 换引用、seq++，main handler post 一次（合并）
                                │
                                ▼
[UI]   主线程 drain → 遍历监听器 → EnhancePage.render(state) → View.setText
       （页面已 detach ⇒ 监听器已移除 ⇒ 这次通知谁都不碰，也不可能碰死 View）
```

---

## 3. 问题 → 设计决策对照（Q1：MVVM / MVI / UDF 到底借什么）

官方 UI 层文档把「UDF」定义为「状态向下流、事件向上流」，并要求 UI 状态不可变、单一可信来源[^2]；state holder 文档明确它可以是 `ViewModel`，**也可以是一个普通类**[^1]。本项目没有 `androidx.lifecycle`，所以后者是唯一可行的那条路。

| 理念 | 借不借 | 具体落法（本工程） |
| --- | --- | --- |
| **UDF**：状态向下、事件向上 | ✅ 全借 | 页面只从快照渲染（`render(CastState)` 之类），按钮只调 `page.xxx()` 表达意图，**不自己 `setText` 任务结果** |
| **state holder 用普通类** | ✅ 全借 | `StateStore`（应用级，3 片）+ 每个 Page 自己的不可变 `XxxUiState`（页面级、可丢弃） |
| **UI 状态不可变 + 单一可信来源** | ✅ 全借 | `ConnState/DeviceStatus/CastState` 全 final 字段 + wither；`DeviceStatus.values` 是 `unmodifiableMap`；页面不得缓存副本 |
| **ViewModel 类** | ❌ 不借 | 依赖 `androidx.lifecycle.ViewModel`，不可用。用「`App` 持有的 StateStore 单例 + `BasePage.onShow/onHide`」替代其真正需要的两个能力：**跨页存活**、**随宿主销毁清理**（本项目 manifest 已设 `configChanges`，旋转不重建，配置变更存活这条需求本身很弱） |
| **LiveData / StateFlow** | ❌ 不借 | 用自写 `Value<T>`（≈ LiveData：粘性、主线程回调、生命周期观察者换成显式 `unobserve`） |
| **Repository** | ✅ 借 | `ProjectorRepo` / `AdbRepo` / `CastRepo` 三个门面，把「协议细节 + 错误归一 + 状态回写」收在一处 |
| **手动 DI** | ✅ 借 | `App.onCreate()` 里 new 一遍并构造器注入，无静态 ServiceLocator[^3][^4] |
| **MVI 的单一 state + reducer** | ⚠️ 局部借 | 只在**页面级**用（`EnhanceUiState` 这类），用 wither 代替 reducer；**不做**全局 Action/EventBus |
| **MVI 的 sealed Intent/Action** | ❌ 不借 | Java 8 没有 sealed class / 模式匹配，穷举靠 `enum + switch` 会写出一堆样板；改成 Page 上的具名方法（`setFps(int)`） |
| **一次性事件（one-off event）** | ⚠️ 简化借 | 官方建议事件不要塞进 UI 状态[^5]；这里不做 Channel，落到 `ErrorPresenter`（弹一次）+ `LogBus`（留痕）两条通道 |
| **状态提升到「最低公共祖先」** | ✅ 借 | 跨页才上提到 `StateStore`；只被一页读写的（输入框文本、滑块位置）留在 Page 里 |

一句话：**这是一个「UDF + 手写 state holder」的架构，不是 MVVM，也不是 MVI**。

---

## 4. 包结构（最终目录树，完整到文件）

> 标记：`(现)` 原样迁入 / `(改)` 需改动 / `(新)` 新增。`rx/`（投影仪接收端）与 `cursor/`（指针服务）不在本次范围。

```
app/src/com/dsh/ef52/
├── App.java                       (新) Application：组装 StateStore/TaskRunner/LogBus/3 个 Repo，进程级唯一入口
├── MainActivity.java              (改) 壳：建顶栏+TabBar+日志条、切页、转交 onActivityResult、onDestroy 取消任务（现 574 行 → 目标 ≈300）
│
├── state/                         ← 目录已建（空），本文填充；跨页共享状态的唯一归属
│   ├── Value.java                 (新) 单值可观察状态：粘性、主线程派发、合并通知、seq 版本号
│   ├── Subscriptions.java         (新) 观察者袋：add(v, listener, emitNow) / clear()
│   ├── StateStore.java            (新) 状态根：conn()/device()/cast() 三个 Value，别的一概不放
│   ├── ConnState.java             (新) 不可变快照：pjctl/adb/shizuku 三条链路的连接态 + 最近错误
│   ├── DeviceStatus.java          (新) 不可变快照：CONFIG_* 键值表 + 抓取时间 + 成功/失败计数
│   └── CastState.java             (新) 不可变快照：running/phase/frames/bytes/推流尺寸/目标地址
│
├── task/                          ← 替代现在的 `Executors.newFixedThreadPool(3)`
│   ├── TaskRunner.java            (新) adb(1)+io(4)+sched(1) 三个有界池，按 owner 取消，主线程回调
│   ├── Job.java                   (新) 函数式接口：T run(Task ctx) throws Exception
│   ├── Task.java                  (新) 传给 Job 的上下文：check()/isCancelled()/sleep()/progress()/deadline
│   ├── JobHandle.java             (新) 取消句柄 + label + 状态（QUEUED/RUNNING/DONE/CANCELLED/FAILED）
│   ├── Callback.java              (新) onOk(T) / onErr(AppError)，保证主线程且 owner 仍注册
│   ├── UiSink.java                (新) 适配现有 PageHost.ResultSink/BatchSink 的桥（迁移期用）
│   └── CancelledException.java    (新) 取消/超时的控制流异常（不当作错误上报）
│
├── error/
│   ├── ErrKind.java               (新) 错误分类枚举（见 §7）
│   ├── AppError.java              (新) kind+httpStatus+cmd+detail+retryable+cause；userMessage()/action()
│   └── ErrorPresenter.java        (新) 错误 → 通道决策（log/inline/toast/dialog）+ 文案 + 3 秒去重
│
├── log/
│   ├── LogBus.java                (新) 环形缓冲（400 条）+ 观察者 + append(level,tag,text)
│   └── LogEntry.java              (新) 不可变：time/level/tag/text，format() 一行文本
│
├── compat/
│   └── Api26.java                 (新) 反射收口：startForegroundService()、NotificationChannel 构造
│
├── util/
│   ├── Dispatcher.java            (新) 一个方法 post(Runnable)；把「主线程」抽象出来，便于桌面 JVM 跑单测
│   ├── MainDispatcher.java        (新) Dispatcher 的 Handler(Looper.getMainLooper()) 实现，全局单例
│   ├── Strings.java               (新) trimToEmpty/excerpt(120)/oneLine/join
│   └── Numbers.java               (新) parseInt(s,def)/parseHex/formatBytes
│
├── PjctlClient.java               (现→改) 传输层：Digest POST；握手内部完成；失败抛 AppError
├── PjctlApi.java                  (新) 命令常量 + 两张表：总览 17 项（对应 StatusPage.ITEMS）+ 命令名常量
├── AdbClient.java                 (现) ADB 协议：CNXN/AUTH/OPEN/WRTE/OKAY + 交互式 Shell 流
├── Remote.java                    (现→改) 共享连接：串行 + 失败重连一次；异常翻译成 AppError
├── ShizukuRunner.java             (现→改) uid2000 shell；exec 抛 AppError，state() 保留给 ConnState
├── CastService.java               (现→改) 前台服务；删 4 个 public static，改 500ms 推 CastState 进 store
├── MouseController.java           (现) 指针：TCP 7777 推坐标 + ADB input tap
├── AutoKeystone.java              (现) 校正命令候选探测（NOTIFY_AUTO_CORRECTION 优先）
├── DisplayTuner.java              (现→改) 帧率/分辨率/内存；sleep 前插 Task.check()
├── ShellScripts.java              (新) DEBLOAT/ROLLBACK/CLEAN 三条长命令常量（现在埋在 Activity 里）
│
├── repo/                          (新) 三个门面：协议细节 + 错误归一 + 状态回写，都在这里收口
│   ├── ProjectorRepo.java         pjctl 语义门面：connect/call/get/pressKey + 写 ConnState/DeviceStatus
│   ├── AdbRepo.java               Remote 门面：ensure()/exec()/close() + 写 ConnState
│   └── CastRepo.java              启停 CastService、算推流尺寸、把服务状态转成 CastState
│
└── ui/                            ← 现已存在（Theme + Ui + 5 个 Page），下面只列「待补」
    ├── Theme.java                 (现有) 设计 token：颜色/字号/间距/圆角/尺寸（Material 3 语汇，纯手写）
    ├── Ui.java                    (现有) 组件工厂：card/section/primary/secondary/danger/chip/text/mono/
    │                              slider/input/statusRow/hint/divider/round/ripple/dp/sp/margin
    ├── Page.java                  (现有→改) 接口 key/title/build/onShow/onHide → 增设 BasePage 收口生命周期
    ├── BasePage.java              (新) 抽象基类：持有 Subscriptions + owner token，onShow/onHide 模板方法
    ├── PageHost.java              (现有→改) 20 个方法的「全能宿主」→ 逐步收敛到 store()/tasks()/log()/errors()
    ├── ControlPage.java           (现有) 触控板 + 鼠标开关 + 方向/确认/返回/音量等常用键
    ├── StatusPage.java            (现有→改) 17 项状态（runPjBatch → 订阅 DeviceStatus）
    ├── EnhancePage.java           (现有→改) 校正/帧率/分辨率/内存（sink → 订阅 store + 本页 UiState）
    ├── CastPage.java              (现有→改) 投屏启停 + 状态（删掉自己的 1s ticker，订阅 CastState）
    ├── ToolsPage.java             (现有→改) Shizuku + 精简/回滚/自定义命令
    ├── TouchpadView.java          (现) 自绘触控板（从根包挪入，可选）
    └── OutputPane.java            (新) 等宽输出框：限高 + 自动滚底（现在各页各写一遍 Ui.mono + 手动 scroll）
``````

体积预期：现状 `MainActivity` 574 行 → 走完 §9 的 4 步后 **≈300 行**（壳 + PageHost 实现）；最大单文件 ≈260（`CastService` / `ControlPage`）；新增约 18 个小文件，平均 50~80 行。

---

### 4.3 与当前仓库实现的差异（2026-12-13 13:26 快照）

写本文时工程里已经有一轮并行重构落地：`MainActivity` 从 1488 行降到 **574 行**，`ui/` 下已经抽出 `Theme`（71 行）、`Ui`（348 行组件工厂）、`Page`/`PageHost` 与 5 个页面（共 ~1000 行），`state/` 目录已建但**是空的**。对照如下——**打勾的不用重做，打叉的是本次方案要补的**。

| 能力 | 本文方案 | 现状 | 差距 / 建议动作 |
| --- | --- | --- | --- |
| 设计 token | `Theme` 常量 | ✅ `ui/Theme.java`：SURFACE / ON_SURFACE / PRIMARY / S1..S6 / R_CARD… | 已优于原方案（Material 3 语汇），无需改 |
| 组件工厂 | `Ui` 静态工厂 | ✅ `ui/Ui.java`：`card/section/primary/secondary/danger/chip/text/mono/slider/input/statusRow/hint/divider/round/ripple/dp/sp/margin` | 补 `OutputPane`（限高+自动滚底）与按钮组等宽封装 |
| 页面拆分 | 5 个 Page | ✅ `ui/Page.java` 接口 + 5 个实现类 | `Page` 是接口，**没有人统一收口订阅与取消** → 增设 `BasePage` |
| 状态层 | `StateStore` + `Value<T>` | ❌ `state/` 空目录 | **第一优先级**：`Value`→3 个快照→`StateStore` |
| 线程模型 | `TaskRunner`（1/4/1 有界池 + owner 取消 + deadline） | ⚠️ `Executors.newFixedThreadPool(3)`：无界队列、无取消、无 owner、无超时 | 用 `TaskRunner` 顶掉 `pool`，`runPj/runAdb/runPjBatch` 内部换实现（调用点不动） |
| 页面 ↔ 宿主通信 | 页面订阅 store | ⚠️ `PageHost` 20 个方法 + `ResultSink`/`BatchSink` **推**回调 | 保留 sink 兼容层（`UiSink` 桥），逐步让页面只订阅 |
| 投屏状态 | `CastState` | ❌ `CastService.running/state/frames/sentBytes` 仍 static；`castW/H/dpi/host` 仍在 Activity；`stopCast()` 仍手写 `CastService.state = "已停止"` | 按 §6.3 迁移 |
| 日志 | `LogBus` 环形 400 + 观察者 | ⚠️ `StringBuilder logBuf` + 1.2 万字符截断 + `Handler` | 中优先级 |
| 错误 | `AppError` 分类 + `ErrorPresenter` | ❌ 仍 `catch (Exception e) → e.getMessage() → toast` | 高优先级（决定用户体感） |
| API26 反射 | `compat/Api26` | ⚠️ 反射调用写在 `MainActivity.onActivityResult` 里 | 收口（`CastService` 里也有同类调用） |

### 4.4 已在代码中验证的四个缺陷（不是猜测）

1. **`switchTab()` 的 `onHide()` 调错了对象**：`page` 取的是**即将显示**的页，`page.onHide()` 在 `page.onShow()` 之前被调用；真正刚被切走的上一页**永远收不到 `onHide()`**。后果：`CastPage` 的 1 秒 ticker（`ui.postDelayed(this, 1000)`，条件 `host.casting()`）在离开投屏页后继续每帧刷新一个已脱离窗口的 `TextView`，直到投屏停止。→ 修法：记住 `currentPage`，先 `currentPage.onHide()` 再切。
2. **`onDestroy()` 只 `pool.shutdownNow()`**：没有 `removeCallbacks`、没有页面的 `onHide()`，所以 ticker 与在飞任务在 Activity 销毁后仍可能活到下次 `post`。→ `BasePage` + `cancelOwner(this)` 一次解决。
3. **`PageHost` 的契约与实现不一致**：`runAdb` 的注释写「结果回到 sink（后台线程调 sink，页面自己切 UI 线程）」，实现却是 `ui.post(() -> sink.onResult(...))`（主线程）。新写页面很容易照着注释再套一层 `runOnUiThread`（无害但会让人以为可以在后台碰 View）。→ 注释改成「sink 一定在主线程」，并让 `BasePage` 文档化。
4. **`CastPage` 里有两套定时器入口**：`onShow()` 里 `postDelayed(ticker, 1000)`，`startCast()` 成功后还有一处 `postDelayed(ticker, 1200)`，且 ticker 自身会续命。三处并发续命 → 长按「一键投屏」可能叠出两三个 ticker。→ 状态进 store、由服务推送后，**整段删掉**。

---

## 5. 关键类签名草图

> 只列字段与方法名，不写实现。所有类均为 `public`，包内可见的用注释标注。

### 5.1 `state/Value.java`

```java
public final class Value<T> {
    public interface Listener<T> { void onChanged(T value, long seq); }
    public interface Mutator<T>  { T apply(T old); }

    private volatile T ref;                 // 当前快照引用（不可变对象）
    private long seq;                       // 单调版本号，synchronized 内自增
    private final Object lock = new Object();
    private final CopyOnWriteArrayList<Listener<T>> listeners;
    private final Dispatcher dispatcher;    // 构造注入：MainDispatcher 或 DirectDispatcher(测试用)
    private volatile boolean dispatchPending; // 合并通知：一帧内多次 set 只派发一次

    public Value(Dispatcher d, T initial);
    public T get();                         // 任意线程；返回不可变快照
    public long seq();
    public void set(T v);                   // 任意线程；引用相同则跳过
    public void update(Mutator<T> m);       // 读-改-写，同一把锁内完成
    public void observe(Listener<T> l, boolean emitNow);   // 粘性：emitNow 立即回调一次当前值
    public void unobserve(Listener<T> l);
    // private void scheduleDispatch();  private void drain();
    //   drain 在主线程执行：pending=false → 取 ref → 遍历监听器（不持锁）→ 单个监听器抛异常只记日志
}
```

要点：**监听器只可能在主线程被调用**；`observe` 在非主线程调用时会先 `post` 再注册（避免「注册即回调」发生在错误线程）；`drain` 用人格化的 try/catch 包住每个 listener，一个页面炸不影响别的页面。

### 5.2 `state/StateStore.java`

```java
public final class StateStore {
    private final Value<ConnState>    conn;
    private final Value<DeviceStatus> device;
    private final Value<CastState>    cast;

    public StateStore(Dispatcher d);
    public Value<ConnState>    conn();
    public Value<DeviceStatus> device();
    public Value<CastState>    cast();
    public void clearAll();        // 断开连接时复位（不动 log）
}
```

**只放这三片**。判断标准：被两个及以上页面读 → 进 store；否则留在 Page。

### 5.3 三个快照类（全部字段 final + wither）

```java
public final class ConnState {
    public enum Link { IDLE, CONNECTING, UP, DOWN }
    public enum Shizuku { MISSING, DENIED, GRANTED, UNKNOWN }

    public final String host; public final int port;
    public final Link pjctl; public final Link adb;
    public final String adbTarget;            // "192.168.0.136:5555"，未连时 ""
    public final Shizuku shizuku; public final int shizukuUid;
    public final ErrKind lastError; public final String lastErrorDetail;

    public static ConnState initial();
    public ConnState withPjctl(Link l);
    public ConnState withAdb(Link l, String target);
    public ConnState withShizuku(Shizuku s);
    public ConnState withError(AppError e);
    public boolean anyUp();                   // 顶部状态行用
}

public final class DeviceStatus {
    public final Map<String, String> values;  // unmodifiable LinkedHashMap，键=CONFIG_* 命令名
    public final long fetchedAt;
    public final boolean loading;
    public final int okCount, failCount;

    public static DeviceStatus empty();
    public static DeviceStatus from(LinkedHashMap<String,String> raw);  // 内部包 unmodifiable
    public DeviceStatus withLoading(boolean b);
    public String get(String cmd);            // 缺键返回 "-"
    public String render();                   // 状态页那段多行文本（现在拼在 refreshAll 里）
}

public final class CastState {
    public final boolean running;
    public final String phase;                // "推流中 1280x720" / "已停止" / "连接投影仪…"
    public final int frames; public final long bytes;
    public final int w, h, dpi; public final String host;
    public final long lastFrameAt;

    public static CastState idle();
    public static CastState starting(int w,int h,int dpi,String host);
    public CastState tick(int frames, long bytes, long now);
    public CastState stop(String why);
    public String render();                   // 现在 castStateText() 的内容搬过来
}
```

### 5.4 `state/Subscriptions.java`

```java
public final class Subscriptions {
    private final List<Runnable> removers = new ArrayList<>();
    public <T> void add(Value<T> v, Value.Listener<T> l, boolean emitNow);
    public void clear();     // 逆序 unobserve；BasePage.onHide() 必调
}
```

### 5.5 `task/TaskRunner.java`

```java
public final class TaskRunner {
    public enum Pool { ADB, IO, SCHED }

    private final ThreadPoolExecutor adb;   // 1 线程，ArrayBlockingQueue(16)，AbortPolicy
    private final ThreadPoolExecutor io;    // 4 线程，ArrayBlockingQueue(16)
    private final ScheduledExecutorService sched;
    private final Map<Object, List<JobHandle>> byOwner;  // synchronized；owner 失效时批量 cancel
    private final Dispatcher main;
    private volatile boolean shutdown;

    public TaskRunner(Dispatcher main);
    public <T> JobHandle submit(Object owner, Pool pool, String label, Job<T> job, Callback<T> cb);
    public JobHandle every(Object owner, long periodMs, String label, Runnable r);  // 周期任务（投屏 tick 兜底）
    public void cancelOwner(Object owner);
    public void shutdown();          // 进程退出：shutdownNow + 断开 Remote
    public int activeCount();
}
```

调度规则：
- `Pool.ADB`：所有走 `Remote` 的命令（ADB 协议一条连接不能并发，单线程天然保序，也避免「17 个按钮点下去 17 个线程全堵在 `Remote.lock` 上」）。
- `Pool.IO`：pjctl HTTP、NSD 发现、连接握手、Shizuku。
- `Pool.SCHED`：CastService 的 500ms 状态推送、投屏重连兜底——**不用 `Handler.postDelayed`**（它持有 Activity/匿名 Runnable，是当前的泄漏点之一）。

### 5.6 `task/Task.java` / `JobHandle.java` / `Callback.java`

```java
public final class Task {
    private final JobHandle handle;
    private final long deadlineAt;
    public boolean isCancelled();
    public void check() throws CancelledException;   // job 里每个耗时步骤前调
    public void progress(String msg);                // → log.add(DEBUG)，不进 UI 状态
    public void sleep(long ms) throws CancelledException;  // 可被 interrupt 打断的 sleep
}

public final class JobHandle {
    public enum State { QUEUED, RUNNING, DONE, CANCELLED, FAILED }
    private final String label; private final AtomicBoolean cancelled;
    private volatile State state; private volatile Thread runner;
    public String label(); public State state();
    public boolean isCancelled(); public void cancel();   // 置标志 + interrupt
}

public interface Callback<T> {
    void onOk(T value);        // 主线程；页面已 detach 时不调用
    void onErr(AppError e);    // 主线程；同上
}
```

回调投递规则（回答「防 Activity 销毁后回调」）：
1. `TaskRunner` 持有 `owner → List<JobHandle>`；`cancelOwner` 在 `MainActivity.onDestroy()` 与 `BasePage.onHide()` 里调用。
2. worker 结束时若 `handle.isCancelled()` → 直接丢弃，连 `AppError` 都不产生。
3. `Callback` 投递前检查 `owner` 是否还注册着（取消即反注册）→ 不注册就不回调。
4. **更硬的一层**：`Callback.onOk` 的约定是「写 store」，不是「写 View」。写 store 永远安全；View 的更新一律来自 `Value` 监听器，而监听器随 `Subscriptions.clear()` 一起消失。所以即便第 3 层被绕过，也不可能出现「往已销毁 Activity 的 View 里 setText」。

### 5.7 `error/AppError.java`

```java
public final class AppError extends Exception {
    public final ErrKind kind;
    public final int httpStatus;      // 0=不适用
    public final String cmd;          // pjctl 命令名 / shell 命令（截断 60 字）
    public final String detail;       // 给日志：技术细节，可含堆栈摘要
    public final boolean retryable;
    public final String configResultCode; // pjctl resultCode≠0 时的 configResultCode

    public AppError(ErrKind k, String cmd, String detail, Throwable cause);
    public static AppError wrap(String cmd, Throwable t);   // 把 IOException/SocketTimeout 映射成 kind
    public String userMessage();      // 中文一句话，≤40 字
    public String action();           // 建议动作，可空
    public boolean logOnly();         // 由 kind 决定：是否只写日志不打扰用户
    public String signature();        // "kind|cmd|detail前20字"，供 toast 去重
}
```

### 5.8 `error/ErrorPresenter.java`

```java
public final class ErrorPresenter {
    public enum Channel { LOG_ONLY, INLINE, TOAST, DIALOG }
    private final LogBus log; private final Dispatcher main;
    private final Map<String, Long> lastShown;   // signature → 上次展示时间（3s 去重）

    public Channel channelFor(AppError e);       // 决策表见 §7.3
    public void present(AppError e, String context);  // 主线程：log 一定写，其余按 channel
    public String inlineText(AppError e);        // 页面内联一行："✗ 帧率切换失败：投影仪 ADB 未连接"
}
```

### 5.9 `repo/*`

```java
public final class ProjectorRepo {
    private final PjctlClient client;            // 可变 host/port 时整体替换
    private final StateStore store;
    private String host; private int port;

    public void connect(String host, int port) throws AppError;   // io 池调用；写 conn().withPjctl
    public boolean isConnected();
    public String call(String cmd, String params) throws AppError;
    public JSONObject callRaw(String cmd, String params) throws AppError;
    public String pressKey(int keycode) throws AppError;
    public String get(String cmd, String def);   // 失败不抛，返回 def + 记 failCount（给 17 项刷新用）
    public void disconnect();
}

public final class AdbRepo {
    private final Remote remote; private final StateStore store;
    public void ensure(String host, int port) throws AppError;   // 未连则连，写 conn().withAdb
    public String exec(String cmd) throws AppError;
    public boolean ready();
    public void close();
}

public final class CastRepo {
    private final StateStore store; private final Context app;
    public void start(Intent projectionData, int resultCode, int w,int h,int dpi,String host) throws AppError;
    public void stop();
    public int[] sourceSize(int screenW,int screenH,int screenDpi);  // 现有 castSourceSize 的逻辑搬入
    public void onProjectionResult(int resultCode, Intent data);      // RESULT_CANCELED → CANCELLED
}
```

### 5.10 `ui/Page.java` + `BasePage` + `ui/PageHost.java`

现状：`Page` 是**接口**（`key/title/build/onShow/onHide`），`PageHost` 是**20 个方法的全能宿主**（`pj()/adb()/runPj/runPjBatch/runAdb/toggleMouseMode/startCast/stopCast/casting/castStatusText/refreshTop/…` + 3 个内部接口 `AdbTask`/`ResultSink`/`BatchSink`）。拆页已经完成，但「谁来负责取消与反注册」没有答案。

```java
// 现状（保留，向后兼容）
public interface Page {
    String key(); String title(); View build();
    void onShow(); void onHide();
}

// 建议新增：唯一收口生命周期的地方
public abstract class BasePage implements Page {
    protected final PageHost host;
    protected final Subscriptions subs = new Subscriptions();   // 观察者袋
    private final Object owner = this;                          // TaskRunner 的 owner token
    private View root;

    protected BasePage(PageHost host);
    public final View build() { if (root == null) root = buildView(); return root; }
    protected abstract View buildView();

    public final void onShow() { host.tasks().cancelOwner(owner); /* 只清上一轮的 */ subscribe(subs); onShowInner(); }
    public final void onHide() { host.tasks().cancelOwner(owner); subs.clear();        onHideInner(); }
    protected abstract void subscribe(Subscriptions s);   // 页面在这里 subs.add(store.xxx(), ...)
    protected void onShowInner() { }
    protected void onHideInner() { }
    public void onActivityResult(int req, int res, Intent data) { }
}
```

```java
// PageHost：保留现有方法做兼容层，新增三件套；页面迁移完成后 run* 系列可删
public interface PageHost {
    // —— 目标形态（页面只用这些）——
    StateStore store();
    TaskRunner tasks();
    LogBus log();
    ErrorPresenter errors();
    Context ctx(); Activity activity();
    void toast(String s); void confirm(String title, String msg, Runnable ok);
    void startForResult(Intent i, int req);
    // —— 现有方法（迁移期保留，内部改成「提交任务 + 写 store」）——
    PjctlClient pj(); Remote adb(); boolean hasPj(); boolean hasAdb();
    void runPj(String label, String cmd, String params);
    void runPjBatch(String label, String[][] cmds, BatchSink sink);
    void runAdb(String label, AdbTask task, ResultSink sink);
    MouseController mouse(); void toggleMouseMode(ResultSink sink);
    void startCast(); void stopCast(); boolean casting(); String castStatusText(); void refreshTop();
    interface AdbTask { String run(Remote r) throws Exception; }
    interface ResultSink { void onResult(String label, String text, boolean ok); }   // 契约：一定在主线程
    interface BatchSink { void onDone(String[] results); }                          // 契约：一定在主线程
}
```

关键约定（写进 `PageHost` 的 javadoc，否则新页面一定写歪）：
- `sink` **一定在主线程**被调用 → 页面里**不要**再套 `runOnUiThread`。
- `onShow/onHide` 只由 `MainActivity.switchTab()` 调，且必须「先 hide 旧页、再 show 新页」（当前实现漏了前者，见 §4.4）。
- 页面**不缓存** store 快照（`buildView()` 里可以拿一次做初值，之后必须走监听器）。

### 5.11 `ui/Theme.java` + `ui/Ui.java`（已存在，按此约定扩展）

```java
// 已实现：设计 token（Material 3 语汇，纯手写，零依赖）
public final class Theme {
    // 颜色
    public static final int SURFACE, SURFACE_CONTAINER, SURFACE_CONTAINER_HIGH, OUTLINE;
    public static final int PRIMARY, ON_PRIMARY, PRIMARY_CONTAINER;
    public static final int ON_SURFACE, ON_SURFACE_VARIANT, ON_SURFACE_FAINT;
    public static final int SUCCESS, WARNING, ERROR, ERROR_CONTAINER;
    // 字号 sp：TITLE 20 / HEADLINE 16 / SECTION 12 / BODY 14 / BODY_SMALL 12 / LABEL 11 / MONO 11
    // 间距 dp：S1 4 / S2 8 / S3 12 / S4 16 / S5 24 / S6 32
    // 圆角 dp：R_CARD 18 / R_BUTTON 22 / R_CHIP 16 / R_SMALL 10 / R_PILL 999
    // 尺寸 dp：TOUCH_MIN 48 / BTN_H 46 / CHIP_H 36 / INPUT_H 44 / ICON_BTN 40
    // STATE_LAYER = 0x1FFFFFFF
}

// 已实现：组件工厂（全部静态方法，返回原生 View，不引入任何 androidx 类型）
public final class Ui {
    public static int dp(Context c, int v);  public static float sp(Context c, float v);
    // 形状
    public static GradientDrawable round(int color, int r, Context c);
    public static GradientDrawable roundStroke(int fill, int stroke, int r, Context c);
    public static RippleDrawable ripple(int contentColor, int r, Context c);
    public static RippleDrawable rippleStroke(int fill, int stroke, int r, Context c);
    // 文本
    public static TextView text(Context c, String s, float spSize, int color);
    public static TextView section(Context c, String title);   // 小节标题（带主色竖条）
    public static TextView label(Context c, String s);
    public static TextView value(Context c, String s);
    public static TextView mono(Context c, String s, float spSize);
    public static TextView hint(Context c, String s);
    // 容器
    public static LinearLayout column(Context c); public static LinearLayout row(Context c);
    public static LinearLayout card(Context c);   public static View divider(Context c);
    public static LinearLayout statusRow(Context c, String label, String value);   // 左标签右值
    public static LinearLayout statusChip(Context c, String text, int color);
    public static LinearLayout switchRow(Context c, String title, String sub, …);
    // 控件
    public static Button primary/secondary/textButton/danger/chip(Context c, String label);
    public static void fullWidth(Button b); public static void chipSelected(Button b, boolean on);
    public static EditText input(Context c, String hint, int inputType);
    public static EditText numberInput(Context c, String hint);
    public static SeekBar slider(Context c, int max, int progress);
    public static void margin(View v, int l, int t, int r, int b, Context c);
}
```

待补的两个（各 ~50 行，仍是「不引库」写法）：

```java
public final class OutputPane extends LinearLayout {   // 替掉各页「Ui.mono + 手动 ScrollingMovementMethod」
    public OutputPane(Context c, String title);
    public void setText(String s);            // 保留滚动位置
    public void appendLine(String s);         // 自动滚到底
    public void setTone(int color);           // 成功绿 / 失败红 / 中性灰
    public void setExpanded(boolean b);       // 折叠 2 行 / 展开 10 行
}

public final class TabBar extends LinearLayout {         // 替掉 MainActivity.buildShell() 里 40 行的 tab 循环
    public TabBar(Context c, String[][] keysAndTitles);
    public void select(String key);           // 只改颜色/指示条，不碰内容区
    public void setOnSelect(Listener l);
}
```

约定（延续已实现的 `Ui` 风格）：**全部静态工厂 / 原生子类，不写自定义 `onDraw`（`TouchpadView` 除外），不暴露内部子 View，只吃 `Context`。**

---

## 6. 状态管理与线程模型（Q2 + Q4）

### 6.1 现状的三个病灶（对照 13:26 快照）

| 病灶 | 现在的证据（已核对代码） | 后果 |
| --- | --- | --- |
| **多份可信来源** | `CastService.running/state/frames/sentBytes` 仍是 `public static volatile`；`MainActivity.castW/castH/castDpi/castHost` 仍是字段；`castStatusText()` 现拼字符串；`stopCast()` 仍手写 `CastService.state = "已停止"` | 谁写谁算：服务停了但 Activity 字段没变，页面拿到的文本自相矛盾 |
| **状态寄生在 View 上** | `StatusPage.valueViews`（`List<TextView>`）当数据容器，`refreshAll` 回调里直接 `setText`；`EnhancePage/ToolsPage` 用 `TextView` 当结果存储；`MainActivity.logBuf` 是 `StringBuilder` + 1.2 万字符截断 | 切页/重进就丢；要重读一次才能恢复；日志无法被别的模块消费 |
| **任务无身份** | `Executors.newFixedThreadPool(3)` + `pool.execute(() -> …)`：无 `JobHandle`、无 owner、无超时、队列无界；`onDestroy()` 只 `shutdownNow()` | 切页后任务照跑；`sink` 回调可能落在已销毁的 Activity 上；`PjctlClient` 12s 超时期间连点会堆任务 |
| **生命周期没人收口** | `Page` 是接口，`onShow/onHide` 由各页自己实现；`switchTab()` 只调新页的 `onHide()`（见 §4.4） | `CastPage` 的 1s ticker 切走后不停；无人 `unobserve`（现在也没有可 observe 的东西） |

两个「好的部分」要保住：`Page` 拆分与 `Ui`/`Theme` 组件化已经完成，本轮不再推翻；缺的是**状态层**与**任务层**——它们正好是这次要补的两块。

### 6.2 `Value<T>` 的并发契约（纯 Java，60 行）

```java
public void set(T v) {
    if (v == ref) return;                       // 引用相同直接跳过
    synchronized (lock) { ref = v; seq++; }      // 换引用 + 版本号，临界区极短
    scheduleDispatch();                          // 不在锁内做任何回调
}

private void scheduleDispatch() {
    if (dispatchPending) return;                 // 30 帧/秒的 frames 计数 → 合并成 1 次/帧
    dispatchPending = true;
    dispatcher.post(this::drain);
}

private void drain() {
    dispatchPending = false;
    final T snapshot = ref;                      // 只取一次，保证一次回调看到同一个版本
    final long s = seq;
    for (Listener<T> l : listeners) {            // CopyOnWriteArrayList：遍历时增删安全
        try { l.onChanged(snapshot, s); }
        catch (Throwable t) { LogBus.get().crash("listener", t); }   // 一个页面炸不影响其他页面
    }
}
```

线程安全要点（逐条对应提问中的「线程安全」）：
- **写**：任意线程，`synchronized` 只保护 `ref/seq` 两个字段的赋值，不包住回调。
- **读**：`get()` 无锁读 `volatile ref`，返回的是不可变对象，调用方随便用。
- **监听**：`CopyOnWriteArrayList`，`observe/unobserve` 任意线程安全；**回调保证在主线程**（`Dispatcher` 决定）。
- **合并**：`dispatchPending` 保证同一帧多次 `set` 只派发一次；`drain()` 里重新读 `ref`，天然「取最新」。
- **粘性**：`observe(l, true)` 立即（在主线程）回调一次当前值，解决「切回页面时先渲染一次」的问题，替代 `switchTab` 里各种初始化。
- **顺序**：`seq` 单调；监听器可拿 `seq` 做「跳过过期快照」。
- **不用 `WeakReference`**：官方 `LifecycleRegistry` 里用弱引用是为了防观察者泄漏[^11]，这里用「显式 `unobserve` + `Subscriptions.clear()`」更可预测；漏掉的观察者在 `debug` 构建里用 `Value.listenerCount()` 打日志抓现行。

### 6.3 状态归属表（现状 → 新归属）

| 现在的字段 / 数据 | 现在在哪（已核对） | 新归属 |
| --- | --- | --- |
| `CastService.running/state/frames/sentBytes` | CastService（`public static volatile`） | `CastState`；服务内每 500ms 推一次 + start/stop/连上/出错时立即推 |
| `castW/castH/castDpi/castHost` | `MainActivity` 字段 | `CastState`（由 `CastRepo.sourceSize()` 算完写回）+ `CastPage` 的本地输入暂存 |
| `castStatusText()` 拼出的文本 | `MainActivity` 现拼 | `CastState.render()` |
| `valueViews`（17 行 TextView） | `StatusPage` 当数据容器 | `DeviceStatus.values`；页面只订阅、只渲染 |
| `EnhancePage`/`ToolsPage` 里的结果 `TextView` | 页内字段 | 页面级 `XxxUiState`（可丢）或 `LogBus`（要留痕的） |
| `remote`（ADB 连接） | `MainActivity` 持有 | `AdbRepo`（`App` 持有）+ `ConnState.adb` |
| `client`（pjctl） | `MainActivity` 持有 | `ProjectorRepo`（`App` 持有）+ `ConnState.pjctl` |
| `client.nonce/qop/opaque/nc/lastError` | `PjctlClient` | 留在内部（协议私有），**不上浮**；`lastError` 拆成 `AppError.detail` |
| `mouse.on / x / y / width / height` | `MouseController` | 仅 `ControlPage` 读 → 留在 `MouseController`，由页面轮询；不上提（避免为一个页开第四片） |
| `tab`（当前页 key） | `MainActivity` | 留在 `MainActivity`（纯 UI 局部状态） |
| `logBuf`（StringBuilder） | `MainActivity` | `LogBus`（环形 400 条 + 观察者） |
| `ShizukuRunner.state()` 的返回值 | 每次现算并 `setText` | `ConnState.shizuku`，`ToolsPage` 订阅 |
| `lastMouseToggle`（防抖时间戳） | `MainActivity` | 搬进 `ControlPage`（只服务一个页面的防抖） |

判断规则一句话：**会被第二个页面读 → 进 `StateStore`；只被自己页面读写的 → 留在 Page，随页面生灭。**

### 6.4 线程模型

现状问题（逐条对着现在的代码）：

| 问题 | 具体位置（已核对） | 后果 |
| --- | --- | --- |
| 池无界、不可取消 | `MainActivity` 的 `Executors.newFixedThreadPool(3)` + `pool.execute(...)` | 队列 `LinkedBlockingQueue` 无上限；没有 `JobHandle`，切页/退出无法停 |
| 无 owner、无超时 | 同上；`runAdb` 里 `remote.connect(ipHost, ADB_PORT)` 超时由 `AdbClient` 内部决定 | `onDestroy()` 之后 `sink` 仍可能被 `ui.post` 投递 |
| ADB 并发不受控 | 3 个线程都可以进 `runAdb` → 都去抢 `Remote.lock` | 后点的「恢复自动帧率」可能先于「切 60Hz」执行；`DisplayTuner.setFps` 里的 `Thread.sleep(900)` 占着池线程 |
| 投递路径多 | `MainActivity.ui`（Handler）+ `ui.post`（十几处）+ `CastPage.ui`（自己的 Handler）+ `runOnUiThread` 残留 | 谁都能改 View；`CastPage` 的 ticker 是匿名 `Runnable` → 持有页面 → 持有 Activity |
| 线程无名字 | 池线程默认 `pool-N-thread-M`，推流线程 `ef52-cast` 是唯一有名字的 | 堆栈/`dumpsys` 里分不清是 pjctl 还是 ADB |
| 契约含糊 | `PageHost.runAdb` 的注释说 sink 在后台线程，实现却在主线程（`ui.post`） | 新页面容易照注释再套一层 `runOnUiThread` |

改进方案：

```
                    ┌────────────── TaskRunner ──────────────┐
 submit(owner,pool,…)│                                        │
  ────────────────►  │  ownerMap: owner → [handle…]           │
                     │  ┌──────────┐ ┌──────────┐ ┌────────┐ │
                     │  │ ADB  x1  │ │  IO  x4  │ │ SCHED  │ │
                     │  │ 队列 16  │ │ 队列 16  │ │  x1    │ │
                     │  └────┬─────┘ └────┬─────┘ └────┬───┘ │
                     │       └────┬───────┴────────────┘     │
                     │            ▼                           │
                     │   Job.run(Task) → T | AppError          │
                     │            │                           │
                     │   handle.cancelled? → 丢弃               │
                     │   owner 已注销?      → 丢弃               │
                     │            ▼                           │
                     │   main.post(cb.onOk / cb.onErr)         │
                     └────────────────────────────────────────┘
```

- **池容量与队列**：`adb=1`（协议串行，`Remote` 的锁因此几乎不再竞争）、`io=4`（HTTP 6s/12s 超时，最多 4 个在飞）、`sched=1`；队列 `ArrayBlockingQueue(16)` + `AbortPolicy` → 满了直接 `AppError(BUSY, "任务排队已满")`，比无声堆积好。线程名：`ef52-adb-1` / `ef52-io-N` / `ef52-sched`。
- **超时**：每个 Job 可带 `deadline`（默认 ADB 20s / HTTP 30s）；`Task.check()` 在超时或取消时抛 `CancelledException`；`Thread.interrupt()` 兜底打断 `read()`/`sleep()`。
- **结果回调**：只有两个方法 `onOk/onErr`，都在主线程；`onOk` 的职责是**写 store / 写 log**，不是写 View。
- **取消**：`cancelOwner(owner)` 在 `BasePage.onHide()` 与 `MainActivity.onDestroy()` 调用；`MainActivity` 用 `this` 当 owner；`CastPage` 用页对象当 owner。
- **防 Activity 销毁后回调**：四层（顺序取消 → handle 标志 → owner 注册表 → 「回调写 store，不写 View」）。`onDestroy` 里额外 `tasks().cancelOwner(this); tasks().shutdown()`（`shutdown()` = `shutdownNow()` + 关 `Remote` + 停 sched）。
- **周期任务**：投屏状态改由 `CastService` 自己每 500ms `store.cast().set(...)`（服务生命周期比 Activity 长，天然正确）；页面不再需要 `castTicker`，`ui.postDelayed` 从代码里消失。
- **`Thread.sleep(900)`**：`DisplayTuner.setFps` 保留语义，但换成 `Task.sleep(900)`，可被取消打断；它跑在 `adb` 单线程上，只影响后续 ADB 任务，不影响 UI。

---

## 7. 错误模型（Q5）

### 7.1 现状

`PjctlClient.post()` 把**所有**失败都压成 `lastError` 字符串后 `return null`：HTTP 状态码、非 JSON 文本、`IOException` 全部丢失类型；`call()` 拿不到 `resultCode` 之外的语义；`Remote.exec()` 用 `new Exception("投影仪 ADB 未连接…")` 造中文异常；`ShizukuRunner.exec()` 直接把 `exit=N` 拼进返回值。→ 上层只能 `toast(e.getMessage())`，日志和用户提示混在同一根字符串里。

### 7.2 类型定义

```java
public enum ErrKind {
    // 基础设施
    BUSY, CANCELLED, TIMEOUT, UNKNOWN,
    // pjctl（HTTP Digest）
    NET_UNREACHABLE,      // ConnectException / UnknownHost / NoRouteToHost
    HTTP_STATUS,          // 400 / 403 / 500…
    AUTH_FAILED,          // 两次 401 仍未通过（握手本身不算错误）
    BAD_RESPONSE,         // 非 JSON / 空体
    PJCTL_RESULT,         // {"resultCode": N≠0}
    // ADB
    ADB_DOWN,             // 重连后仍失败
    ADB_AUTH,             // 投影仪未信任本机公钥
    ADB_IO,               // 单次 IO 失败（Remote 内部已重试一次）
    // Shizuku
    SHIZUKU_MISSING, SHIZUKU_DENIED, SHIZUKU_EXEC,
    // 投屏
    CAST_PERMISSION,      // 用户取消屏幕录制授权
    CAST_SERVICE          // 服务启动/编码器失败
}
```

映射规则（改造点，均在 data 层完成，UI 不解析字符串）：

| 触发点 | 现状 | 归一后 |
| --- | --- | --- |
| 首包 401 + `WWW-Authenticate` | 解析质询、存 `lastError`、`return null`，`call()` 再发一次 | **不算错误**：内部完成握手，最多重发 2 次；只有第 3 次仍 401 → `AUTH_FAILED` |
| 400 `UnKnown request id` | `throw new Exception(cmd + " 返回 FAIL (resultCode=…")` | `HTTP_STATUS(400, cmd)`，`retryable=false`；`AutoKeystone` 的候选探测把它当「该命令不支持」，`logOnly()` |
| `resultCode != 0` | 同上 | `PJCTL_RESULT`，附 `configResultCode`；`retryable=false` |
| 响应体不是 JSON（固件返回 HTML 错误页） | `lastError = "非 JSON 响应: …"` | `BAD_RESPONSE`，`detail` 留前 120 字，`logOnly()`（除非用户在诊断） |
| `SocketTimeoutException` | 吞进 `lastError` | `TIMEOUT`，`retryable=true` |
| `adb` socket 断 | `Remote.exec` 重连一次，再失败抛原异常 | `ADB_IO` → 重连失败则 `ADB_DOWN`（提示「重新连接 ADB」）；`AUTH` 阶段失败 → `ADB_AUTH`（提示「在投影仪上勾选『始终允许』」） |
| `Remote.exec` 未连接 | `new Exception("投影仪 ADB 未连接（先在「连接 ADB」里连一次）")` | `ADB_DOWN`，`userMessage()` 同一句话，`action()`="增强页 → 连接 ADB" |
| Shizuku 未装 / 未授权 | 各调用点自己 `toast("先安装并启动 Shizuku")` | `SHIZUKU_MISSING` / `SHIZUKU_DENIED`，由 `ErrorPresenter` 统一决定跳转/提示 |
| 投屏授权被取消 | `log + toast("投屏授权被取消")` | `CANCELLED`（中性，灰色，不 toast 红色） |

### 7.3 提示策略（`ErrorPresenter.channelFor`）

| Channel | 触发 | 表现 | 例子 |
| --- | --- | --- | --- |
| `LOG_ONLY` | `retryable && 非用户直接触发`、`BAD_RESPONSE`、候选命令探测失败、`CANCELLED` | 只进日志面板（灰） | 17 项刷新里某个 CONFIG 不支持；`NOTIFY_AUTO_QC` 探测失败 |
| `INLINE` | 用户在该页点了按钮、失败属于「本页的一次操作」 | 页面 `OutputPane` 首行 `✗ 帧率切换失败：…` + 建议动作第二行 | 帧率切换失败、读校正失败、投屏启动失败 |
| `TOAST` | 需要立刻知道、且不改变页面内容 | ≤20 字，3s 内同 `signature` 只弹一次 | 「投影仪无响应」「ADB 未连接」 |
| `DIALOG` | 需要用户做决定 | 二次确认：重试 / 去设置 / 取消 | `ADB_AUTH`（去投影仪确认授权）、`SHIZUKU_DENIED`（去 Shizuku 授权） |

补充规则：
- **Toast 去重**：`signature() = kind|cmd|detail前20字`，3 秒窗口；连点 10 次同一个失败只弹 1 次。
- **顶部状态行**永远是连接态的唯一显示位（`ConnState.anyUp()` + `lastError`），不做 toast 轰炸。
- **文案分层**：`userMessage()` 给用户（中文、可执行、不带堆栈）；`detail` 给日志（含 HTTP 码、命令名、120 字响应体）。现在的代码把两者塞进一个 `Exception` 字符串，是这次要改掉的核心。
- **诊断导出**：`ToolsPage`「复制日志」改成导出 `LogBus.dump()` + `ConnState/DeviceStatus/CastState` 的 `render()`，比现在只能复制 `logView.getText()` 完整得多。

---

## 8. 无库的「可复用 UI 组件」（Q6）

### 8.1 现状：已经统一了（这一步不用再做）

`ui/Theme.java`（token）+ `ui/Ui.java`（工厂）已经把「颜色/字号/间距/圆角/按钮/输入框/滑块/状态行」全部收口，5 个页面统一走 `Ui.card(c)` / `Ui.section(c,…)` / `Ui.primary(c,…)`，不再各写一遍。原 `MainActivity` 里的 `btn()/section()/row()/lp()/lbl()/num()` 已全部消失。**结论：Q6 的主体答案已于上一轮落地，本轮只需补两个缺失件 + 把约定钉死。**

### 8.2 组件清单（实况）

| 层 | 位置 | 提供什么 | 谁在用 |
| --- | --- | --- | --- |
| 设计 token | `Theme`（71 行，`static final`） | 颜色 15 个、字号 7 档、间距 S1–S6、圆角 R_*、尺寸 `BTN_H/TOUCH_MIN/INPUT_H` | 所有页面 + `Ui` |
| 形状/文本/容器 | `Ui`（348 行，`static` 方法） | `round/roundStroke/ripple/rippleStroke`、`text/section/label/value/mono/hint`、`column/row/card/divider/statusRow/statusChip` | 所有页面 |
| 控件 | `Ui` | `primary/secondary/textButton/danger/chip`、`input/numberInput/slider/switchRow`、`fullWidth/chipSelected/margin` | 所有页面 |
| 自绘 | `TouchpadView`（230 行） | 触控板（`Listener`/`MouseListener` 回调） | `ControlPage` |

**待补（各 ~50 行，仍不引任何库）**：

| 组件 | 为什么需要 | API |
| --- | --- | --- |
| `OutputPane` | 现在 `Ui.mono` + 手动 `scrollingMovementMethod` + 手动 scroll 在 4 处重复；且没有「限高折叠」 | `setText/appendLine/setTone/setExpanded` |
| `TabBar` | `MainActivity.buildShell()` 里有 40 行 tab 循环 + `setTag(new Object[]{label, indicator})` 这种隐式约定 | `select(key)/setOnSelect(l)` |
| `BasePage` | 见 §5.10：接口版 `Page` 没人收口 `onShow/onHide` 的订阅与取消 | 抽象类，`subscribe(subs)` 钩子 |
| `Ui.buttonRow(...)` | 各页仍在手算 `LinearLayout.LayoutParams(0, dp(BTN_H), 1f)` | `buttonRow(c, b1, b2)` |

### 8.2.1 不引库的实现约定（写进 `Ui` 的类注释，防跑偏）

1. 只 `extends LinearLayout/TextView/Button` 或纯静态工厂，**不写自定义 `onDraw`**（`TouchpadView` 是唯一豁免，因为它是真·自绘控件）。
2. 圆角/描边/水波纹用 `GradientDrawable` + `RippleDrawable`（API 21+ 原生，`minSdk 23` 直接可用），不需要 `CardView`/`MaterialCardView`。
3. 工厂方法**只吃 `Context`**，绝不接 `Activity`/`Page` → 组件本身不可能泄漏。
4. 富组件（`OutputPane`/`TabBar`）把子 View 藏成 `private final`，只暴露语义方法，**不给外部 `addView`**。
5. 所有尺寸写 `Theme.S*` / `Theme.R_*` / `Theme.BTN_H`，禁止再出现字面量 `dp(42)`。

### 8.3 「构建期就能发现」的四道闸（无 Gradle / 无 lint）

| 闸 | 怎么做 | 能挡住什么 |
| --- | --- | --- |
| ① `javac -Xlint:all` | `build.sh` 的 javac 行加 `-Xlint:all,-serial`（现为 `-nowarn`，等于主动闭眼）；对 `state/`、`task/`、`error/`、`repo/` 追加 `-Werror` | 未使用 import、漏 `@Override`、`static` 误用、raw type、fallthrough、`try` 里未处理的 checked 异常 |
| ② `tools/arch-check.sh` | 20 行 grep 闸门，`build.sh` 打包前调用，命中即 `exit 1` | 见下 |
| ③ 单一 token 入口 | 颜色/字号/尺寸只在 `Theme` 定义，`Ui` 只转成像素 | 新页面复制粘贴 `0xFF0E1116`、`dp(42)` 这类魔数 |
| ④ 模板方法收口生命周期 | `BasePage.onShow/onHide` 做成 `final`，内部 `subs.clear() + tasks.cancelOwner(this)`，子类只能覆写 `onShowInner/onHideInner` | 忘记反注册观察者 / 忘记取消任务（现在的 `CastPage` ticker 就是反例） |

`arch-check.sh` 的五条规则（每条都对应本工程踩过的真实问题）：

```bash
#!/usr/bin/env bash
# tools/arch-check.sh —— 无 Gradle 时代的「架构 lint」，build.sh 里调用
set -e
SRC=${1:-app/src}
fail() { echo "arch-check FAIL: $1"; exit 1; }

# 1) 禁 androidx / kotlin（硬约束）
grep -rn "import androidx\.\|import kotlin" "$SRC" --include=*.java && fail "引入 androidx/kotlin"

# 2) new Thread( 只允许在 TaskRunner 与 CastService 的推流线程
grep -rn "new Thread(" "$SRC" --include=*.java \
  | grep -v "task/TaskRunner.java" | grep -v "CastService.java" && fail "裸线程：请用 TaskRunner"

# 3) 可变 static 只允许 StateStore/单例（用 grep -P）
grep -rnP "^\s*(public|protected)?\s*static\s+(?!final|class|void)\w" "$SRC" --include=*.java \
  | grep -v "StateStore.java" && fail "可变 static 字段"

# 4) 分层方向：ui 不得 import 协议类，协议层不得 import ui
grep -rn "import com.dsh.ef52.ui\." "$SRC"/com/dsh/ef52/*.java && fail "协议层反向依赖 UI"

# 5) 页面里不许再出现 runOnUiThread / ui.post（回调已在主线程）
grep -rn "runOnUiThread\|ui\.post(" "$SRC"/com/dsh/ef52/ui && fail "页面内自行切线程"
```

> 说明：没有 Gradle 就没有 `lint`/`detekt`/ArchUnit；把架构规则降级成「构建脚本里的 grep」，是这套工具链下**唯一必然执行**的约束点——它和编译一样，提交前一定会跑。

---

## 9. 迁移顺序（Q7：4 步，每步可编译、可回滚）

> **进度定位**：计划里的「第 4 步拆页」已经由上一轮完成（`MainActivity` 1488 → 574 行，5 个 Page 就位）。所以下面 4 步是**从现在状态出发的剩余路径**，顺序按「风险递增 + 依赖递进」排：先修已在咬人的生命周期问题，再上状态层，然后换线程层，最后统一错误层——每一步都只依赖前一步已经稳定的东西。
>
> 通用前置（**本工程不是 git 仓库**，所以回滚靠快照而不是 `git revert`）：
> 1. 开工前 `cp -a app/src /tmp/ef52-src.bak-$(date +%m%d)`，每步开始前再拍一份；
> 2. 每步结束 `./build.sh`，把 APK 复制成 `EF52-Control-stepN.apk`（版本号写进 `AndroidManifest.xml` 的 `versionName`，便于装回旧包）；
> 3. 回滚 = 用对应快照覆盖 `app/src` + 重跑 `./build.sh`；
> 4. 没有版本控制的情况下，**每步只做一件事**，这样「文件清单」本身就是回滚清单。
> 强烈建议顺手 `git init && git add -A && git commit -m baseline`——上面 4 步会立刻变成一行 `git revert`。

### 第 1 步：生命周期收口（最小改动，先止血）

**加**：`ui/BasePage.java`（§5.10）。
**改**：
1. `MainActivity.switchTab()` —— 记住 `currentPage`，**先 `currentPage.onHide()`，再 show 新页**（修 §4.4 缺陷 1）。
2. `MainActivity.onDestroy()` —— 遍历 `pages.values()` 调 `onHide()`，再 `pool.shutdownNow()`。
3. `CastPage` —— 删掉 `startCast()` 成功后的第二处 `postDelayed(ticker, 1200)`；ticker 只由 `onShow` 启动（修缺陷 4）。
4. 5 个 Page 改为 `extends BasePage`，把现有 `onShow/onHide` 实现挪进 `onShowInner/onHideInner`（纯机械搬运，逻辑不动）。
5. `PageHost` 的 `runAdb/runPjBatch` javadoc 改成「sink 一定在主线程」（修缺陷 3）。

- 验收：①进投屏页→切到工具页→等 10 秒→日志里 **没有** 投屏状态刷新；②投屏中连按「一键投屏」3 次→只有一个 ticker；③返回键退出→logcat 无 `Handler`/`Toast` 相关异常。
- 回滚：还原 `MainActivity` 的 `switchTab/onDestroy` + `CastPage` + `Page` 5 个文件。
- 风险：低。唯一注意 `BasePage.build()` 改成 `final` 后，页面里若有同名 `build()` 会冲突（改名即可，编译期就能发现）。

### 第 2 步：状态层（干掉 static，页面改为订阅）

**加**：`state/{Value,Subscriptions,StateStore,ConnState,DeviceStatus,CastState}`、`util/{Dispatcher,MainDispatcher}`、`App.java`（`android:name=".App"`）、`repo/CastRepo.java`。
**改**：
1. `CastService` —— 删 `public static volatile running/state/frames/sentBytes`；构造 `CastState` 并每 500ms + 关键事件写 store。**过渡期**保留 4 个 `@Deprecated` 只读镜像（服务内赋值），让 `App` 之外的旧代码先编译通过。
2. `MainActivity` —— `castW/H/dpi/host` 挪进 `CastState`/`CastRepo`；`casting()/castStatusText()` 改成读 store（`PageHost` 签名不变）；`stopCast()` 删掉手写 `CastService.state`。
3. `StatusPage` —— `valueViews` 列表保留（纯渲染），但数据源改成「`runPjBatch` 结果 → `DeviceStatus.from()` → 订阅 `store.device()` → `render()`」。
4. `CastPage` —— 订阅 `store.cast()`，`ticker` 整段删除。
5. `EnhancePage`/`ToolsPage` —— 只把「跨页可读」的部分（Shizuku 状态、ADB 连接态）改成订阅 `store.conn()`，其余页面级状态暂时不动。

- 验收：①投屏中切到工具页再切回，状态连续、帧数不回零；②`adb shell am force-stop com.dsh.receiver`（模拟接收端挂掉）→ 状态变「重连中」而不是停在旧帧数；③`grep -rn "CastService\.\(state\|frames\|sentBytes\|running\)" app/src` 只剩 `@Deprecated` 镜像层一处。
- 回滚：还原 `CastService` + `MainActivity` + 2 个页面 + 删 `state/`（`App` 里只 new 了 store，删掉即可）。
- 风险：中。`CastService` 与 UI 同进程（manifest 未设 `android:process`），共享 `StateStore` 成立；**若将来把服务拆进程，这一层要换成 binder/广播**——在 `CastService` 类注释里写死这个前提。

### 第 3 步：任务层（换掉 `newFixedThreadPool(3)`）

**加**：`task/{TaskRunner,Job,Task,JobHandle,Callback,UiSink,CancelledException}`。
**改**：
1. `MainActivity` —— `pool` 换成 `TaskRunner`；`runPj/runPjBatch/runAdb/toggleMouseMode/startCast` 内部改成 `tasks.submit(...)`，**方法签名与 sink 语义不变**（页面零改动，这是本步最大的价值）。
2. `PageHost` 新增 `tasks()`；页面在 `onHideInner()` 里 `tasks().cancelOwner(this)`（`BasePage` 已经代劳，只需 `owner=this`）。
3. `onDestroy()` → `tasks.cancelOwner(this); tasks.shutdown()`。
4. `DisplayTuner` 的 `Thread.sleep(900)` → `Task.sleep(900)`（需要把 `Remote` 传进 `Task`，或用 `Thread.currentThread().isInterrupted()` 判取消，二选一，前者更干净）。
5. `TaskRunner` 里给线程起名 `ef52-adb-1` / `ef52-io-N` / `ef52-sched`。

- 验收：①连点「刷新全部」10 次 → `adb shell ps -T -p <pid> | grep ef52` 只有 1 个 adb 线程在跑；②ADB 任务跑到一半返回退出 → 无 `sink` 回调日志、无崩溃；③切页立刻再切回 → 前一轮任务被取消（日志里出现 `cancelled`），不重复执行。
- 回滚：还原 `MainActivity` 的 5 个 `run*` 方法 + `DisplayTuner`（2 个文件）。
- 风险：中。`AbortPolicy` 在队列满时会直接失败——冒烟时故意连点 30 次验证提示是「任务排队已满」而不是 ANR。

### 第 4 步：错误层 + 日志层（用户体感的最后一公里）

**加**：`error/{ErrKind,AppError,ErrorPresenter}`、`log/{LogBus,LogEntry}`、`compat/Api26.java`、`PjctlApi.java`、`ShellScripts.java`。
**改**：
1. `PjctlClient` —— `post()` 从「吞异常 + `lastError` + return null」改为抛 `AppError`；401 握手在内部完成（最多重发 2 次）；`call()` 把 `resultCode≠0` 映射成 `PJCTL_RESULT`。
2. `Remote.exec()` / `ShizukuRunner.exec()` —— 中文 `new Exception(...)` 换成 `AppError`（`ADB_DOWN`/`SHIZUKU_*`）。
3. `MainActivity` —— `log(String)` 改成写 `LogBus`，`logView` 订阅 `LogBus`（保留 1.2 万字符截断的行为，改成环形 400 条）；`toast` 只留给「用户主动操作的结果」。
4. `PageHost` 新增 `errors()`；各页的 `sink` 里 `ok==false` 分支改成 `errors().present(err, "帧率切换")`。
5. `MainActivity.onActivityResult` 的反射调用挪进 `Api26.startForegroundService(ctx, intent)`；`CastService.foreground()` 的 `NotificationChannel` 反射同样收口。

- 验收：①关掉投影仪电源 → 提示「投影仪无响应」且 3 秒内不重复弹；②投影仪关 ADB → 提示「ADB 未连接」+ 建议动作，而不是 `NullPointerException` 文案；③`pm list packages` 里点一个不存在的包 → 内联红字 + 日志有 `detail`；④日志面板能显示最近 400 条、滚动不卡。
- 回滚：还原 3 个数据类 + `MainActivity` 的 `log/toast` + 页面 sink（逐个页可独立回滚）。
- 风险：中低。`AppError` 是 `Exception` 子类，凡是 `catch (Exception)` 的旧代码仍能接住，**不会因为改造漏点而在运行期炸**——这也是把它设计成 `Exception` 而不是 `RuntimeException` 的原因。

### 9.5 全流程冒烟基线（每步都跑，5 分钟）

1. 冷启动 → 控制页出现，顶栏 chip 显示「未连接」，日志面板 2 行。
2. 点 chip → 输 IP → 连接 → chip 变绿、显示型号/序列号。
3. 状态页 → 刷新全部 → 17 行出值，失败项显示 `-`。
4. 增强页 → 连接 ADB → 设备信息 → 切 60Hz → 恢复 → 切 1080p → 恢复。
5. 投屏页 → 一键投屏 → 投影仪出画面 → 切到工具页 10 秒 → 切回（状态连续）→ 停止 → 再投一次。
6. 工具页 → Shizuku 检测 → 自定义 `pm list packages -d`。
7. 投屏中按返回键退出 → 服务停止、无崩溃、logcat 干净。
8. `adb logcat -d | grep -iE "ef52|leak|FATAL"` 无异常。

## 10. 取舍与遗留

- **不做 SavedState / 进程重启恢复**：目标场景是「连着投影仪现场调」，进程被系统杀掉后重新连接比恢复半截状态更可预期；IP 输入框做一次 `Preferences` 持久化即可（现在连这个都没有，每次手输）。
- **不做全局 EventBus**：3 片状态 + 1 个 `LogBus` 已经覆盖所有跨页通信；再加总线会把「谁改的」重新变模糊。
- **不做多模块（Gradle module）**：`android/nowinandroid` 那种 `:core:data` / `:feature:*` 的切法需要 Gradle，本工程只有 javac；用**包**承担模块的边界职责，靠 `arch-check.sh` 顶替 Gradle 的依赖约束[^6][^7]。
- **不引 Dagger/Hilt**：注解处理器要 javac `-processorpath` + 生成源码目录，构建脚本复杂度暴涨；`App` 里 20 行手工组装完全够用[^3]。
- **`rx/` 与 `cursor/` 不动**：它们跑在投影仪上，与本次控制台重构无耦合；`CastService` 的协议（`EF52CAST 1 …`）保持字节级不变，避免两边同时改。
- **遗留风险**：`PjctlClient` 里硬编码的 `USER/PASS` 与 `DEFAULT_HOST` 属于现场事实，本次不动，但建议下一步挪到 `build-config` 或 `Preferences`（文档层面的建议，不在本次改动范围）。

---

## 11. 参考来源

[^1]: Android Developers — *State holders and UI state*：「You can implement a state holder either through a `ViewModel` or a plain class.」<https://developer.android.com/topic/architecture/ui-layer/stateholders>
[^2]: Android Developers — *UI layer*：UDF、UI 状态不可变、单一可信来源。<https://developer.android.com/topic/architecture/ui-layer>
[^3]: Android Developers — *Manual dependency injection*：应用图、构造器注入、`AppContainer` 手工组装。<https://developer.android.com/training/dependency-injection/manual>
[^4]: Android Developers — *Manual dependency injection (Views)*：非 Compose 的 View 体系下同样适用。<https://developer.android.com/topic/architecture/views/dependency-injection/manual-views>
[^5]: Android Developers — *UI events*：一次性事件（导航、Snackbar）不应塞进 UI 状态。<https://developer.android.com/topic/architecture/ui-layer/events>
[^6]: Android Developers — *Guide to app modularization*：高内聚低耦合、模块边界。<https://developer.android.com/topic/modularization>
[^7]: Android Developers — *Common modularization patterns*：data module / feature module 的职责划分（本工程映射为扁平包：协议类在根包、页面在 `ui/`）。<https://developer.android.com/topic/modularization/patterns>
[^8]: Android Developers — *Asynchronous work with Java threads*：官方给出的「用线程池 + 与主线程通信」Java 写法，本文 `TaskRunner` 的直接依据。<https://developer.android.com/develop/background-work/background-tasks/asynchronous/java-threads>
[^9]: Android Developers — *Processes and threads overview*：主线程唯一可碰 UI、不要阻塞 UI 线程。<https://developer.android.com/guide/components/processes-and-threads>
[^10]: Android Developers — *ViewModel overview*：作用域、`onCleared` 清理语义（本工程用 owner token 手工模拟）。<https://developer.android.com/topic/libraries/architecture/viewmodel>
[^11]: Android Open Source Project — `LifecycleRegistry` 源码快照：观察者集合的增删遍历安全、对 `LifecycleOwner` 的持有方式（`Value` 用 `CopyOnWriteArrayList` + 显式 `unobserve` 而不用弱引用的取舍依据）。<https://android.googlesource.com/platform/frameworks/support/+/ad0d903c03bde2c3fad11ca5ce22f61c5118db3a/lifecycle/lifecycle-runtime/src/nonJvmMain/kotlin/androidx/lifecycle/LifecycleRegistry.nonJvm.kt>
[^12]: Android Developers — *App architecture guide*：关注点分离、至少 UI + data 两层、UI 组件不应持有应用状态。<https://developer.android.com/topic/architecture>
[^13]: `android/nowinandroid` — 官方参考应用：分层（feature / core:data / core:domain / core:designsystem）+ UDF 的工程化落地，本文分层命名的来源。<https://github.com/android/nowinandroid>
[^14]: Android Developers — *State hoisting*：状态提升到「所有读写者的最低公共祖先」，对应本文「跨页才进 StateStore」。<https://developer.android.com/develop/ui/compose/state-hoisting>

> 检索记录：6 轮 `web_search`（12 条查询），覆盖 8 个视角——modern android architecture / UI layer state holders · unidirectional data flow & UI events · manual dependency injection（含 Views 版）· modularization & modularization patterns · Java threads / background work / processes-and-threads · ViewModel lifecycle & plain-class state holder 取舍 · state hoisting · Now in Android 工程结构。
