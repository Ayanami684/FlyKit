# FlyKit

FlyKit 是适配一加 15T（PLZ110，ColorOS 17 / Android 17）的侧滑小窗模块。通过 LSPosed 在系统界面识别下角手势，调用 ColorOS 原生小窗。应用包名为 `io.github.aiexile.flykit`。

## 启用

1. 使用全面屏手势导航。若安装了旧版「侧滑小窗」，请先在 LSPosed 中停用旧模块，避免两者同时接管手势。FlyKit 使用独立包名，需重新选择快捷应用。
2. 在支持现代 libxposed API 101 的 LSPosed 中启用 FlyKit。侧滑手势需要「系统界面」`com.android.systemui`，禁用小窗左右边缘缩放另需「系统框架」`system`。首次勾选系统框架或更新框架代码后需软重启 Android，单独重启系统界面只会更新侧滑手势。
3. 在「功能」页开启「启用侧滑小窗」，进入「轮盘快捷项」。从「工具」和「应用」中共选 1 至 6 项。可跨分类搜索，长按中间的图标拖动排序，轻点移除。修改自动保存。移除最后一项会关闭手势，在同一次编辑中重新选择可恢复开启。
4. 在「功能」页选择左下角、右下角或双侧，可开启横屏停用、查看触发范围。双侧模式下，轻点预览里的方向按钮可查看另一侧。可在「停用名单」中指定暂停手势的应用，点选即生效。游戏模式和游戏应用中自动停用。
5. 从启用的下角向内斜滑 50 dp，滑到图标松手或松手后点选。点固定的「更多」直接显示 FlyKit 的 COUI 悬浮菜单，无需打开设置页。可搜索并使用工具或以小窗打开应用。工具和小窗的可用性取决于固件和已安装的应用，当前仅支持主用户。
6. 点悬浮菜单顶部中间的「FlyKit ›」可直接打开 FlyKit 设置。点右上角「编辑」，轻点工具或应用可添加或移除，编号表示轮盘顺序。顶部的减号可移除已选项。点「完成」保存，点「取消」放弃修改。悬浮菜单中至少保留一项，避免关闭手势。

## 小窗缩放

在「功能 → 系统小窗」开启「禁用左右边缘缩放」，重新打开小窗即可生效。该开关默认关闭，独立于侧滑手势，适用于所有使用 ColorOS 原生小窗的应用。开启后左右侧边不再触发缩放，两个下角、底边和顶部控件保留系统行为。关闭开关并重新打开小窗可恢复。此设置通过 LSPosed 远程偏好保存。

## 侧滑手势

触发范围为从屏幕下角量起的四分之一圆。FlyKit 分别读取左右下角的屏幕圆角半径，补偿圆角沿对角线切掉的距离。触发半径限定在 40 至 56 dp，缺少圆角数据时使用 48 dp。一加 15T 在 560 dpi、圆角半径 160 像素时约为 49 dp。两处预览使用同一计算方式。其他机型仍需兼容相应的 ColorOS 手势和小窗接口。

起滑向内和向上的位移各达到 3 dp 且方向符合斜滑要求时接管手势。角落内侧的独立输入通道仅在识别期间暂停合并移动事件。超过 50 dp、方向仍符合要求时展开轮盘。应用为系统返回手势设置的排除区不会缩小触发范围。如果与某个应用的斜滑操作冲突，可将它加入「停用名单」。

手势启用且主用户解锁后，「更多」在后台准备应用列表和首屏图标。滚动或搜索时按需加载其他图标，额外缓存最多 24 个。安装、卸载或更改应用及系统配置变化后会重新准备。缓存只保留在系统界面进程的内存中。

「设置」页显示运行环境、设备信息和诊断。诊断等待当前系统界面的回应，未回应时请检查作用域和全面屏手势。升级模块后请先打开一次 FlyKit，再点「功能」页右上角的环形箭头，确认并授予 Root 权限后只重启系统界面。平时修改配置无需重启。旧版进程无法回应新版诊断。

「关于」页展示版本和开源致谢。可左右滑动或点击底部导航，在「功能」「设置」「关于」之间切换。遇到系统界面异常时，在 LSPosed 中停用 FlyKit 并重启。系统更新可能改变内部接口。

## 闪屏或底层页面跟着滑动

出现异常后尽快打开「设置 → 诊断 → 收集详细日志」。无需事先连接电脑或开启录制。等待保存结果，在手机的 `Download/FlyKit/` 中找到对应时间的 TXT 文件。请保留这份文件和大致发生时间，避免在收集前重启系统界面。文件不会自动上传。

