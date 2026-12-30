package com.cctomato.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp

/**
 * TV 焦点导航统一控件封装。
 *
 * 所有可交互控件（按钮 / 图标按钮 / Chip / 菜单项 / 卡片 / 开关 / 滑块）都经过这里
 * 附加 [focusRing]，保证遥控器移动焦点时每个控件都有清晰的焦点反馈；
 * 手机触屏模式下 LocalTvFocus 为 false，focusRing 不产生任何视觉效果。
 */

/** 读取 LocalTvFocus 并附加焦点环（形状/颜色可指定） */
@Composable
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(12.dp),
    color: Color = MaterialTheme.colorScheme.primary
): Modifier {
    val enabled = LocalTvFocus.current
    return this.focusRing(shape, enabled, color)
}

/** 菜单项/列表行专用：聚焦时叠加背景高亮（TV 上更醒目） */
@Composable
fun Modifier.tvRowFocus(
    shape: Shape = RoundedCornerShape(12.dp),
    color: Color = MaterialTheme.colorScheme.primary
): Modifier {
    val enabled = LocalTvFocus.current
    var focused by remember { mutableStateOf(false) }
    val base = this
        .onFocusChanged { focused = it.hasFocus }
        .focusRing(shape, enabled, color)
    return if (enabled && focused) base.background(color.copy(alpha = 0.14f), shape) else base
}

@Composable
fun TvIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        content = content
    )
}

@Composable
fun TvButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(24.dp),
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    border: BorderStroke? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        shape = shape,
        colors = colors,
        contentPadding = contentPadding,
        border = border,
        content = content
    )
}

@Composable
fun TvOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(24.dp),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun TvTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(12.dp),
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        shape = shape,
        content = content
    )
}

@Composable
fun TvFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        shape = shape
    )
}

@Composable
fun TvDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = modifier.tvRowFocus(RoundedCornerShape(10.dp)),
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon
    )
}

@Composable
fun TvCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    colors: CardColors = CardDefaults.cardColors(),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier.tvFocusRing(shape),
        enabled = enabled,
        shape = shape,
        colors = colors,
        content = content
    )
}

/** 整行可聚焦的开关：TV 上整行获得焦点环、确认键切换；内部 Switch 不再单独占焦点 */
@Composable
fun TvSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.tvFocusRing(CircleShape),
        enabled = enabled
    )
}

/** 支持遥控器左右键调整的滑块（Material3 1.3.1 的 Slider 本身不处理 D-Pad 左右键） */
@Composable
fun TvSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    step: Float = 0.01f
) {
    val tv = LocalTvFocus.current
    val shape = RoundedCornerShape(12.dp)
    val keyModifier = if (tv && enabled) {
        Modifier.onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val delta = when (event.key) {
                Key.DirectionLeft -> -step
                Key.DirectionRight -> step
                else -> 0f
            }
            if (delta == 0f) return@onKeyEvent false
            val next = (value + delta).coerceIn(valueRange.start, valueRange.endInclusive)
            if (next != value) {
                onValueChange(next)
                onValueChangeFinished?.invoke()
            }
            true
        }
    } else {
        Modifier
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .focusRing(shape, tv, MaterialTheme.colorScheme.primary)
            .then(keyModifier),
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished
    )
}
