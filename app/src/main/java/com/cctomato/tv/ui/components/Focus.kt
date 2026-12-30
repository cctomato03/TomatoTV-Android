package com.cctomato.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/**
 * 当前是否处于遥控器/键盘焦点导航模式。
 *
 * 由 AppShell 统一计算（TV 设备 / 强制大屏布局 / 键盘输入模式），通过 CompositionLocal
 * 下发到所有页面和通用组件；手机触屏模式下为 false，不显示焦点框、不改变原有交互。
 */
val LocalTvFocus = compositionLocalOf { false }

/**
 * 焦点高亮边框（对齐鸿蒙页面的 focused 边框/缩放效果）。
 * 仅在 [enabled]（tvMode / LocalTvFocus）下生效，普通触屏不显示。
 *
 * 聚焦时：3dp 主题色边框 + 轻微放大（1.03）+ 半透明高亮，保证 TV 远距离也能看清焦点位置。
 */
fun Modifier.focusRing(
    shape: Shape,
    enabled: Boolean,
    color: Color
): Modifier = composed {
    if (!enabled) return@composed this
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, label = "focusScale")
    this
        // 用 hasFocus 而非 isFocused：focusRing 可能包在控件外层（焦点目标在子节点），
        // 也直接挂在 clickable 同一链上（焦点目标就是自身），hasFocus 两种情况都成立。
        .onFocusChanged { focused = it.hasFocus }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (focused) {
                Modifier
                    .border(3.dp, color, shape)
                    .then(Modifier)
            } else {
                Modifier
            }
        )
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

/** 显式可聚焦节点（用于视频/图片根节点、文本滚动区等自定义焦点目标） */
fun Modifier.tvFocusable(requester: FocusRequester? = null): Modifier {
    val base = if (requester != null) this.focusRequester(requester) else this
    return base.focusable()
}

/**
 * 页面级焦点守护：
 * - 页面根节点使用 [focusGroup]，D-Pad 可在页面内容与侧栏/导航之间按组进出；
 * - 当页面处于 RESUMED、无弹层打开、且内容发生变化（如列表从空变为有数据）时，
 *   若整页子树当前没有焦点，则按顺序尝试聚焦 [requesters] 中的第一个可用节点。
 *
 * 关键点：不以「当前是否有焦点」作为 LaunchedEffect 的 key，避免用户在侧栏导航时被内容区抢回焦点；
 * 只在页面恢复/数据到达/弹层关闭时做一次兜底。这样从视频页返回、IPTV 异步加载完成等场景下
 * 遥控器永远不会停在“没有焦点”的状态。
 */
@Composable
fun Modifier.tvFocusGuard(
    enabled: Boolean,
    overlayOpen: Boolean = false,
    contentKey: Any? = Unit,
    vararg requesters: FocusRequester
): Modifier {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val resumed = lifecycleState == Lifecycle.State.RESUMED

    LaunchedEffect(enabled, overlayOpen, contentKey, resumed) {
        if (!enabled || overlayOpen || !resumed) return@LaunchedEffect
        // 等待一帧，确保刚进入组合的列表项/按钮已完成挂载
        withFrameNanos { }
        if (!hasFocus) {
            for (requester in requesters) {
                val ok = runCatching { requester.requestFocus(); true }.getOrDefault(false)
                if (!ok) continue
                withFrameNanos { }
                if (hasFocus) break
            }
        }
    }

    return this
        .onFocusChanged { hasFocus = it.hasFocus }
}

/** 整页根容器：占满并带焦点守护，供各页面复用 */
@Composable
fun Modifier.pageRoot(
    enabled: Boolean,
    overlayOpen: Boolean = false,
    contentKey: Any? = Unit,
    vararg requesters: FocusRequester
): Modifier = this
    .fillMaxSize()
    .focusGroup()
    .tvFocusGuard(enabled, overlayOpen, contentKey, *requesters)
