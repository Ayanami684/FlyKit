# FlyKit

FlyKit 是适配一加 15T（PLZ110，ColorOS 17 / Android 17）的侧滑小窗模块。通过 LSPosed 在系统界面识别下角手势，调用 ColorOS 原生小窗。应用包名为 `io.github.aiexile.flykit`。

## 启用

1. 使用全面屏手势导航。若安装了旧版「侧滑小窗」，请先在 LSPosed 中停用旧模块，避免两者同时接管手势。FlyKit 使用独立包名，需重新选择快捷应用。
2. 在支持现代 libxposed API 101 的 LSPosed 中启用 FlyKit，作用域只勾选「系统界面」`com.android.systemui`，重启系统界面或手机。
3. 在「功能」页开启「启用侧滑小窗」，进入「轮盘快捷项」。从「工具」和「应用」中共选 1 至 6 项。可跨分类搜索，长按中间的图标拖动排序，轻点移除。修改自动保存。移除最后一项会关闭手势，在同一次编辑中重新选择可恢复开启。
4. 在「功能」页选择左下角、右下角或双侧，可开启横屏停用、查看触发范围。双侧模式下，轻点预览里的方向按钮可查看另一侧。可在「停用名单」中指定暂停手势的应用，点选即生效。游戏模式和游戏应用中自动停用。
5. 从启用的下角向内斜滑 50 dp，滑到图标松手或松手后点选。点固定的「更多」直接显示 FlyKit 的 COUI 悬浮菜单，无需打开设置页。可搜索并使用工具或以小窗打开应用。工具和小窗的可用性取决于固件和已安装的应用，当前仅支持主用户。
6. 在悬浮菜单右上角点「编辑」，轻点工具或应用可添加或移除，编号表示轮盘顺序。顶部的减号可移除已选项。点「完成」保存，点「取消」放弃修改。悬浮菜单中至少保留一项，避免关闭手势。

「设置」页显示运行环境、设备信息和诊断。诊断等待当前系统界面的回应，未回应时请检查作用域和全面屏手势。升级模块后可点「功能」页右上角的环形箭头，确认并授予 Root 权限后只重启系统界面。平时修改配置无需重启。旧版进程无法回应新版诊断。

「关于」页展示版本和开源致谢。可左右滑动或点击底部导航，在「功能」「设置」「关于」之间切换。遇到系统界面异常时，在 LSPosed 中停用 FlyKit 并重启。系统更新可能改变内部接口。

## 工程结构

- [COUI 界面](app/src/main/java/io/github/aiexile/flykit/ui) 包含三页导航和停用名单弹窗。轮盘快捷项编辑页和触发范围预览使用 Miuix 展开转场，支持跟手返回，退出时收回到原入口。
- [配置与手势](app/src/main/java/io/github/aiexile/flykit) 中的 SettingsActivity 负责应用枚举和配置写入。ConfigProvider 仅允许系统界面读取配置、更新快捷项列表及回复诊断。EdgeModule、CornerInput、Swipe 和 GesturePolicy 负责手势处理，StripView 与轮盘预览共用 Swipe.Arc 坐标。MoreMenu 显示悬浮菜单，SidebarTool 调用系统工具，Zoom 调用系统小窗。
- [Xposed 入口和作用域](app/src/main/resources/META-INF/xposed) 使用 API 101。模块查询桌面应用和系统工具，运行时从智能侧边栏读取图标，无需网络权限。依赖与资源来源见 [THIRD_PARTY.md](THIRD_PARTY.md)。

## 构建与验证

使用 JDK 21、Android SDK Platform 37.2 和 Build Tools 37.0.0。设置 ANDROID_HOME 后在工程根目录运行以下 PowerShell 命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
$src = 'app/src/main/java/io/github/aiexile/flykit'
javac --release 17 -encoding UTF-8 -d build/checks "$src/Swipe.java" "$src/IconCrop.java" checks/SwipeCheck.java
java -cp build/checks io.github.aiexile.flykit.SwipeCheck
python checks/check_apk.py app/build/outputs/apk/debug/app-debug.apk '<目标固件的 SystemUI.apk 路径>'
```

本地调试签名 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。静态检查只验证清单、类名和固件引用。真机脚本 `python checks/device_swipes.py <设备序列号>` 会打开设置页并执行 10 次滑动，只适用于已解锁、1216 × 2640、560 dpi 的 PLZ110。先启用双侧手势并配置至少一个快捷应用，运行期间保持手机空闲。

验证预测性返回时，冷启动后打开「轮盘快捷项」或「查看触发范围」，从左右边缘缓慢向内滑动。页面应随滑动距离缩小，拖回边缘松手后恢复全屏，确认返回后收回原入口。ColorOS 17 上，SettingsActivity 在窗口挂载后重新设置一次原有窗口参数，以恢复连续的系统返回进度。直接向 Compose 注入进度的测试无法验证这一步。
