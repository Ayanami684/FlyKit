# FlyKit 开发与调试

[返回项目首页](../README.md) · [依赖与资源来源](../THIRD_PARTY.md)

## 构建 APK

准备 JDK 21、Android SDK Platform 37.2 和 Build Tools 37.0.0。将 `ANDROID_HOME` 指向 Android SDK，在项目根目录执行以下命令。

```powershell
.\gradlew.bat :app:assembleDebug
```

生成的 APK 使用本地调试签名，位于 `app/build/outputs/apk/debug/app-debug.apk`。应用包名为 `io.github.aiexile.flykit`。在 macOS 或 Linux 上使用 `./gradlew :app:assembleDebug`。

## 作用域和重启

模块使用 libxposed API 102，由[运行环境页面](../app/src/main/java/io/github/aiexile/flykit/ui/Framework.kt)按功能动态申请作用域，在 LSPosed 中确认授权。

| 功能 | 作用域 | 首次授权或更新对应代码后 |
| --- | --- | --- |
| 侧滑手势、轮盘和点击小窗外部关闭 | 系统界面 `com.android.systemui` | 重启系统界面 |
| 长按迷你窗、禁用左右边缘缩放 | 系统框架 `system` | 软重启 Android |

「功能」页右上角的环形箭头只会重启系统界面。更新模块后先打开一次 FlyKit，再重启相应进程。「设置 → 诊断 → 重新检测」会分别查询当前系统界面和系统框架，旧进程可能无法回应新版诊断。

## 代码导览

- [设置界面](../app/src/main/java/io/github/aiexile/flykit/ui)提供三页导航、快捷项编辑、触发范围预览和停用名单。编辑页和预览页通过 Miuix Navigation 处理展开转场和预测性返回。
- [SettingsActivity](../app/src/main/java/io/github/aiexile/flykit/SettingsActivity.kt) 枚举应用并写入配置。[ConfigProvider](../app/src/main/java/io/github/aiexile/flykit/ConfigProvider.java) 只允许系统界面读取配置和更新快捷项。系统框架可单独回复诊断，不能改动快捷项。
- [EdgeModule](../app/src/main/java/io/github/aiexile/flykit/EdgeModule.java)、CornerInput、[Swipe](../app/src/main/java/io/github/aiexile/flykit/Swipe.java) 和 GesturePolicy 处理触摸输入。StripView 和轮盘预览共用 `Swipe.Arc` 坐标。
- [MoreMenu](../app/src/main/java/io/github/aiexile/flykit/MoreMenu.kt) 显示悬浮菜单，SidebarTool 调用系统工具，Zoom 请求原生小窗。工具图标从本机智能侧边栏读取。
- [SideResize](../app/src/main/java/io/github/aiexile/flykit/SideResize.java) 在系统框架合并小窗触摸区域前清空左右边缘及其扩展区域。开关默认关闭，通过 LSPosed 远程偏好保存。切换后重新打开小窗生效，两个下角、底边和顶部控件保持系统行为。

## 手势与轮盘

触发范围为从屏幕下角量起的四分之一圆。FlyKit 分别读取左右下角的屏幕圆角半径，补偿圆角沿对角线切掉的距离。触发半径限定在 40 至 56 dp，缺少圆角数据时使用 48 dp。一加 15T 在 560 dpi、圆角半径 160 像素时约为 49 dp。两处预览使用同一计算方式。其他机型仍需兼容相应的 ColorOS 手势和小窗接口。

起滑向内和向上的位移各达到 3 dp 且方向符合斜滑要求时接管手势。角落内侧的独立输入通道仅在识别期间暂停合并移动事件。超过 50 dp、方向仍符合要求时展开轮盘。应用为系统返回手势设置的排除区不会缩小触发范围。如果与某个应用的斜滑操作冲突，可将它加入「停用名单」。

轮盘展开后，滑回原屏幕角 50 dp 内或起滑点 30 dp 内会立即取消选择。经典版在这次手势内保持收起。灵动版保留同一个轮盘，按住向外拖到距屏幕角至少 62 dp 且距起滑点至少 42 dp 时重新展开。两个方向的阈值相差 12 dp，避免边界抖动。收起时松手直接取消。展开后在图标上松手选中该项，在空白处松手默认等待点选 5 秒，开启「松手关闭轮盘」后直接收起。截屏等工具会等轮盘移除后再执行。

