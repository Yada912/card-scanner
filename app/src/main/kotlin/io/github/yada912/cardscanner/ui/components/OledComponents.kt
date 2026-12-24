package io.github.yada912.cardscanner.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.sp
import io.github.yada912.cardscanner.model.codec.QrCodeEncoder
import io.github.yada912.cardscanner.ui.icons.SfIcon
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig

@Composable
fun OledCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    backgroundColor: Color? = null,
    contentPadding: PaddingValues? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    val pad = contentPadding ?: PaddingValues(metrics.containerPadding)

    val cardMod = modifier
        .clip(shape)
        .background(backgroundColor ?: palette.surface)
        .border(metrics.outlineWidth, borderColor ?: palette.outline, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(pad)

    Column(modifier = cardMod, content = content)
}

@Composable
fun OledSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val palette = LocalOledPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = palette.textSecondary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}

@Composable
fun OledTopHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val config = LocalUiConfig.current
    val centered = config.navigation.headerAlignment == "center"

    Column(modifier = Modifier.fillMaxWidth().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.containerPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                OledIconButton(
                    iconKey = "action_back",
                    fallbackSymbol = "chevron.left",
                    contentDescription = "Back",
                    onClick = onBack,
                )
                Spacer(Modifier.width(10.dp))
            } else if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = if (centered && onBack == null) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    textAlign = if (centered && onBack == null) TextAlign.Center else TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        textAlign = if (centered && onBack == null) TextAlign.Center else TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing,
                )
            }
        }
        OledDivider()
    }
}

@Composable
fun OledIconButton(
    iconKey: String,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fallbackSymbol: String = "gearshape",
    tint: Color? = null,
    borderColor: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val shape = RoundedCornerShape((metrics.cornerRadius * 0.75f).coerceAtLeast(4.dp))
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.surface)
            .border(metrics.outlineWidth, borderColor ?: palette.outline, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(
            iconKey = iconKey,
            fallbackSymbol = fallbackSymbol,
            contentDescription = contentDescription,
            tint = tint ?: palette.textPrimary,
            size = 18.dp,
        )
    }
}

@Composable
fun OledPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconKey: String? = null,
    fallbackSymbol: String = "play.circle",
    accentOverride: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val bg = accentOverride ?: palette.accent
    val fg = if (accentOverride != null) Color.White else palette.onAccent
    val shape = RoundedCornerShape(metrics.cornerRadius)

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = metrics.buttonHeight),
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = palette.surfaceElevated,
            disabledContentColor = palette.textSecondary,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (iconKey != null) {
            SfIcon(
                iconKey = iconKey,
                fallbackSymbol = fallbackSymbol,
                contentDescription = null,
                tint = if (enabled) fg else palette.textSecondary,
                size = 17.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OledOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconKey: String? = null,
    fallbackSymbol: String = "chevron.right",
    tint: Color? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val resolvedTint = if (enabled) (tint ?: palette.textPrimary) else palette.textSecondary
    val resolvedBorder = if (enabled) (borderColor ?: palette.outline) else palette.outline.copy(alpha = 0.5f)
    val shape = RoundedCornerShape(metrics.cornerRadius)

    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = metrics.buttonHeight),
        shape = shape,
        border = BorderStroke(metrics.outlineWidth, resolvedBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = containerColor ?: palette.surface,
            contentColor = resolvedTint,
            disabledContainerColor = palette.background,
            disabledContentColor = palette.textSecondary,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    ) {
        if (iconKey != null) {
            SfIcon(
                iconKey = iconKey,
                fallbackSymbol = fallbackSymbol,
                contentDescription = null,
                tint = resolvedTint,
                size = 16.dp,
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OledDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconKey: String? = "action_erase",
    fallbackSymbol: String = "trash",
) {
    val palette = LocalOledPalette.current
    OledOutlinedButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        iconKey = iconKey,
        fallbackSymbol = fallbackSymbol,
        tint = palette.error,
        borderColor = palette.error.copy(alpha = 0.7f),
        containerColor = palette.error.copy(alpha = 0.10f),
    )
}

@Composable
fun OledPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconKey: String? = null,
    fallbackSymbol: String = "folder",
    semanticColor: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val activeColor = semanticColor ?: palette.accent
    val shape = RoundedCornerShape(999.dp)
    val bg = if (selected) activeColor.copy(alpha = 0.12f) else palette.surface
    val border = if (selected) activeColor else palette.outline
    val fg = if (selected) activeColor else palette.textSecondary

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(metrics.outlineWidth, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (iconKey != null) {
            SfIcon(
                iconKey = iconKey,
                fallbackSymbol = fallbackSymbol,
                contentDescription = null,
                tint = fg,
                size = 14.dp,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OledStatusBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val metrics = LocalOledMetrics.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.12f))
            .border(metrics.outlineWidth, color.copy(alpha = 0.6f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = metrics.monoTextStyle.copy(
                fontSize = MaterialTheme.typography.labelSmall.fontSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun OledSegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val outerShape = RoundedCornerShape(metrics.cornerRadius)
    val innerShape = RoundedCornerShape((metrics.cornerRadius - 3.dp).coerceAtLeast(4.dp))

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(palette.surface)
            .border(metrics.outlineWidth, palette.outline, outerShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(innerShape)
                    .background(if (selected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                    .then(
                        if (selected) {
                            Modifier.border(metrics.outlineWidth, palette.accent, innerShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) palette.accent else palette.textSecondary,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun OledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    monospace: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    readOnly: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val textStyle = if (monospace) {
        metrics.monoTextStyle.copy(color = palette.textPrimary)
    } else {
        MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary)
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        placeholder = if (placeholder.isNotEmpty()) {
            { Text(placeholder, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary) }
        } else {
            null
        },
        textStyle = textStyle,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        readOnly = readOnly,
        keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(metrics.cornerRadius),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color(0xFF0A0A0A),
            unfocusedContainerColor = Color(0xFF0A0A0A),
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = palette.outline,
            focusedLabelColor = palette.accent,
            unfocusedLabelColor = palette.textSecondary,
            cursorColor = palette.accent,
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary,
        ),
    )
}

@Composable
fun OledSwitchRow(
    title: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalOledPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) palette.textPrimary else palette.textSecondary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                checkedBorderColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surfaceElevated,
                uncheckedBorderColor = palette.outline,
            ),
        )
    }
}

@Composable
fun OledKeyValueRow(
    key: String,
    value: String,
    modifier: Modifier = Modifier,
    monospaceValue: Boolean = true,
    valueColor: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = if (monospaceValue) metrics.monoTextStyle else MaterialTheme.typography.bodyMedium,
            color = valueColor ?: palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
fun OledMonospaceBox(
    text: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 220.dp,
    borderColor: Color? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val shape = RoundedCornerShape((metrics.cornerRadius * 0.75f).coerceAtLeast(4.dp))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .clip(shape)
            .background(Color(0xFF060606))
            .border(metrics.outlineWidth, borderColor ?: palette.outline, shape)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Text(
            text = text,
            style = metrics.monoTextStyle,
            color = palette.textPrimary,
        )
    }
}

@Composable
fun OledDivider(modifier: Modifier = Modifier) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    HorizontalDivider(
        modifier = modifier,
        thickness = metrics.outlineWidth,
        color = palette.outline,
    )
}

@Composable
fun OledModalDialog(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        OledCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            backgroundColor = palette.surface,
            borderColor = palette.outline,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
                Spacer(Modifier.width(8.dp))
                OledIconButton(
                    iconKey = "status_error",
                    fallbackSymbol = "xmark.circle",
                    contentDescription = "Close",
                    onClick = onDismiss,
                )
            }
            Spacer(Modifier.height(10.dp))
            OledDivider()
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(metrics.itemSpacing),
                content = content,
            )
        }
    }
}

