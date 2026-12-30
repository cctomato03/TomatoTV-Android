package com.cctomato.tv.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Stream
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.model.PreviewKind
import com.cctomato.tv.model.SourceType
import com.cctomato.tv.ui.components.LocalTvFocus
import com.cctomato.tv.ui.components.focusRing
import com.cctomato.tv.ui.audio.AudioPlayerScreen
import com.cctomato.tv.ui.browse.BrowseScreen
import com.cctomato.tv.ui.home.HomeScreen
import com.cctomato.tv.ui.image.ImageViewerScreen
import com.cctomato.tv.ui.iptv.IptvScreen
import com.cctomato.tv.ui.preview.DocPreviewScreen
import com.cctomato.tv.ui.preview.FileInfoScreen
import com.cctomato.tv.ui.preview.TextPreviewScreen
import com.cctomato.tv.ui.settings.CacheScreen
import com.cctomato.tv.ui.settings.SettingsScreen
import com.cctomato.tv.ui.source.SourceEditScreen
import com.cctomato.tv.ui.stream.MediaStreamScreen
import com.cctomato.tv.ui.video.VideoPlayerScreen
import com.cctomato.tv.util.BusKeys
import com.cctomato.tv.util.EventBus
import com.cctomato.tv.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 四个一级 Tab：存储库 / 流媒体 / IPTV / 设置 */
private data class TabItem(val index: Int, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val TABS = listOf(
    TabItem(0, "存储库", Icons.Default.Storage),
    TabItem(1, "流媒体", Icons.Default.Stream),
    TabItem(2, "IPTV", Icons.Default.LiveTv),
    TabItem(3, "设置", Icons.Default.Settings)
)

/**
 * 应用外壳（对齐鸿蒙 Index.ets）：
 * - 窄屏：底部 NavigationBar；宽屏（>=840dp）：左侧 NavigationRail，且侧栏在普通二级页面常驻；
 * - 二级页面通过 Navigation Compose 推入；视频/音频/图片为沉浸页，隐藏导航栏；
 * - 设置变化（强制大屏布局、默认模块）通过 SettingsStore.revision 实时生效。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AppShell() {
    val container = AppContainer.get()
    val nav = rememberNavController()
    val config = LocalConfiguration.current
    val settingsRevision by container.settingsStore.revision.collectAsState()
    // 依赖 revision，设置变化后重新读取
    val settings = remember(settingsRevision) { container.settings() }
    val screenWidthDp = config.screenWidthDp
    val bp = remember(screenWidthDp, settings.forceTvLayout, settingsRevision) {
        Layout.ofWidth(screenWidthDp, settings.forceTvLayout)
    }
    val wide = Layout.isWide(bp)
    // TV 设备（uiMode=television）、强制大屏布局或键盘/遥控器输入模式都进入焦点导航模式；
    // 手机上触屏操作时 inputMode 为 Touch，保持原有触屏交互。
    val isTvDevice = remember(config.uiMode) { Layout.isTelevision(config.uiMode) }
    val inputModeManager = LocalInputModeManager.current
    val inputMode = inputModeManager.inputMode
    val tvMode = isTvDevice || settings.forceTvLayout || inputMode == InputMode.Keyboard
    LaunchedEffect(tvMode) {
        if (tvMode) runCatching { inputModeManager.requestInputMode(InputMode.Keyboard) }
    }

    // 启动默认模块
    val initialTab = when (settings.defaultTab) {
        "stream" -> 1
        "iptv" -> 2
        "settings" -> 3
        else -> 0
    }
    var currentTab by rememberSaveable { mutableIntStateOf(initialTab) }
    val startRoute = listOf(Routes.LIBRARY, Routes.STREAM, Routes.IPTV, Routes.SETTINGS)[initialTab]

    val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route
    // 沉浸式播放页（视频/音频/图片）隐藏导航栏
    val immersive = currentRoute != null && (
        currentRoute.startsWith("video") || currentRoute.startsWith("audio") || currentRoute.startsWith("imageViewer")
        )
    val primary = listOf(Routes.LIBRARY, Routes.STREAM, Routes.IPTV, Routes.SETTINGS)
    val onPrimary = primary.contains(currentRoute)

    fun selectTab(index: Int) {
        currentTab = index
        val target = primary[index]
        nav.navigate(target) {
            popUpTo(Routes.LIBRARY) { inclusive = false }
            launchSingleTop = true
            restoreState = true
        }
    }

    // 设置页切换默认模块后立即生效（对齐鸿蒙 TAB_CHANGED）
    LaunchedEffect(Unit) {
        EventBus.events.collect { key ->
            if (key == BusKeys.TAB_CHANGED) {
                val tab = container.settings().defaultTab
                selectTab(when (tab) {
                    "stream" -> 1
                    "iptv" -> 2
                    "settings" -> 3
                    else -> 0
                })
            }
        }
    }

    // 启动时清理过期缓存（LRU）
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { container.cache.pruneToLimit(container.settings().cacheLimitMb) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // 应用退出释放连接与回环代理（放到 IO 线程，避免阻塞主线程）
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                runCatching { container.shutdown() }
            }
        }
    }

    CompositionLocalProvider(LocalTvFocus provides tvMode) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!wide && !immersive && onPrimary) {
                    NavigationBar(modifier = Modifier.focusGroup()) {
                        TABS.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab.index,
                                onClick = { selectTab(tab.index) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.focusRing(
                                    RoundedCornerShape(16.dp),
                                    tvMode,
                                    MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                // 宽屏侧栏常驻（对齐鸿蒙：侧边导航进入二级页面也不隐藏），仅沉浸页隐藏
                if (wide && !immersive) {
                    NavigationRail(modifier = Modifier.fillMaxHeight().focusGroup()) {
                        TABS.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab.index,
                                onClick = { selectTab(tab.index) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.focusRing(
                                    RoundedCornerShape(16.dp),
                                    tvMode,
                                    MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
                NavHost(
                    navController = nav,
                    startDestination = startRoute,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                composable(Routes.LIBRARY) {
                    HomeScreen(
                        onOpenBrowse = { sourceId, path -> nav.navigate(Routes.browse(sourceId, path)) },
                        onEditSource = { id, type, isNew -> nav.navigate(Routes.sourceEdit(id, type, isNew)) },
                        onOpenVideo = { p -> nav.navigate(Routes.video(p.sourceId, p.path, p.name, p.size, p.streamUrl, p.hideToolbar, p.iptv, p.pickedLocal)) },
                        onOpenAudio = { p -> nav.navigate(Routes.audio(p.sourceId, p.path, p.name, p.size)) },
                        breakpoint = bp,
                        tvMode = tvMode
                    )
                }
                composable(Routes.STREAM) {
                    MediaStreamScreen(
                        onOpenVideo = { p -> nav.navigate(Routes.video(p.sourceId, p.path, p.name, p.size, p.streamUrl, p.hideToolbar, p.iptv, p.pickedLocal)) },
                        breakpoint = bp
                    )
                }
                composable(Routes.IPTV) {
                    IptvScreen(
                        onOpenVideo = { p -> nav.navigate(Routes.video(p.sourceId, p.path, p.name, p.size, p.streamUrl, p.hideToolbar, p.iptv, p.pickedLocal)) },
                        breakpoint = bp,
                        tvMode = tvMode
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onOpenCache = { nav.navigate(Routes.CACHE) },
                        breakpoint = bp
                    )
                }

                composable(
                    route = "browse?sourceId={sourceId}&path={path}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "/" }
                    )
                ) { entry ->
                    val sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: "")
                    val path = Uri.decode(entry.arguments?.getString("path") ?: "/")
                    BrowseScreen(
                        sourceId = sourceId,
                        initialPath = path,
                        onBack = { nav.popBackStack() },
                        onOpenVideo = { p -> nav.navigate(Routes.video(p.sourceId, p.path, p.name, p.size, p.streamUrl, p.hideToolbar, p.iptv, p.pickedLocal)) },
                        onOpenAudio = { p -> nav.navigate(Routes.audio(p.sourceId, p.path, p.name, p.size)) },
                        onOpenImage = { d -> nav.navigate(Routes.imageViewer(d.sourceId, d.path, d.name, d.size)) },
                        onOpenText = { d -> nav.navigate(Routes.textPreview(d.sourceId, d.path, d.name, d.size)) },
                        onOpenDoc = { d -> nav.navigate(Routes.docPreview(d.sourceId, d.path, d.name, d.kind, d.size)) },
                        onOpenInfo = { d -> nav.navigate(Routes.fileInfo(d.sourceId, d.path, d.name, d.size)) },
                        onEditSource = { id -> nav.navigate(Routes.sourceEdit(id, SourceType.LOCAL, false)) },
                        breakpoint = bp,
                        tvMode = tvMode
                    )
                }

                composable(
                    route = "sourceEdit?sourceId={sourceId}&type={type}&isNew={isNew}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("type") { type = NavType.StringType; defaultValue = "WEBDAV" },
                        navArgument("isNew") { type = NavType.BoolType; defaultValue = true }
                    )
                ) { entry ->
                    val sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: "")
                    val type = runCatching { SourceType.valueOf(entry.arguments?.getString("type") ?: "WEBDAV") }.getOrDefault(SourceType.WEBDAV)
                    val isNew = entry.arguments?.getBoolean("isNew") ?: true
                    SourceEditScreen(
                        sourceId = sourceId,
                        initialType = type,
                        isNew = isNew,
                        onBack = { nav.popBackStack() },
                        onSaved = { nav.popBackStack() },
                        breakpoint = bp
                    )
                }

                composable(
                    route = "textPreview?sourceId={sourceId}&path={path}&name={name}&size={size}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" }
                    )
                ) { entry ->
                    TextPreviewScreen(
                        sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: ""),
                        path = Uri.decode(entry.arguments?.getString("path") ?: ""),
                        name = Uri.decode(entry.arguments?.getString("name") ?: ""),
                        size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L,
                        onBack = { nav.popBackStack() }
                    )
                }

                composable(
                    route = "docPreview?sourceId={sourceId}&path={path}&name={name}&kind={kind}&size={size}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("kind") { type = NavType.StringType; defaultValue = "PDF" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" }
                    )
                ) { entry ->
                    val sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: "")
                    val path = Uri.decode(entry.arguments?.getString("path") ?: "")
                    val name = Uri.decode(entry.arguments?.getString("name") ?: "")
                    val kind = runCatching { PreviewKind.valueOf(entry.arguments?.getString("kind") ?: "PDF") }.getOrDefault(PreviewKind.PDF)
                    val size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L
                    DocPreviewScreen(
                        sourceId = sourceId, path = path, name = name, kind = kind, size = size,
                        onBack = { nav.popBackStack() }
                    )
                }

                composable(
                    route = "fileInfo?sourceId={sourceId}&path={path}&name={name}&size={size}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" }
                    )
                ) { entry ->
                    FileInfoScreen(
                        sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: ""),
                        path = Uri.decode(entry.arguments?.getString("path") ?: ""),
                        name = Uri.decode(entry.arguments?.getString("name") ?: ""),
                        size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L,
                        onBack = { nav.popBackStack() }
                    )
                }

                composable(
                    route = "imageViewer?sourceId={sourceId}&path={path}&name={name}&size={size}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" }
                    )
                ) { entry ->
                    ImageViewerScreen(
                        sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: ""),
                        initialPath = Uri.decode(entry.arguments?.getString("path") ?: ""),
                        name = Uri.decode(entry.arguments?.getString("name") ?: ""),
                        size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L,
                        onBack = { nav.popBackStack() }
                    )
                }

                composable(
                    route = "video?sourceId={sourceId}&path={path}&name={name}&size={size}&streamUrl={streamUrl}&hideToolbar={hideToolbar}&iptv={iptv}&pickedLocal={pickedLocal}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" },
                        navArgument("streamUrl") { type = NavType.StringType; defaultValue = "" },
                        navArgument("hideToolbar") { type = NavType.BoolType; defaultValue = false },
                        navArgument("iptv") { type = NavType.BoolType; defaultValue = false },
                        navArgument("pickedLocal") { type = NavType.BoolType; defaultValue = false }
                    )
                ) { entry ->
                    val p = MediaParams(
                        sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: ""),
                        path = Uri.decode(entry.arguments?.getString("path") ?: ""),
                        name = Uri.decode(entry.arguments?.getString("name") ?: ""),
                        kind = PreviewKind.VIDEO,
                        size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L,
                        streamUrl = Uri.decode(entry.arguments?.getString("streamUrl") ?: ""),
                        hideToolbar = entry.arguments?.getBoolean("hideToolbar") ?: false,
                        iptv = entry.arguments?.getBoolean("iptv") ?: false,
                        pickedLocal = entry.arguments?.getBoolean("pickedLocal") ?: false
                    )
                    VideoPlayerScreen(params = p, onBack = { nav.popBackStack() })
                }

                composable(
                    route = "audio?sourceId={sourceId}&path={path}&name={name}&size={size}",
                    arguments = listOf(
                        navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("size") { type = NavType.StringType; defaultValue = "0" }
                    )
                ) { entry ->
                    val p = MediaParams(
                        sourceId = Uri.decode(entry.arguments?.getString("sourceId") ?: ""),
                        path = Uri.decode(entry.arguments?.getString("path") ?: ""),
                        name = Uri.decode(entry.arguments?.getString("name") ?: ""),
                        kind = PreviewKind.AUDIO,
                        size = (entry.arguments?.getString("size") ?: "0").toLongOrNull() ?: 0L
                    )
                    AudioPlayerScreen(params = p, onBack = { nav.popBackStack() })
                }

                composable(Routes.CACHE) {
                    CacheScreen(onBack = { nav.popBackStack() })
                }
            }
            }
        }
    }
}
