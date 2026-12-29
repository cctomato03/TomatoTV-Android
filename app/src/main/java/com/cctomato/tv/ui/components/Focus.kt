package com.cctomato.tv.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 焦点高亮边框（对齐鸿蒙页面的 focused 边框/缩放效果）。
 * 仅在 tvMode（强制大屏布局或智慧屏）下生效，普通触屏不显示。
 */
fun Modifier.focusRing(
    shape: Shape,
    enabled: Boolean,
    color: Color
): Modifier = composed {
    if (!enabled) return@composed this
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, color, shape) else Modifier)
}

/**
 * 让某个可聚焦组件在进入页面时获得默认焦点（对齐鸿蒙 defaultFocus）。
 * 仅在 [enabled] 为 true 时请求焦点，避免触屏页面弹出焦点框。
 */
@Composable
fun Modifier.defaultFocus(enabled: Boolean, requester: FocusRequester): Modifier {
    LaunchedEffect(enabled) {
        if (enabled) {
            runCatching { requester.requestFocus() }
        }
    }
    return this.focusRequester(requester).focusable()
}
