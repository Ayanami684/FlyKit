# FlyKit 开发与调试

[返回项目首页](../README.md) · [依赖与资源来源](../THIRD_PARTY.md)

## 构建 APK

准备 JDK 21、Android SDK Platform 37.2 和 Build Tools 37.0.0。将 `ANDROID_HOME` 指向 Android SDK，在项目根目录执行以下命令。

```powershell
.\gradlew.bat :app:assembleDebug
```

生成的 APK 使用本地调试签名，位于 `app/build/outputs/apk/debug/app-debug.apk`。应用包名为 `io.github.aiexile.flykit`。在 macOS 或 Linux 上使用 `./gradlew :app:assembleDebug`。

## 作用域和重启

模块使用 libxposed API 101，在 LSPosed 中按需勾选[作用域](../app/src/main/resources/META-INF/xposed/scope.list)。

| 功能 | 作用域 | 首次授权或更新对应代码后 |
| --- | --- | --- |
| 侧滑手势和轮盘 | 系统界面 `com.android.systemui` | 重启系统界面 |
| 禁用左右边缘缩放 | 系统框架 `system` | 软重启 Android |

「功能」页右上角的环形箭头只会重启系统界面。更新模块后先打开一次 FlyKit，再重启相应进程。「设置 → 诊断 → 重新检测」会查询当前系统界面，旧进程可能无法回应新版诊断。

## 代码导览

- [设置界面](../app/src/main/java/io/github/aiexile/flykit/ui)提供三页导航、快捷项编辑、触发范围预览和停用名单。编辑页和预览页通过 Miuix Navigation 处理展开转场和预测性返回。
- [SettingsActivity](../app/src/main/java/io/github/aiexile/flykit/SettingsActivity.kt) 枚举应用并写入配置。[ConfigProvider](../app/src/main/java/io/github/aiexile/flykit/ConfigProvider.java) 只允许系统界面读取配置、更新快捷项及回复诊断。
- [EdgeModule](../app/src/main/java/io/github/aiexile/flykit/EdgeModule.java)、CornerInput、[Swipe](../app/src/main/java/io/github/aiexile/flykit/Swipe.java) 和 GesturePolicy 处理触摸输入。StripView 和轮盘预览共用 `Swipe.Arc` 坐标。
- [MoreMenu](../app/src/main/java/io/github/aiexile/flykit/MoreMenu.kt) 显示悬浮菜单，SidebarTool 调用系统工具，Zoom 请求原生小窗。模块从智能侧边栏读取工具图标，无需网络权限。
- [SideResize](../app/src/main/java/io/github/aiexile/flykit/SideResize.java) 在系统框架合并小窗触摸区域前清空左右边缘及其扩展区域。开关默认关闭，通过 LSPosed 远程偏好保存。切换后重新打开小窗生效，两个下角、底边和顶部控件保持系统行为。

## 手势与轮盘

触发范围为从屏幕下角量起的四分之一圆。FlyKit 分别读取左右下角的屏幕圆角半径，补偿圆角沿对角线切掉的距离。触发半径限定在 40 至 56 dp，缺少圆角数据时使用 48 dp。一加 15T 在 560 dpi、圆角半径 160 像素时约为 49 dp。两处预览使用同一计算方式。其他机型仍需兼容相应的 ColorOS 手势和小窗接口。

起滑向内和向上的位移各达到 3 dp 且方向符合斜滑要求时接管手势。角落内侧的独立输入通道仅在识别期间暂停合并移动事件。超过 50 dp、方向仍符合要求时展开轮盘。应用为系统返回手势设置的排除区不会缩小触发范围。如果与某个应用的斜滑操作冲突，可将它加入「停用名单」。

手势启用且主用户解锁后，「更多」在后台准备应用列表和首屏图标。滚动或搜索时按需加载其他图标，额外缓存最多 24 个。安装、卸载或更改应用及系统配置变化后会重新准备。缓存只保留在系统界面进程的内存中。

