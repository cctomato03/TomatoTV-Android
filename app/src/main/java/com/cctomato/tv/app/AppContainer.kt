package com.cctomato.tv.app

import android.content.Context
import com.cctomato.tv.data.cache.RemoteCache
import com.cctomato.tv.data.repo.FileRepository
import com.cctomato.tv.data.store.IptvStore
import com.cctomato.tv.data.store.PlayHistoryStore
import com.cctomato.tv.data.store.SecretStore
import com.cctomato.tv.data.store.SettingsStore
import com.cctomato.tv.data.store.SourceStore
import com.cctomato.tv.data.store.StreamHistoryStore
import com.cctomato.tv.model.AppSettings
import com.cctomato.tv.model.FileSource
import com.cctomato.tv.server.MediaStreamServer
import com.cctomato.tv.util.Logger

/**
 * 应用级容器：持有 sourceStore / settingsStore / repository / cache / 各历史存储。
 * 单例，由 TomatoApp 初始化（对齐鸿蒙 AppContainer.ets）。
 */
class AppContainer private constructor() {
    lateinit var appContext: Context
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var sourceStore: SourceStore
        private set
    lateinit var playHistoryStore: PlayHistoryStore
        private set
    lateinit var streamHistoryStore: StreamHistoryStore
        private set
    lateinit var iptvStore: IptvStore
        private set
    lateinit var cache: RemoteCache
        private set
    lateinit var repository: FileRepository
        private set

    /** 会话级临时来源（系统文件选择器挑选的本地媒体），不持久化、不进入来源列表 */
    private val transientSources = HashMap<String, FileSource>()

    fun attach(context: Context) {
        appContext = context.applicationContext
        SecretStore.init(appContext)
        settingsStore = SettingsStore().also { it.init(appContext) }
        sourceStore = SourceStore().also { it.init(appContext) }
        playHistoryStore = PlayHistoryStore().also { it.init(appContext) }
        streamHistoryStore = StreamHistoryStore().also { it.init(appContext) }
        iptvStore = IptvStore().also { it.init(appContext) }
        cache = RemoteCache(appContext.cacheDir)
        repository = FileRepository(appContext, sourceStore, cache)
        Logger.info("AppContainer", "初始化完成")
    }

    fun settings(): AppSettings = settingsStore.settings()

    fun sources(): List<FileSource> = sourceStore.list()

    fun findSource(id: String): FileSource? = transientSources[id] ?: sourceStore.find(id)

    fun putTransientSource(source: FileSource) {
        transientSources[source.id] = source
    }

    suspend fun invalidateSource(id: String) {
        repository.invalidate(id)
    }

    suspend fun shutdown() {
        try {
            repository.closeAll()
        } catch (_: Exception) {
        }
        MediaStreamServer.get().stopServer()
    }

    companion object {
        private val instance = AppContainer()

        fun get(): AppContainer = instance
    }
}
