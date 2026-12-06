package com.naoh.whalechat.data

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Random
import java.util.concurrent.TimeUnit

/**
 * 一个「此刻」场景：一句状态 + 今天发生的一件小事。
 *
 * 为什么拆成两个字段而不是写成一句话：状态要短（它要跟时间、间隔拼在同一行里），
 * 小事要具体（它才是让角色「有话可说」的东西）。混成一句就没法在超长时先丢状态、
 * 后丢小事的那一套取舍了 —— 而那正是「宁可少说，绝不砍时间」的落点。
 *
 * 2.385 之前这里只有 `state` 这一个字符串（「在摸鱼」「在吃晚饭」）。模型因此知道
 * 自己「在干嘛」，却**没有任何可说的素材** —— 真人能聊，是因为他有事可说。
 */
data class Scene(
    /** 「在摸鱼」「刚睡醒」。≤ 8 字。 */
    val state: String,
    /** 今天的一件小事，≤ 24 字。**中性事实，不带语气词。** */
    val note: String,
)

/**
 * P1「此刻」一行：**现在几点 / 你们多久没聊了 / 它此刻在干嘛、今天发生了什么**（2.32，2.385 加小事）。
 *
 * ## 为什么要有它（P1 的目标）
 *
 * 在这之前，模型只知道「人设 + 最近 N 条消息」，**完全不知道现在几点**。
 * 于是它的默认状态是「永远在线、永远在等你」—— 半夜三点也精神抖擞，好像没别的事干。
 * 这一行就是用来消灭那个感觉的：说明时间、间隔、它自己在忙什么。
 *
 * ## 设计约束（P1 提示词原文）
 *
 *  * 纯本地计算，**零网络**；
 *  * 整行超长时**先丢小事，再丢状态，绝不砍时间**（2.385 前是 ≤ 70 字直接丢状态）；
 *  * 状态与素材里**不许出现**「等你」「一直在」「随时」这类词 —— 那正是要消灭的感觉；
 *  * 不确定就少写：只给时间和间隔也是有效的。
 *
 * [line] 是**纯函数**（`now` 由调用方注入），方便验证各分支；
 * 真正读取系统时间、选场景、写 prefs 的是 [PresenceStore]。
 */
object Presence {

    /**
     * 场景池按时段取，**时段划分与条数沿用 2.32 的表格**（6 段 × 3~4 条）。
     *
     * 素材规矩（2.385，写给后来的你）：
     *  * 全部是**中性事实**（换花盆、忘放盐、猫蹲了一上午），不带语气词、不玩梗。
     *    语气由人设和输出规矩决定 —— 素材一分皮肤就串味，而且是四倍的素材量。
     *  * 对比 [ProactivePolicy] 里的句子：那是**角色说的话**，跟大肥鱼/自建角色分语气。两回事。
     *  * 素材里不许出现「等你」「一直在」「随时」，[forbidden] 会兜住，但写的时候也别写。
     */
    fun poolFor(hour: Int): List<Scene> = when (hour) {
        in 0..5 -> listOf(
            Scene("还没睡", "刚刷完一整季剧"),
            Scene("在熬夜刷手机", "楼下有人还在搬东西"),
            Scene("有点迷糊", "刚爬起来喝了口水"),
        )
        in 6..9 -> listOf(
            Scene("刚睡醒", "闹钟响了三次才起"),
            Scene("在吃早饭", "煎蛋糊了一个"),
            Scene("还没完全醒", "牙膏挤到洗手台上了"),
        )
        in 10..13 -> listOf(
            Scene("在摸鱼", "把桌上一摞快递盒拆了"),
            Scene("在吃午饭", "楼下那家面馆换老板了"),
            Scene("在发呆", "窗外有只猫蹲了一上午"),
        )
        in 14..17 -> listOf(
            Scene("在摸鱼", "把阳台那盆快死的花换了个盆"),
            Scene("在收拾屋子", "翻出去年买的一件没穿过的外套"),
            Scene("在发呆", "一下午都在听同一首歌"),
            Scene("刚睡醒", "午觉睡过头了"),
        )
        in 18..20 -> listOf(
            Scene("在吃晚饭", "自己煮了面，忘了放盐"),
            Scene("刚吃完饭", "在小区里走了一圈"),
            Scene("在瘫着", "电视开着没在看"),
        )
        else -> listOf(
            Scene("瘫着刷手机", "刷到一个特别蠢的视频"),
            Scene("有点困了", "明早还得早起"),
            Scene("在发呆", "在想要不要把这堆衣服洗了"),
        )
    }