「动效风格」使用 `wheelStyle` 保存并随快捷项配置传给 SystemUI，旧配置和未知值默认使用「FlyKit 灵动」。轮盘和设置弹窗共用 [WheelRenderer](../app/src/main/java/io/github/aiexile/flykit/WheelRenderer.java) 和 `Swipe.Arc` 命中区域。轻点预览重播，沿图标拖动可接管演示，松手后自动重新展开。预览不会打开应用或执行工具。点「应用」后下次手势生效。

「Flyme 经典」保留原有的两段旋转和白环选中效果。「FlyKit 灵动」由 [FluidMotion](../app/src/main/java/io/github/aiexile/flykit/FluidMotion.java) 根据起滑方向错开各图标的展开时间。手指靠近时图标放大，相邻图标让位，选中后白环贴着图标边缘显示。换选时弹簧保留当前位置和速度。滑回取消范围前可以来回拖动，轮盘随手指收拢或展开。取消、回撤、选中和打开「更多」分别从最后显示的位置开始退场。

手势开始、轮盘展开和选中快捷项时会检查当前场景。「更多」中的选择也会重新检查。桌面和最近任务根据前台活动类型、桌面启动意图及系统桌面包名识别。系统通话界面按前台包名 `com.android.incallui` 识别。通知栏和控制中心读取 `SideGestureDetector.mSysUiFlags`，分屏使用 `OplusSplitScreenManager.isInSplitScreenMode()`，避免误拦普通小窗。这些限制始终生效，无需额外作用域。

「更多」使用 Android 原生 View 和四列 RecyclerView。选中时记录图标在屏幕上的实际中心和大小，菜单从该处展开。灵动版在菜单首帧提交后交接图标，圆形轮廓展开成圆角卡片，标题和列表依次出现。关闭时整张卡片向图标方向收拢并淡出，省去最后还原蓝色按钮的过程。经典版仍缩回图标位置。键盘改变面板大小后，收起动画会按新的窗口位置重新计算。系统允许跨窗口模糊时，圆角面板使用模糊背景，关闭模糊时使用不透明背景。点顶部「FlyKit 设置」进入应用，点「展开」查看其余工具。编辑轮盘后点「完成」保存并返回当前菜单，点「取消」放弃本次修改。

手势启用且主用户解锁后，「更多」在后台准备应用列表、首屏图标和「展开」的四格预览。滚动或搜索时按需加载其他图标，额外缓存最多 24 个。安装、卸载或更改应用及系统配置变化后会重新准备。缓存只保留在系统界面进程的内存中。

选择 1 至 6 个快捷项。设置页中移除最后一项会关闭手势，在同一次编辑中重新选择可恢复开启。悬浮菜单中至少保留一项才能保存。双侧模式下，轻点预览里的方向按钮可以切换预览方向。

## 检测更新

启动设置界面或重新检测时，[GitHubUpdates](../app/src/main/java/io/github/aiexile/flykit/GitHubUpdates.kt) 匿名查询 `Ayanami684/FlyKit` 的 GitHub 标签，按主版本、次版本和修订号取最高版本，忽略预发布和非版本标签。仓库需公开可读。版本检测以标签为准，更新日志来自该标签对应的 Release 正文，工作流完成后才有 APK。启动弹窗、首页提示和更新页共享一次检测结果。网络故障时可用上次缓存的新版信息继续操作。

发布前同步修改 `versionName`、`versionCode` 和[内置更新日志](../app/src/main/res/values/changelog.xml)，用与 `versionName` 一致的标签（如 `0.7.11` 或 `v0.7.11`）触发发布工作流。内置日志仅在版本号与当前安装包一致时显示。

用户点击下载后，[ApkDownloads](../app/src/main/java/io/github/aiexile/flykit/ApkDownloads.kt) 通过 JobScheduler 调度后台任务。临时文件按标签、附件 ID 和大小分开保存。恢复时发送 Range 请求，服务端返回完整响应则覆盖重下。发布到公共 `Download/` 目录前核对大小、GitHub 提供的 SHA-256（若有）、应用包名及版本。安装由用户确认，安装包须与已安装应用签名兼容。

下载前可选择「跳过此版本」。该标签的启动弹窗和首页提示会隐藏，新标签照常提醒。通过「关于 → 检测更新」仍可下载此版本或恢复提醒。下载中或暂停后可点左侧「取消下载」清除未完成的文件，下次下载会从头开始。

收到 `MY_PACKAGE_REPLACED` 或再次打开应用时，按已安装版本和下载记录清理旧文件。只删除记录中内容摘要匹配的安装包和过期的私有下载片段。取消安装时保留新版 APK。

