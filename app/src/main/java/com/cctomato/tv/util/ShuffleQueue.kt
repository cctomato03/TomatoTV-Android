package com.cctomato.tv.util

import kotlin.random.Random

/**
 * 随机播放队列（对齐鸿蒙 AudioPlayerPage.randomIndex / refillShuffleQueue）：
 * Fisher-Yates 洗牌一轮不含当前曲的索引；手动切歌后若队列残留当前曲会自动跳过。
 */
class ShuffleQueue(private val random: Random = Random.Default) {
    private val queue = ArrayDeque<Int>()

    fun clear() = queue.clear()

    /** 取下一个随机索引；total <= 1 时返回当前索引 */
    fun next(current: Int, total: Int): Int {
        if (total <= 1) return current
        var picked: Int? = null
        var guard = 0
        while ((picked == null || picked == current) && guard <= total) {
            guard++
            if (queue.isEmpty()) refill(current, total)
            picked = queue.removeLast()
        }
        return picked ?: current
    }

    /** 生成一轮不含当前曲的随机顺序（Fisher-Yates 洗牌） */
    fun refill(current: Int, total: Int) {
        queue.clear()
        for (i in 0 until total) if (i != current) queue.add(i)
        for (i in queue.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = queue[i]
            queue[i] = queue[j]
            queue[j] = tmp
        }
    }

    fun size(): Int = queue.size
}