@Composable
fun OledQrCodeBox(
    content: String,
    modifier: Modifier = Modifier,
    size: Dp = 210.dp,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val matrix = androidx.compose.runtime.remember(content) { QrCodeEncoder.encode(content) }
    val shape = RoundedCornerShape(metrics.cornerRadius)
    if (matrix == null) {
        OledCard(modifier = modifier) {
            Text(
                text = "Payload too large for offline QR (${content.length} bytes, max ~367).",
                style = MaterialTheme.typography.bodySmall,
                color = palette.warning,
            )
        }
        return
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color.White)
            .border(metrics.outlineWidth, palette.outline, shape)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size - 20.dp)) {
            val moduleSize = this.size.minDimension / matrix.size.toFloat()
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(x * moduleSize, y * moduleSize),
                            size = Size(moduleSize + 0.35f, moduleSize + 0.35f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OledBottomNavBar(
    selectedTab: String,
    onSelectTab: (String) -> Unit,
) {
    val config = LocalUiConfig.current
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val visibleTabs = config.navigation.order.filter {
        it in config.navigation.order && it !in config.navigation.hiddenTabs
    }.ifEmpty { listOf("system") }
    val dense6 = visibleTabs.size >= 6
    val showLabels = config.navigation.showLabels &&
        !(dense6 && config.navigation.compactNavAutoHideLabels && config.typography.textScale > 1.15f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background),
    ) {
        HorizontalDivider(thickness = metrics.outlineWidth, color = palette.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (dense6) 4.dp else 6.dp, vertical = if (showLabels) 6.dp else 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            visibleTabs.forEach { tabId ->
                val selected = tabId == selectedTab
                val tint = if (selected) palette.accent else palette.textSecondary
                val (label, iconKey, fallback) = when (tabId) {
                    "scan" -> Triple("Scan", "tab_scan", "wave.3.right.circle")
                    "emoney" -> Triple("E-Money", "tab_emoney", "banknote")
                    "write" -> Triple("Write", "tab_write", "square.and.pencil")
                    "emulate" -> Triple("Emulate", "tab_emulate", "creditcard.fill")
                    "vault" -> Triple("Vault", "tab_vault", "externaldrive.fill")
                    else -> Triple("System", "tab_system", "gearshape.fill")
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectTab(tabId) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    SfIcon(
                        iconKey = iconKey,
                        fallbackSymbol = fallback,
                        contentDescription = label,
                        tint = tint,
                        size = if (dense6) 19.dp else 20.dp,
                    )
                    if (showLabels) {
                        Text(
                            text = label,
                            style = if (dense6) {
                                MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = (-0.1).sp)
                            } else {
                                MaterialTheme.typography.labelSmall
                            },
                            color = tint,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