## 设备信息

「设置」页显示运行环境、设备信息和诊断。设备名称优先使用本机的商品名，无法读取时尝试系统设备名称。处理器名称优先匹配本机 ColorOS 设置中的型号表，缺少对应条目时使用内置对照表。匹配在本地完成，无法确定具体型号时显示系列或厂商名称。

## 固件兼容性

[RomAccess](../app/src/main/java/io/github/aiexile/flykit/RomAccess.java) 根据实际 Class 缓存反射结果。读取属性时允许查找父类和已知别名。安装 Hook 只匹配目标类自身声明的方法，校验参数、返回值和静态标志，避免挂到通用父类。迷你窗优先读取 isMiniZoomState()，缺失时只认 getFlexibleZoomState() 或 mFlexibleZoomState 等于 2 的可见任务。释放回调支持一个或两个参数。

[HookReport](../app/src/main/java/io/github/aiexile/flykit/HookReport.java) 在两个进程中分别监听带随机令牌的诊断请求，不依赖侧滑已触发。每次最多等待 2.5 秒，保留单侧回应。只有版本与协议匹配且明确不可用的功能才会限制开启。权限未授予、旧进程和超时不等于固件不支持。详细日志包含六项检测结果。

## 诊断日志

出现异常后尽快打开「设置 → 诊断 → 收集详细日志」。无需事先连接电脑或开启录制。等待保存结果，在手机的 `Download/FlyKit/` 中找到对应时间的 TXT 文件。请保留这份文件和大致发生时间，避免在收集前重启系统界面。文件不会自动上传。

系统界面在内存中循环保留约 96 Ki 字符的角落手势记录，包括位置、移动批次、接管及取消、轮盘绘制、焦点及关闭原因。另存最近 512 条记录，涵盖最近任务动画和跳过角落手势的原因。写满后覆盖旧行，进程重启后清空。

点击收集后，FlyKit 会申请 Root，补充系统缓冲区中的输入分发、窗口焦点、壁纸层显隐和桌面上滑记录。导出包含收集前 3 分钟内仍可读取的事件，即使没有触发轮盘也会保留。更早的角落手势仍会匹配附近的系统记录。桌面历史容量有限，`quickstepMarkers=0` 表示没有读到近期的桌面手势标记。拒绝授权仍可保存模块记录。仅输出预定义的系统事件，不保存原始日志、窗口标题、应用包名或屏幕内容。

`flykitMonitor=true` 只表示输入分发列表中包含 FlyKit 监听器。`pilfer returned` 表示接管调用返回，`wheel draw first` 表示轮盘首次绘制。`quickstep settled` 记录桌面最终执行的动作。壁纸层可见时仍可能被其他窗口遮挡。

排查「更多」唤起延迟时，`menu create cached=true` 表示初始列表与首屏图标已预加载。`menu first frame committed elapsedMs=…` 记录从选中「更多」到菜单首帧提交的毫秒数。首帧提交不保证屏幕已显示那一帧。

时间线按本机时间排列。`#` 后是手势按下时的系统运行毫秒数，`+` 后为收到回调时距按下的毫秒数。每个 `毫秒@x,y` 为按下后该时刻的触摸坐标，单位为像素。Shell 和系统事件按时间对齐，同一时间出现不代表存在因果关系。

## 自动检查

