package com.naoh.whalechat.data

import java.util.concurrent.TimeUnit

/**
 * 【你们】关系一行（2.388）。
 *
 * ## 为什么"算"而不是"存"
 *
 * 存在会话或角色上就得维护、要迁移、要和「重新开始 / 删消息 / 编辑重发」对齐。
 * 而它本来就只是**消息数和天数的一个函数** —— 每次现算，改口径不用动数据。
 *
 * ## 为什么只有三档，没有好感度
 *
 * 数值条会把关系变成刷分（那是手游的做法）。三档的作用是给一个**语气许可**：
 * 「刚认识别装熟」「熟了可以开玩笑」。用户该感知到的是"她说话不一样了"，
 * 不是一个百分数。
 *
 * ## 为什么这一行要放在人设之后、摘要之前
 *
 * 注入顺序是从远到近的一条线：我是谁 → 我们什么关系 → 更早发生过什么 →
 * 你记得哪些具体的事 → 此刻 → 怎么说。"关系"是读后面所有内容时的**前提**：
 * 同一句「想开点」，刚认识说出来是冒犯，老熟人说出来是关心。
 */
object Relationship {

    enum class Stage { NEW, FAMILIAR, OLD }

    /**
     * 三档判据（纯函数，方便把边界一次跑完）。
     *
     * ⚠️ `NEW` 用的是**且**：有人一天能聊 200 条，只按天数判会让他永远停在"刚认识"；
     * 反过来只看条数，一个刚装了两小时就聊满 200 条的用户会直接跳到"老熟人"。
     */
    fun stage(userMessages: Int, days: Long): Stage = when {
        days < 3 && userMessages < 60 -> Stage.NEW
        userMessages >= 200 && days >= 30 -> Stage.OLD
        else -> Stage.FAMILIAR
    }

    /**
     * 拼出注入的那一行。**纯函数**（`now` 由调用方给），三档可以离线逐条验。
     *
     * @param messages 这条会话的全部消息（用来算聊过几次、以及第一天是什么时候）
     */
    fun line(messages: List<ChatMessage>, now: Long): String {
        val userCount = messages.count { it.role == ChatRole.USER }
        // 还没说过话就不注入：让她以为"我们很熟"是这一行最坏的一种副作用。
        if (userCount == 0) return ""
        val firstAt = messages.minOfOrNull { it.timestamp } ?: now
        val days = (now - firstAt).coerceAtLeast(0L) / TimeUnit.DAYS.toMillis(1)
        val dayText = if (days == 0L) "今天刚认识" else "认识 $days 天"
        return when (stage(userCount, days)) {
            Stage.NEW ->
                "【你们】$dayText，聊过 $userCount 次。还在互相了解，不用装熟。"
            Stage.FAMILIAR ->
                "【你们】$dayText，聊过 $userCount 次。已经很熟了，可以开玩笑，也可以直接提他之前说过的事。"
            Stage.OLD ->
                "【你们】$dayText，聊过 $userCount 次。是老熟人了，不用客气，也可以主动问他最近怎么样。"
        }
    }
}
