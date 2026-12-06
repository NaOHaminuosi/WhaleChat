package com.naoh.whalechat.data

/**
 * 滚动摘要（2.386）：把「发送预算装不下的旧消息」压成一段 ≤160 字的小抄。
 *
 * ## 为什么要它
 *
 * 发送侧只有 `HISTORY_MAX_CHARS = 8000` 字（约 60~110 轮，取决于回复长度）。
 * 8000 字以前的对话**不是被删了，是不再发给模型**（[ChatEngine.trimToBudget] 只裁发送，
 * 不改存储）。所以模型对「更早发生过什么」一无所知，用户的感觉就是
 * 「她怎么什么都没记住」。
 *
 * 这一层要解决的是**时间跨度**，不是省钱：摘要 + 保留区几乎不增加单轮成本
 * （160 字 ≈ 110 token，约 +1.7%）。
 *
 * ## 分工（照 [MemoryExtract] 的老规矩）
 *
 * **纯逻辑全在这个文件里**：怎么切、压不压、提示词怎么拼、回包怎么洗。
 * 「什么时候调、失败了怎么办」在 [ChatEngine.maybeCompressSummary]。
 * 这样这些纯函数能直接在 scratch / 临时 main 里验，不用上模拟器。
 *
 * ## 两条不能动的设计
 *
 *  * **游标是 timestamp，不是索引**：删消息、regenerate、`rewrite` 都会让索引错位。
 *  * **保留区按字数收，不按条数**：发送侧就是从末尾按字数取的，同口径切才不漏不重。
 *    （按「保留 120 条」算，一条 200 字时是 24000 字，发送只取 8000 ⇒ 中间几十条
 *    既不在摘要也不在上下文，等于凭空漏一段。）
 */
object SummaryCompress {

    /**
     * 保留区字数。**必须小于发送预算 `HISTORY_MAX_CHARS`（8000）** ——
     * 这样「摘要 + 保留区」正好覆盖全部历史，中间没有洞。
     */
    const val KEEP_CHARS = 7_000

    /** 待压区至少这么多条才压一次（防抖；短消息场景约每 10 轮一次）。 */
    const val MIN_PENDING_MESSAGES = 20

    /** 或者待压区至少这么多字（一条长文单独就该压，不必等 20 条）。 */
    const val MIN_PENDING_CHARS = 1_500

    /** 摘要正文硬上限（目标 120 字，留 40 字容错）。 */
    const val MAX_SUMMARY_CHARS = 160

    /** 摘要最多几行。 */
    const val MAX_SUMMARY_LINES = 4

    /** 单行上限（防止一行写成一整段）。 */
    const val MAX_LINE_CHARS = 60

    /** 压缩请求的输出上限。120 字中文 ≈ 150 token，260 够用且便宜。 */
    const val COMPRESS_MAX_TOKENS = 260

    /**
     * 压缩要「抄写」而不是「创作」，温度必须压得很低。
     * 高温度会让每一版摘要都换个说法，三轮之后就开始漂。
     */
    const val COMPRESS_TEMPERATURE = 0.2

    /** 超时。压缩是后台任务，宁可这次失败（游标不动、下次再来），也不要拖住进程。 */
    const val COMPRESS_TIMEOUT_SECONDS = 25L

    /**
     * 算出「该压哪一段」。
     *
     * 做法：先从末尾往前累计字数，得到**保留区**起点（累计 ≤ [keepChars]，最后一条永远保留）；
     * 再从游标之后取到保留区起点之前，得到**待压区**。
     *
     * 为什么按字数算保留区而不是按条数：见文件头。按同一个口径切，摘要覆盖的正好是
     * 「发送时装不下的一切」，不漏也不重。
     *
     * @param upToTs 已压缩到的 timestamp；`m.timestamp <= upToTs` 视为已压过
     */
    fun pendingSlice(
        messages: List<ChatMessage>,
        upToTs: Long,
        keepChars: Int = KEEP_CHARS,
    ): List<ChatMessage> {
        if (messages.size < 2) return emptyList()

        var acc = 0
        var keepFrom = messages.size
        for (i in messages.indices.reversed()) {
            val size = messages[i].content.length
            // 最后一条无论多长都留在保留区；再往前累计超预算就停。
            // （这条不是优化，是正确性：万一最后一条自己就 8000 字，
            //  把保留区算成空会让整段历史每一轮都被压一次。）
            if (i < messages.size - 1 && acc + size > keepChars) break
            acc += size
            keepFrom = i
        }

        val start = messages.indexOfFirst { it.timestamp > upToTs }
            .let { if (it < 0) messages.size else it }
        if (start >= keepFrom) return emptyList()
        return messages.subList(start, keepFrom)
    }