    /**
     * 整行最长多少字符（含标点）。
     *
     * 70 → 110（2.385）：多了一句十几到二十几字的素材，70 装不下。
     * 上限放宽的是「素材」，时间与间隔那一段的写法一点没变。
     */
    const val MAX_CHARS = 110

    /**
     * 拼出「【此刻】HH:mm 周X。……你们多久没聊。你<状态>，<小事>。」这一行。
     *
     * 超长时的丢弃顺序是**先丢小事、再丢状态** —— 素材是锦上添花，时间和间隔是这一行的
     * 存在理由；为了保住一句「煎蛋糊了一个」而把「现在几点」挤掉，就本末倒置了。
     *
     * @param now 调用方给的「现在」（**不要**在函数里读系统时间，否则测不了）
     * @param lastChatAt 这个角色会话里最后一条**用户**消息的时间（毫秒）；null = 没聊过
     * @param state 状态短句，例如「在发呆」「刚吃完饭」；传空串就只写时间和间隔
     * @param note 今天的一件小事，例如「煎蛋糊了一个」；默认空串 = 与 2.385 之前的行为一致
     */
    fun line(
        now: LocalDateTime,
        lastChatAt: Long?,
        state: String,
        note: String = "",
    ): String {
        val base = "【此刻】" + timeText(now) + "。" + gapText(now, lastChatAt)

        // 状态/素材里出现「等你 / 一直在 / 随时」这种词就直接丢掉 —— 它是这一行要消灭的东西，
        // 池子是我们自己写的、不会中，但把判据放在这里，防止以后有人往池子里加词时忘掉。
        val cleanState = state.trim().takeUnless { forbidden(it) }.orEmpty()
        val cleanNote = note.trim().takeUnless { forbidden(it) }.orEmpty()

        if (cleanState.isEmpty() && cleanNote.isEmpty()) return base
        // 只剩素材时也要能单独成句：「你煎蛋糊了一个。」
        if (cleanState.isEmpty()) return base + "你" + cleanNote + "。"

        val stateOnly = base + "你" + cleanState + "。"
        if (cleanNote.isEmpty()) return stateOnly

        val full = base + "你" + cleanState + "，" + cleanNote + "。"
        if (full.length <= MAX_CHARS) return full
        // 先丢小事。
        return if (stateOnly.length <= MAX_CHARS) stateOnly else base
    }

    /** `22:47 周四`。周几用「一二三四五六日」。 */
    fun timeText(now: LocalDateTime): String {
        val hh = now.hour.toString().padStart(2, '0')
        val mm = now.minute.toString().padStart(2, '0')
        val week = "一二三四五六日"[now.dayOfWeek.value - 1]
        return "$hh:$mm 周$week"
    }

    /** 间隔文案（P1.2 表格逐字）。 */
    fun gapText(now: LocalDateTime, lastChatAt: Long?): String {
        if (lastChatAt == null || lastChatAt <= 0L) return "你们第一次聊天。"
        val nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val diff = nowMillis - lastChatAt
        if (diff < 0L) return "你们刚刚还在聊。"  // 时钟回拨/未来时间：按「刚刚」算，别显示负数
        return when {
            diff < TimeUnit.HOURS.toMillis(1) -> "你们刚刚还在聊。"
            diff < TimeUnit.HOURS.toMillis(24) -> "你们今天早些时候聊过。"
            diff < TimeUnit.HOURS.toMillis(48) -> "你们昨天聊过。"
            else -> "你们上次聊天是 ${diff / TimeUnit.DAYS.toMillis(1)} 天前。"
        }
    }

