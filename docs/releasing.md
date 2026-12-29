# 发布 FlyKit

先在 `app/build.gradle.kts` 里更新 `versionName` 并递增 `versionCode`，提交要发布的代码。APK 的版本信息取自这次提交。标签名用于 Release 标题和 APK 文件名。

在 PowerShell 中给这次提交打一个带注释的标签。把示例版本号和更新内容换成本次发布的信息。

```powershell
@'
## 本次更新

- 优化轮盘的触发范围
- 修复横屏时的手势冲突
'@ | git tag -a v0.7.10 --cleanup=whitespace -F -
git push origin refs/tags/v0.7.10
```

推送任意新标签都会触发 [FlyKit APK](https://github.com/Ayanami684/FlyKit/actions/workflows/release.yml)。构建、签名和证书校验通过后，工作流会在 [GitHub Releases](https://github.com/Ayanami684/FlyKit/releases) 发布签名 APK。标签注释会保留 Markdown 格式。轻量标签或空注释会使用对应的提交说明。更新日志只写入 Release，`main` 不产生额外提交。

只想检查构建和签名时，在 Actions 中选择 **FlyKit APK → Run workflow → main**。手动运行不会创建标签或 Release。

首次从调试版换到正式版时，两者签名不同，请先卸载调试版。卸载会清除应用数据，建议提前记下设置。之后使用同一发布密钥签名的版本可以覆盖升级。
