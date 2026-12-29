package io.github.aiexile.flykit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiContentColor
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.TopAppBarButton

@Composable
internal fun BarTitle(title: String) {
    BasicText(title, Modifier.semantics { heading() },
        style = LocalCouiTextStyle.current.copy(color = LocalCouiContentColor.current),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SettingRow(
    title: String,
    summary: String,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    first: Boolean = false,
    last: Boolean = false,
    enabled: Boolean = true,
    destination: DetailPage? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = CouiTheme.colorScheme
    val titleColor = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.70f)
    val iconColor = if (enabled) colors.accentOnSurface else colors.onSurfaceVariant.copy(alpha = 0.60f)
    val verticalPadding = (if (first || last) 12 else 10).dp
    val interaction = remember { MutableInteractionSource() }
    val clickModifier = if (onClick != null && enabled) {
        Modifier.couiButtonFeedback(CouiTheme.isDark, interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    val lineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    val source = if (destination == null) Modifier else Modifier.detailSource(destination, first, last)
    Row(
        modifier = source.fillMaxWidth()
            .defaultMinSize(minHeight = CouiPageDefaults.rowMinHeight + (if (first || last) 2 else 0).dp)
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(iconColor))
            Spacer(Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(title, style = rememberCouiTextStyle(CouiTextKind.ItemTitle)
                .copy(color = titleColor, lineHeightStyle = lineHeight))
            if (summary.isNotBlank()) {
                BasicText(summary, style = rememberCouiTextStyle(CouiTextKind.ItemSummary)
                    .copy(color = colors.onSurfaceVariant, lineHeightStyle = lineHeight))
            }
        }
        trailing()
    }
}

@Composable
internal fun FeatureSwitch(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: ((Boolean) -> Unit)?,
    icon: ImageVector? = null,
    first: Boolean = false,
    last: Boolean = false,
    destination: DetailPage? = null,
) {
    SettingRow(title, summary, icon = icon, first = first, last = last, destination = destination, trailing = {
        Box(Modifier.padding(start = 12.dp).defaultMinSize(minHeight = 48.dp), contentAlignment = Alignment.Center) {
            Switch(checked = checked, enabled = onChange != null, onCheckedChange = onChange,
                modifier = Modifier.semantics { contentDescription = title })
        }
    })
}

@Composable
internal fun FeatureLink(
    title: String,
    summary: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    first: Boolean = false,
    last: Boolean = false,
    destination: DetailPage? = null,
    onClick: () -> Unit,
) {
    SettingRow(title, summary, onClick = onClick, icon = icon, enabled = enabled, first = first, last = last,
        destination = destination) {
        if (enabled) Image(com.itos.coui.icons.CouiIcons.Outlined.Next, null, Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(CouiTheme.colorScheme.onSurfaceVariant))
    }
}

@Composable
internal fun ChoiceRow(
    title: String,
    summary: String,
    current: String,
    options: List<Pair<String, String>>,
    icon: ImageVector,
    onSelect: (String) -> Unit,
    first: Boolean = false,
    last: Boolean = false,
    enabled: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    FeatureLink(title, summary, icon = icon, first = first, last = last, enabled = enabled) { open = true }
    if (open && enabled) {
        val backdrop = rememberCouiWindowBackdrop()
        val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
            CouiDialogDefaults.material(CouiTheme.isDark)
        } else null
        SingleChoiceDialog(
            visible = true,
            title = title,
            items = options.map { (key, label) -> CouiSingleChoiceItem(key, label) },
            selectedValue = current,
            onItemSelected = { value ->
                onSelect(value)
                open = false
            },
            onDismissRequest = { open = false },
            actionRows = emptyList(),
            backdrop = backdrop,
            material = material,
        )
    }
}

@Composable
internal fun BarActionButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val tint = CouiTheme.colorScheme.onSurface
    TopAppBarButton(onClick = onClick) {
        Image(icon, description, Modifier.size(22.dp), colorFilter = ColorFilter.tint(tint))
    }
}

@Composable
internal fun CouiAlertDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: () -> Unit,
) {
    val backdrop = rememberCouiWindowBackdrop()
    val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
        CouiDialogDefaults.material(CouiTheme.isDark)
    } else null
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = title,
        message = message,
        confirmAction = CouiDialogAction(
            text = confirmText,
            onClick = onConfirm,
            style = CouiDialogActionStyle.Primary,
        ),
        dismissAction = dismissText?.let { CouiDialogAction(text = it, onClick = onDismiss) },
        material = material,
        backdrop = backdrop,
    )
}