    /**
     * 待压区够不够大。条数或字数任一达标就压。
     *
     * 为什么不看「总量水位」而看「溢出量」：总量水位有个死循环 ——
     * 保留区本身就有 6000 字时，压完仍超标，于是每轮都压一次。
     * 看待压区就没这问题：压完它自然清空，必须再攒 20 条 / 1500 字才会再触发。
     */
    fun shouldCompress(slice: List<ChatMessage>): Boolean =
        slice.size >= MIN_PENDING_MESSAGES ||
            slice.sumOf { it.content.length } >= MIN_PENDING_CHARS

    /**
     * 压缩提示词。
     *
     * ⚠️ 第 5 条是整段提示词的重点：**没新进展的旧信息原样抄，一个字都不改**。
     * 每轮重写一遍必然越改越模糊，这是滚动摘要最常见的翻车方式。
     * 删了第 5 条，摘要三轮内就会开始「编」。
     *
     * 第 3 条和第 6 条也各有来历：
     *  * 第 3 条排除「他的基本情况」—— 那些归 [MemoryExtract] 的【你记得】，
     *    两边都写同一件事会出现「一件事被提两遍」，而且摘要会越写越长。
     *  * 第 6 条排除 Markdown/标题，否则解析要多写一堆剥壳逻辑。
     */
    const val PROMPT: String =
        "你在整理一段聊天之前发生过什么，写成给未来的自己看的小抄。\n" +
            "\n" +
            "要求：\n" +
            "1. 最多 3 行，每行不超过 50 字，总共不超过 120 字。第三人称。\n" +
            "2. 每行带日期锚，例如「10-19 他说想辞职」。\n" +
            "3. 只写发生了什么、有什么进展。不要罗列他的基本情况（工作、住处、喜好），那些别处会记。\n" +
            "4. 不写情绪形容词、不抄对话原话、不写「你们聊得很开心」这种废话。\n" +
            "5. 上一版摘要里的事如果没有新进展，就原样保留那一行，一个字都不要改。\n" +
            "6. 只输出小抄本身，不要标题、不要解释、不要 Markdown。"

    /**
     * 拼一条压缩请求的 user 内容：上一版摘要 + 这段时间的原文。
     *
     * ⚠️ **每行都带 `MM-dd`**，这不是装饰：提示词要求「每行带日期锚」，
     * 但模型只看得到文字，**看不到 timestamp**。不带日期它就只能瞎猜（或者编一个），
     * 而「编一件没发生过的事」正是这套机制最不能出的错。
     * 日期取设备时区（和 `Presence`「此刻」那一行同一个口径）。
     */
    fun buildUserContent(oldSummary: String, slice: List<ChatMessage>): String {
        val prev = oldSummary.ifBlank { "无" }
        val dialog = slice.joinToString("\n") { m ->
            val who = if (m.role == ChatRole.USER) "对方" else "你"
            "$who ${dateOf(m.timestamp)}：${m.content}"
        }
        return "【上一版摘要】\n$prev\n\n【这段时间的对话】\n$dialog"
    }

    /** 消息时间戳 → `MM-dd`。用 Locale.US 是防某些区域把数字写成非 ASCII。 */
    private fun dateOf(ts: Long): String =
        java.time.Instant.ofEpochMilli(ts)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd", java.util.Locale.US))

    /**
     * 清洗模型输出。**按行收货，超长的整行丢**，绝不在句中截断 ——
     * 半句比没有更糟（「10-19 他说想辞」这种残句会被当成事实记住）。
     *
     * ⚠️ 这里刻意**不用** `take(MAX_LINE_CHARS)`：那是截断，不是丢弃。
     * 提示词要求模型「每行不超过 50 字」，真超了说明这一行不是小抄该有的粒度，
     * 丢掉一行比留半句安全 —— 反正待压区的其它消息还会被下一轮压进来。
     */
    fun parse(raw: String): String {
        val lines = raw.lineSequence()
            .map { it.trim().trimStart('-', '·', '•', '*').trim() }
            .filter { it.isNotEmpty() && !it.equals("NONE", ignoreCase = true) }
            .filter { it.length <= MAX_LINE_CHARS }
            .take(MAX_SUMMARY_LINES)
            .toList()
        val out = mutableListOf<String>()
        var total = 0
        for (line in lines) {
            // 第一行无条件收（否则一条略长的摘要会整块变成空），之后按总字数收。
            if (out.isNotEmpty() && total + line.length > MAX_SUMMARY_CHARS) break
            out += line
            total += line.length
        }
        return out.joinToString("\n")
    }

    /** 注入块。空摘要返回 null，调用方整块跳过（不留一个空标题）。 */
    fun block(summary: String): String? =
        summary.takeIf { it.isNotBlank() }?.let { "【之前聊过】\n$it" }
}
