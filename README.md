# FlyKit

FlyKit 是适配一加 15T（PLZ110，ColorOS 17 / Android 17）的侧滑小窗模块。通过 LSPosed 在系统界面识别下角手势，调用 ColorOS 原生小窗。应用包名为 `io.github.aiexile.flykit`。

## 启用

1. 使用全面屏手势导航。若安装了旧版「侧滑小窗」，请先在 LSPosed 中停用旧模块，避免两者同时接管手势。FlyKit 使用独立包名，需重新选择快捷应用。
2. 在支持现代 libxposed API 101 的 LSPosed 中启用 FlyKit，作用域只勾选「系统界面」`com.android.systemui`，重启系统界面或手机。
3. 在「功能」页打开「启用侧滑小窗」，按顺序选择 1 至 6 个应用并保存。可在「停用名单」中指定暂停手势的应用。游戏模式和游戏应用中自动停用。
4. 在「设置」页选择左下角、右下角或双侧，可开启横屏停用、查看触发范围。开关和触发角立即生效，应用列表在弹窗中点「保存」生效。
5. 从启用的下角向内斜滑 50 dp，滑到图标松手或松手后点选。轻触空白处取消，点「更多」返回 FlyKit。原生小窗是否可用取决于系统和应用，当前仅支持主用户。

「关于」页展示版本和开源致谢。遇到系统界面异常时，在 LSPosed 中停用 FlyKit 并重启。系统更新可能改变内部接口。

## 工程结构

- [COUI 界面](app/src/main/java/io/github/aiexile/flykit/ui) 沿用 Iris-Core 的三页导航、主题、图标、分组设置和应用选择弹窗。
- [配置与手势](app/src/main/java/io/github/aiexile/flykit) 中的 SettingsActivity 负责应用枚举和配置写入，ConfigProvider 仅向系统界面提供只读配置。EdgeModule、CornerInput、Swipe 和 GesturePolicy 负责手势处理，StripView 绘制扇形菜单，Zoom 调用系统小窗。
- [Xposed 入口和作用域](app/src/main/resources/META-INF/xposed) 使用 API 101。模块只查询桌面应用，无需网络权限。依赖与资源来源见 [THIRD_PARTY.md](THIRD_PARTY.md)。

## 构建与验证

使用 JDK 21、Android SDK Platform 37.1 和 Build Tools 37.0.0。设置 ANDROID_HOME 后在工程根目录运行以下 PowerShell 命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
$src = 'app/src/main/java/io/github/aiexile/flykit'
javac --release 17 -encoding UTF-8 -d build/checks "$src/Swipe.java" "$src/IconCrop.java" checks/SwipeCheck.java
java -cp build/checks io.github.aiexile.flykit.SwipeCheck
python checks/check_apk.py app/build/outputs/apk/debug/app-debug.apk '<目标固件的 SystemUI.apk 路径>'
```

本地调试签名 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。静态检查只验证清单、类名和固件引用。真机脚本 `python checks/device_swipes.py <设备序列号>` 会打开设置页并执行 10 次滑动，只适用于已解锁、1216 × 2640、560 dpi 的 PLZ110。先启用双侧手势并配置至少一个快捷应用，运行期间保持手机空闲。