系统界面在内存中循环保留约 96 Ki 字符的近期记录，写满后覆盖旧行，进程重启后清空。记录包括角落候选手势的位置、移动批次、接管及取消、附近的最近任务动画、轮盘绘制、焦点及关闭原因。点击收集后，FlyKit 会申请 Root 补充日志缓冲区中仍可用的输入分发和动画标记。拒绝授权仍可保存模块记录。仅输出预定义的系统事件，不保存原始 logcat、窗口标题、应用包名或屏幕内容。

时间线按本机时间排列。`#` 后是手势按下时的系统运行毫秒数，`+` 后为收到回调时距按下的毫秒数。每个 `毫秒@x,y` 为按下后该时刻的触摸坐标，单位为像素。Shell 和系统事件按时间对齐，同一时间出现不代表存在因果关系。首帧提交也不保证屏幕已显示那一帧。

## 工程结构

- [COUI 界面](app/src/main/java/io/github/aiexile/flykit/ui) 包含三页导航和停用名单弹窗。轮盘快捷项编辑页和触发范围预览使用 Miuix 展开转场，支持跟手返回，退出时收回到原入口。
- [配置与手势](app/src/main/java/io/github/aiexile/flykit) 中的 SettingsActivity 负责应用枚举和配置写入。ConfigProvider 仅允许系统界面读取配置、更新快捷项列表及回复诊断。EdgeModule、CornerInput、Swipe 和 GesturePolicy 负责手势处理，StripView 与轮盘预览共用 Swipe.Arc 坐标。MoreMenu 显示悬浮菜单，SidebarTool 调用系统工具，Zoom 调用系统小窗。
- [Xposed 入口和作用域](app/src/main/resources/META-INF/xposed) 使用 API 101。[SideResize](app/src/main/java/io/github/aiexile/flykit/SideResize.java) 在系统框架合并小窗触摸区域之前，按设置清空左右边缘和对应的扩展区域。模块查询桌面应用和系统工具，运行时从智能侧边栏读取图标，无需网络权限。依赖与资源来源见 [THIRD_PARTY.md](THIRD_PARTY.md)。

## 构建与验证

使用 JDK 21、Android SDK Platform 37.2 和 Build Tools 37.0.0。设置 ANDROID_HOME 后在工程根目录运行以下 PowerShell 命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
$src = 'app/src/main/java/io/github/aiexile/flykit'
javac --release 17 -encoding UTF-8 -d build/checks "$src/Swipe.java" "$src/IconCrop.java" checks/SwipeCheck.java
java -cp build/checks io.github.aiexile.flykit.SwipeCheck
python checks/check_apk.py app/build/outputs/apk/debug/app-debug.apk '<目标固件的 SystemUI.apk 路径>' '<目标固件的 oplus-services.jar 路径>'
```

本地调试签名 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。静态检查只验证清单、类名和固件引用。真机脚本 `python checks/device_swipes.py <设备序列号>` 会打开设置页并执行 10 次滑动，只适用于已解锁、1216 × 2640、560 dpi 的 PLZ110。先启用双侧手势并配置至少一个快捷应用，运行期间保持手机空闲。

验证小窗缩放时，开启「禁用左右边缘缩放」，用 `adb shell am start -W --windowingMode 100 -n com.coloros.calculator/com.android.calculator2.Calculator` 重新打开系统计算器。让默认尺寸的小窗在屏幕中间保持焦点，等动画结束后运行 `python checks/device_swipes.py <设备序列号> --resize`。脚本会检查两侧中点的触摸区域，确认拖动左右侧边时尺寸不变，再分别从左下角缩小、右下角放大。

验证应用手势排除区时，在同一台设备上打开红果免费番剧首页，运行 `python checks/device_swipes.py <设备序列号> --hongguo both`。脚本按左右两侧分别检查排除区内的角落内侧、侧边和底边，在缩小后的触发区外检查原先的间隙不再唤起轮盘。页面或排除区变化时会停止测试。单侧模式下可将 `both` 换成 `left` 或 `right`。

验证预测性返回时，冷启动后打开「轮盘快捷项」或「查看触发范围」，从左右边缘缓慢向内滑动。页面应随滑动距离缩小，拖回边缘松手后恢复全屏，确认返回后收回原入口。ColorOS 17 上，SettingsActivity 在窗口挂载后重新设置一次原有窗口参数，以恢复连续的系统返回进度。直接向 Compose 注入进度的测试无法验证这一步。