先构建 APK，再在项目根目录运行单元测试、Lint 和独立的手势检查。最后一条命令还需要 Python 和同一固件的文件，请替换占位路径。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
$src = 'app/src/main/java/io/github/aiexile/flykit'
javac --release 17 -encoding UTF-8 -d build/checks "$src/Swipe.java" "$src/IconCrop.java" checks/SwipeCheck.java
java -cp build/checks io.github.aiexile.flykit.SwipeCheck
python checks/check_apk.py app/build/outputs/apk/debug/app-debug.apk '<目标固件的 SystemUI.apk 路径>' '<目标固件的 oplus-services.jar 路径>' '<目标固件的 services.jar 路径>'
```

只提供 SystemUI.apk 时会跳过系统框架检查。提供 oplus-services.jar 后可检查迷你窗和缩放，如有 services.jar 可进一步核对 Task 相关接口。缺少必要引用时脚本会列出受影响的功能并返回非零值。可选接口缺失只提示警告。静态检查只验证清单、类名和固件引用，真机行为需要单独验证。

## 真机验证

### 侧滑手势

真机脚本 `python checks/device_swipes.py <设备序列号>` 会打开设置页并执行 10 次滑动，只适用于已解锁、1216 × 2640、560 dpi 的 PLZ110。先启用双侧手势，关闭「松手关闭轮盘」并配置至少一个快捷应用，运行期间保持手机空闲。

手动检查自动停用时，在桌面、最近任务、系统通话界面和分屏中分别从左右下角斜滑，再从普通应用展开通知栏和控制中心重复测试。各场景均应保留系统手势且不出现轮盘。每次回到普通应用或收起面板后，轮盘应恢复。另检查普通拨号页和悬浮小窗，确认仍能触发。

### 点击小窗外部关闭

[OutsideDismiss](../app/src/main/java/io/github/aiexile/flykit/OutsideDismiss.java) 监听 SystemUI 的 FlexibleTaskManager，在主屏幕上跟踪主用户获得焦点的普通小窗。关闭时按原生菜单的方式发送 `FLEXIBLE_TASK_CLOSE_EVENT`，保留最近任务。[OutsideTap](../app/src/main/java/io/github/aiexile/flykit/OutsideTap.java) 排除所有可见小窗、拖动手柄、缩放区域、系统栏和输入法。拖动、长按和多指操作会取消点击识别。

- 单击模式使用 [OutsideTapView](../app/src/main/java/io/github/aiexile/flykit/OutsideTapView.java) 从按下开始拦截外部触摸。
- 双击模式使用 [OutsideDoubleTap](../app/src/main/java/io/github/aiexile/flykit/OutsideDoubleTap.java) 独立监听主屏幕输入，不添加拦截窗口。首次点击导致焦点转移到下层时，只要原小窗仍然可见且处于普通状态，就继续跟踪。第二次按下符合时间和距离条件时调用 `pilferPointers()`，抬起后确认是点击才关闭。第一下会传给下层，第二下的拦截取决于分发时序。第二下改为拖动时不会关闭小窗，但该次触摸可能已被接管。

真机验证时，在 FlyKit「功能」页用小窗打开计算器。单击模式下，点「设置」应只关闭计算器。双击模式下，点「设置」应切换页面并保留计算器，从小窗下方上滑应滚动列表。再双击「功能」应切换页面并关闭计算器。重复测试移动、缩放、切换焦点、输入法和熄屏解锁。关闭功能或收起计算器后，用 `adb shell dumpsys input` 确认 `FlyKit.Outside` 和 `FlyKit.OutsideDouble` 均已移除。

### 长按迷你窗

系统框架中的 MiniController 监听 FlexibleCaptionView 的单指长按。MiniNative 通过 FlexibleWindowAnimator 缩放原始任务，MiniResize 在回弹动画结束后核对任务位置、尺寸和比例，再同步迷你窗信息。仅菜单显示期间添加 FlyKit.MiniMenu。

用计算器从普通小窗缩成迷你窗，确认短按仍恢复、拖动不弹菜单。长按后松手点缩放，检查只有一个真实窗口，拖动后再长按缩回，重复两次。检查旋转、应用退出和快速切换任务。用媒体应用确认静音及恢复，切回普通小窗后声音应恢复。菜单退出后用 `adb shell dumpsys window windows` 确认没有 FlyKit.MiniMenu 和 FlyKit.MiniPreview。

### 小窗缩放

开启「禁用左右边缘缩放」，用 `adb shell am start -W --windowingMode 100 -n com.coloros.calculator/com.android.calculator2.Calculator` 重新打开系统计算器。让默认尺寸的小窗在屏幕中间保持焦点，等动画结束后运行 `python checks/device_swipes.py <设备序列号> --resize`。脚本会检查两侧中点的触摸区域，确认拖动左右侧边时尺寸不变，再分别从左下角缩小、右下角放大。

### 应用手势排除区

在同一台设备上打开红果免费番剧首页，运行 `python checks/device_swipes.py <设备序列号> --hongguo both`。脚本按左右两侧分别检查排除区内的角落内侧、侧边和底边，在缩小后的触发区外检查原先的间隙不再唤起轮盘。页面或排除区变化时会停止测试。单侧模式下可将 `both` 换成 `left` 或 `right`。

### 预测性返回

冷启动后打开「轮盘快捷项」或「查看触发范围」，从左右边缘缓慢向内滑动。页面应随滑动距离缩小，拖回边缘松手后恢复全屏，确认返回后收回原入口。ColorOS 17 上，SettingsActivity 在窗口挂载后重新设置一次原有窗口参数，以恢复连续的系统返回进度。直接向 Compose 注入进度的测试无法验证这一步。