选择 1 至 6 个快捷项。设置页中移除最后一项会关闭手势，在同一次编辑中重新选择可恢复开启。悬浮菜单中至少保留一项才能保存。双侧模式下，轻点预览里的方向按钮可以切换预览方向。

## 诊断日志

出现异常后尽快打开「设置 → 诊断 → 收集详细日志」。无需事先连接电脑或开启录制。等待保存结果，在手机的 `Download/FlyKit/` 中找到对应时间的 TXT 文件。请保留这份文件和大致发生时间，避免在收集前重启系统界面。文件不会自动上传。

系统界面在内存中循环保留约 96 Ki 字符的近期记录，写满后覆盖旧行，进程重启后清空。记录包括角落候选手势的位置、移动批次、接管及取消、附近的最近任务动画、轮盘绘制、焦点及关闭原因。点击收集后，FlyKit 会申请 Root 补充日志缓冲区中仍可用的输入分发和动画标记。拒绝授权仍可保存模块记录。仅输出预定义的系统事件，不保存原始 logcat、窗口标题、应用包名或屏幕内容。

时间线按本机时间排列。`#` 后是手势按下时的系统运行毫秒数，`+` 后为收到回调时距按下的毫秒数。每个 `毫秒@x,y` 为按下后该时刻的触摸坐标，单位为像素。Shell 和系统事件按时间对齐，同一时间出现不代表存在因果关系。首帧提交也不保证屏幕已显示那一帧。

## 自动检查

先构建 APK，再在项目根目录运行单元测试、Lint 和独立的手势检查。最后一条命令还需要 Python 和目标固件中的两个文件，请替换占位路径。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
$src = 'app/src/main/java/io/github/aiexile/flykit'
javac --release 17 -encoding UTF-8 -d build/checks "$src/Swipe.java" "$src/IconCrop.java" checks/SwipeCheck.java
java -cp build/checks io.github.aiexile.flykit.SwipeCheck
python checks/check_apk.py app/build/outputs/apk/debug/app-debug.apk '<目标固件的 SystemUI.apk 路径>' '<目标固件的 oplus-services.jar 路径>'
```

静态检查只验证清单、类名和固件引用。真机行为需要单独验证。

## 真机验证

### 侧滑手势

真机脚本 `python checks/device_swipes.py <设备序列号>` 会打开设置页并执行 10 次滑动，只适用于已解锁、1216 × 2640、560 dpi 的 PLZ110。先启用双侧手势并配置至少一个快捷应用，运行期间保持手机空闲。

### 小窗缩放

开启「禁用左右边缘缩放」，用 `adb shell am start -W --windowingMode 100 -n com.coloros.calculator/com.android.calculator2.Calculator` 重新打开系统计算器。让默认尺寸的小窗在屏幕中间保持焦点，等动画结束后运行 `python checks/device_swipes.py <设备序列号> --resize`。脚本会检查两侧中点的触摸区域，确认拖动左右侧边时尺寸不变，再分别从左下角缩小、右下角放大。

### 应用手势排除区

在同一台设备上打开红果免费番剧首页，运行 `python checks/device_swipes.py <设备序列号> --hongguo both`。脚本按左右两侧分别检查排除区内的角落内侧、侧边和底边，在缩小后的触发区外检查原先的间隙不再唤起轮盘。页面或排除区变化时会停止测试。单侧模式下可将 `both` 换成 `left` 或 `right`。

### 预测性返回

冷启动后打开「轮盘快捷项」或「查看触发范围」，从左右边缘缓慢向内滑动。页面应随滑动距离缩小，拖回边缘松手后恢复全屏，确认返回后收回原入口。ColorOS 17 上，SettingsActivity 在窗口挂载后重新设置一次原有窗口参数，以恢复连续的系统返回进度。直接向 Compose 注入进度的测试无法验证这一步。
