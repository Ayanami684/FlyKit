package io.github.aiexile.flykit.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.github.aiexile.flykit.ApkDownloads
import io.github.aiexile.flykit.BuildConfig
import io.github.aiexile.flykit.DownloadState
import io.github.aiexile.flykit.GitHubUpdates
import io.github.aiexile.flykit.R
import io.github.aiexile.flykit.UpdateApk
import io.github.aiexile.flykit.UpdateResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun UpdatePage(updates: UpdateSession, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val handler = LocalUriHandler.current
    val colors = CouiTheme.colorScheme
    val tag = updates.tag
    val available = updates.available
    val apk = updates.release?.apk?.takeIf { it.tag == available }
    val skipLabel = if (updates.skipped) "恢复提醒" else "跳过此版本"
    val skip: () -> Unit = {
        if (available != null) {
            if (updates.skipped) {
                updates.unskip(available)
            } else {
                updates.skip(available)
                Toast.makeText(context, "已跳过此版本", Toast.LENGTH_SHORT).show()
                back()
            }
        }
    }
    LaunchedEffect(updates) {
        if (available == null && !updates.busy) updates.refresh()
    }
    val status = when (val update = updates.result) {
        null -> "正在检测更新…"
        is UpdateResult.Available -> if (updates.skipped) "已跳过 ${update.tag}" else "发现新版本 ${update.tag}"
        is UpdateResult.Current -> "已是最新版本"
        UpdateResult.NoTags -> "暂无正式版本标签"
        UpdateResult.Inaccessible -> "无法公开访问仓库"
        UpdateResult.RateLimited -> "GitHub 限制了请求，请稍后重试"
        UpdateResult.Failed -> "检测失败，请检查网络"
    }
    ModuleRoutePage(
        title = "版本更新",
        navigationIcon = { BarActionButton(CouiIcons.Outlined.Back, "返回", back) },
        actions = {
            if (!updates.busy) {
                BarActionButton(ImageVector.vectorResource(R.drawable.ic_scope_restart), "重新检测") {
                    scope.launch { updates.refresh() }
                }
            }
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center) {
                if (apk != null) DownloadActions(apk, skipLabel, skip)
                else UpdateActions(
                    label = if (updates.busy) "正在检测…" else "重新检测",
                    secondary = skipLabel.takeIf { available != null },
                    onSecondary = skip,
                    enabled = !updates.busy,
                ) {
                    scope.launch { updates.refresh() }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AboutIcon(64.dp)
            Text(text = status, kind = CouiTextKind.SheetTitle, textAlign = TextAlign.Center)
            Text(text = "当前版本  FlyKit ${BuildConfig.VERSION_NAME}", kind = CouiTextKind.ItemSummary,
                color = colors.onSurfaceVariant)
            val hint = updates.message ?: when {
                updates.busy && tag != null -> "正在获取发布信息…"
                available != null && apk == null -> "此版本暂无可下载的 APK"
                else -> null
            }
            if (hint != null) Text(text = hint, kind = CouiTextKind.ItemSummary,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        val notes = updates.release?.notes.orEmpty()
        if (available != null) {
            Group(title = "更新日志 · $available") {
                Notes(notes.ifBlank { if (updates.busy) "正在加载…" else "暂无更新日志" })
            }
        }
        val latest = updates.result is UpdateResult.Current
        val local = if (BuildConfig.VERSION_NAME == stringResource(R.string.changelog_version)) {
            stringResource(R.string.changelog)
        } else ""
        val currentNotes = if (latest && notes.isNotBlank()) notes else local
        if (currentNotes.isNotBlank()) {
            var expanded by rememberSaveable(latest) { mutableStateOf(latest) }
            Group {
                SettingRow("当前版本日志 · ${BuildConfig.VERSION_NAME}", "", first = true, last = !expanded,
                    onClick = { expanded = !expanded }) {
                    Image(CouiIcons.Outlined.Next, if (expanded) "收起" else "展开",
                        Modifier.size(20.dp).rotate(if (expanded) -90f else 90f),
                        colorFilter = ColorFilter.tint(colors.onSurfaceVariant))
                }
                if (expanded) {
                    Divider()
                    Notes(currentNotes)
                }
            }
        }
        Group {
            FeatureLink(if (tag == null) "查看 GitHub 标签" else "查看 GitHub 发布页",
                if (updates.result == UpdateResult.Inaccessible) "私有仓库需登录有权限的账号" else "",
                first = true, last = true) {
                try {
                    handler.openUri(if (tag != null) GitHubUpdates.releaseUrl(tag) else GitHubUpdates.TAGS_URL)
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, "无法打开链接，请检查浏览器", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun Notes(notes: String) {
    SelectionContainer {
        Text(text = notes, kind = CouiTextKind.ItemSummary, color = CouiTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().padding(16.dp))
    }
}

@Composable
private fun DownloadActions(apk: UpdateApk, skipLabel: String, onSkip: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(apk) { mutableStateOf<DownloadState?>(null) }
    var cancelling by remember(apk) { mutableStateOf(false) }
    var refresh by remember(apk) { mutableIntStateOf(0) }
    LaunchedEffect(apk, lifecycle, refresh, cancelling) {
        if (cancelling) {
            // Keep the last frame for fast cancellations. Only show feedback for a slow close.
            delay(350)
            if (cancelling) state = DownloadState.Cancelling
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val next = try {
                    ApkDownloads.status(context, apk)
                } catch (_: Exception) {
                    ensureActive()
                    DownloadState.Failed
                }
                if (cancelling) return@repeatOnLifecycle
                state = next
                val active = next is DownloadState.Running || next == DownloadState.Cancelling
                if (active) delay(500)
            } while (active)
        }
    }
    val current = state
    val label = when (current) {
        null -> "正在读取…"
        DownloadState.Ready -> "下载更新 · ${Formatter.formatShortFileSize(context, apk.size)}"
        DownloadState.Cancelling -> "正在取消下载…"
        is DownloadState.Running -> if (current.waiting) "等待下载 · 暂停" else "下载中 ${current.percent}% · 暂停"
        is DownloadState.Paused -> "继续下载 · ${current.percent}%"
        is DownloadState.Saved -> "立即安装"
        DownloadState.Failed -> "下载失败，点击重试"
    }
    val canCancel = current is DownloadState.Running || current is DownloadState.Paused
    UpdateActions(
        label = label,
        secondary = when (current) {
            null, DownloadState.Ready, DownloadState.Failed -> skipLabel
            is DownloadState.Running, is DownloadState.Paused, DownloadState.Cancelling -> "取消下载"
            is DownloadState.Saved -> null
        },
        onSecondary = {
            if (cancelling) return@UpdateActions
            if (canCancel) {
                cancelling = true
                scope.launch {
                    try {
                        ApkDownloads.cancel(context.applicationContext, apk)
                        state = DownloadState.Ready
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(context, "无法取消下载，请重试", Toast.LENGTH_SHORT).show()
                    } finally {
                        cancelling = false
                        refresh++
                    }
                }
            } else onSkip()
        },
        enabled = !cancelling && current != null && current != DownloadState.Cancelling,
        percent = (current as? DownloadState.Running)?.percent,
    ) {
        try {
            when (current) {
                is DownloadState.Saved -> {
                    if (!context.packageManager.canRequestPackageInstalls()) {
                        Toast.makeText(context, "请允许安装应用，返回后再点「立即安装」", Toast.LENGTH_LONG).show()
                    }
                    ApkDownloads.install(context, current.uri)
                }
                is DownloadState.Running -> ApkDownloads.pause(context, apk)
                DownloadState.Ready, DownloadState.Failed, is DownloadState.Paused -> {
                    ApkDownloads.start(context, apk)
                    state = DownloadState.Running((current as? DownloadState.Paused)?.percent ?: 0, waiting = true)
                }
                else -> return@UpdateActions
            }
            refresh++
        } catch (_: RuntimeException) {
            Toast.makeText(context, if (current is DownloadState.Saved) "无法打开安装器，请在下载目录中打开 APK"
                else if (current is DownloadState.Running) "无法暂停下载，请重试"
                else "无法启动下载，请稍后重试", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun UpdateActions(
    label: String, secondary: String?, onSecondary: () -> Unit, enabled: Boolean, percent: Int? = null,
    onClick: () -> Unit,
) {
    if (secondary == null) {
        UpdateButton(label, enabled, percent = percent, onClick = onClick)
    } else {
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            UpdateButton(secondary, enabled, Modifier.weight(1f), secondary = true, onClick = onSecondary)
            UpdateButton(label, enabled, Modifier.weight(1.65f), percent = percent, onClick = onClick)
        }
    }
}

@Composable
private fun UpdateButton(label: String, enabled: Boolean, modifier: Modifier = Modifier,
    percent: Int? = null, secondary: Boolean = false, onClick: () -> Unit) {
    val colors = CouiTheme.colorScheme
    Box(modifier.widthIn(max = 360.dp).fillMaxWidth().shadow(6.dp, CouiCapsuleShape)
        .clip(CouiCapsuleShape).background(if (secondary) colors.surface else colors.accent)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp),
        contentAlignment = Alignment.Center) {
        if (percent != null) {
            Box(Modifier.matchParentSize()) {
                Spacer(Modifier.fillMaxWidth(percent / 100f).background(colors.onAccent.copy(alpha = .18f))
                    .heightIn(min = 52.dp))
            }
        }
        Text(text = label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            kind = CouiTextKind.ItemTitle, color = if (secondary) colors.accentOnSurface else colors.onAccent,
            textAlign = TextAlign.Center)
    }
}