    private fun forbidden(state: String): Boolean =
        state.contains("等你") || state.contains("一直在") || state.contains("随时")
}

/**
 * 场景的**选择与保持**（2–3 小时不变），落盘在 `SharedPreferences("whalechat_scene")`。
 *
 * 为什么不每次现挑：刚说「在吃晚饭」，下一句又变成「刚睡醒」，比没有场景更假。
 * 所以选一次、记住选的时间，`now - since > 2h ± 30min` 才重挑。
 *
 * ⚠️ 失败静默（P1 红线 7）：选场景/读 prefs 出任何问题都不抛、不影响发送 ——
 * [lineFor] 内部自己兜住，最坏情况只少一句状态。
 */
class PresenceStore(
    context: Context,
    private val random: Random = Random(),
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("whalechat_scene", Context.MODE_PRIVATE)

    /** 给一次发送拼「此刻」一行；任何异常都返回「只有时间与间隔」的最短版本，或空串。 */
    fun lineFor(now: LocalDateTime, lastChatAt: Long?): String = runCatching {
        val scene = sceneFor(now)
        Presence.line(now, lastChatAt, scene.state, scene.note)
    }.getOrElse { runCatching { Presence.line(now, lastChatAt, "") }.getOrDefault("") }

    /**
     * 当前时段的状态短句。
     *
     * 签名**不变**（[ChatEngine] 的主动开口拿它去拼招呼语），内部从 [sceneFor] 取 `.state` ——
     * 状态和素材必须来自同一次挑选，否则会出现「你在吃早饭，闹钟响了三次才起」这种
     * 状态和小事对不上的组合。
     */
    fun stateFor(now: LocalDateTime): String = sceneFor(now).state

    /**
     * 当前场景；没选过、已过期、或者**只有状态没有素材**就重挑一次并落盘。
     *
     * 「只有状态没有素材」= 2.385 之前写下的 prefs，或者某次写盘只写了一半。
     * 老用户升级上来必然命中这条 ⇒ 重挑一次，观感上就是无感换了件小事。
     */
    fun sceneFor(now: LocalDateTime): Scene {
        val nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val currentState = prefs.getString(KEY_STATE, null)
        val currentNote = prefs.getString(KEY_NOTE, null)
        val since = prefs.getLong(KEY_SINCE, 0L)

        if (!currentState.isNullOrBlank() && !currentNote.isNullOrBlank() && since > 0L) {
            // ±30 分钟抖动：避免所有人/所有时段的切换点都卡在同一个整点
            val ttl = TTL_MILLIS + (random.nextInt(JITTER_MILLIS * 2) - JITTER_MILLIS)
            val age = nowMillis - since
            if (age in 0..ttl) return Scene(currentState, currentNote)
        }

        val pool = Presence.poolFor(now.hour)
        val last = if (currentState != null && currentNote != null) {
            Scene(currentState, currentNote)
        } else {
            null
        }
        var picked = pool[random.nextInt(pool.size)]
        // 重挑时排除上一次的值：同一时段连续两次挑到「换花盆」，看起来像卡住了。
        // 最多重试 3 次而不是硬轮转 —— 池子只有 3~4 条，轮转反而会让顺序可预测。
        var tries = 0
        while (last != null && picked == last && pool.size > 1 && tries < 3) {
            picked = pool[random.nextInt(pool.size)]
            tries++
        }
        prefs.edit()
            .putString(KEY_STATE, picked.state)
            .putString(KEY_NOTE, picked.note)
            .putLong(KEY_SINCE, nowMillis)
            .apply()
        return picked
    }

    private companion object {
        const val KEY_STATE = "state"
        const val KEY_NOTE = "note"
        const val KEY_SINCE = "state_since"

        /** 保持 2 小时 ± 30 分钟。 */
        const val TTL_MILLIS: Long = 2L * 60 * 60 * 1000
        const val JITTER_MILLIS: Int = 30 * 60 * 1000
    }
}
