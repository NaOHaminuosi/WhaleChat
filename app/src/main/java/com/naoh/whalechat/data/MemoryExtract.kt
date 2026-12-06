package com.naoh.whalechat.data

/**
 * 2.37 长期记忆的**纯逻辑**：抽取提示词、解析、去重、上限淘汰、注入块拼装。
 *
 * 为什么单独一个文件：
 *  * 这些规则（每条 ≤40 字、每个角色 ≤16 条、全局 ≤60 条、去重要「相等或互相包含」、
 *    pinned 优先淘汰）都是**可离线验证**的纯函数，混进 `ChatEngine` 就没法单独核对；
 *  * `ChatEngine` 那边只负责「什么时候调、失败怎么办」。
 *
 * ## 设计边界（P3 提示词的红线）
 *
 *  * **不做向量库、不引入依赖** —— 一张本地要点卡片就够；
 *  * 摘要压缩是**另一条管线**，见 [SummaryCompress]（2.386）。本文件只管「抽取事实」：
 *    摘要写事件与进展、这里写稳定属性，两条管线互相排斥，别合并省钱 ——
 *    合并会让摘要被高频触发，漂移风险成倍上升。
 *  * 记忆**只记关于对方的事**（称呼 / 喜好 / 计划 / 日期 / 边界），
 *    不记一次性情绪、闲聊、对对方的评价、任何猜测；
 *  * 抽取失败一律静默（`ChatEngine` 那边 `runCatching`），绝不影响对话。
 */
object MemoryExtract {

    /**
     * 每个角色最多几条。超了淘汰 [MemoryItem.lastUsedAt] 最旧的（pinned 除外）。
     *
     * 2.387：10 → 16。两类（属性 / 经历）各 8 条才够用；
     * 注入侧只带 10 条，所以这个数字**不影响**每轮 prompt 的长度。
     */
    const val MAX_PER_PERSONA = 16

    /**
     * 全局最多几条（所有角色加起来）。
     *
     * 2.387：40 → 60。16 × 2.5 个角色就撑满 40 —— 而用户有 6 块人设 + 自建角色。
     */
    const val MAX_TOTAL = 60

    /** 一条记忆最多多少字（落盘前的硬截断）。**不要改大**：注入块会跟着膨胀。 */
    const val MAX_TEXT_CHARS = 40

    /** 一次抽取最多收几条（提示词要求模型最多给 3 条；解析时再兜一次）。 */
    const val MAX_PER_BATCH = 3

    /** 注入 prompt 时最多带几条（pinned 优先，其余按 [MemoryItem.lastUsedAt] 倒序）。 */
    const val INJECT_MAX = 10

    /** 抽取时把最近多少条消息发给模型。 */
    const val RECENT_MESSAGES = 12

    /** 最近消息拼起来的字符上限（防止老会话把一次抽取变成一次大请求）。 */
    const val RECENT_MAX_CHARS = 2000

    /** 距上次抽取至少新增几条**用户**消息才再抽一次。 */
    const val EXTRACT_EVERY_USER_MESSAGES = 6

    /** 抽取请求的参数（P3.3 给的值，别随手改大：这是后台小任务，用户不会等）。 */
    const val EXTRACT_MAX_TOKENS = 120
    const val EXTRACT_TEMPERATURE = 0.3
    const val EXTRACT_TIMEOUT_SECONDS = 30L

    /**
     * 抽取提示词（2.387 分两类）。
     *
     * ⚠️ 改提示词等于改「什么值得记」，会直接影响用户看到的「她记不记得我」。
     *    真要改，先想清楚：哪些是**稳定信息**、哪些只是当时的情绪。
     *
     * 「经历」这一类写得这么死（必须具体、带时间、不许「聊得很开心」）不是啰嗦：
     * 它最容易变水。模型天然爱写「你们聊得很投入」，那种条目既占名额又没用 ——
     * 宁可一条不记。
     */
    const val PROMPT: String =
        "你在整理一段聊天记录里「值得长期记住的事」。\n" +
            "\n" +
            "分两类，每行一条，用前缀标明：\n" +
            "事实：关于他的稳定信息（称呼、喜好、住哪、养什么、正在进行的计划、重要日期、说过的边界）。\n" +
            "经历：你们之间发生过的具体事，必须带时间。例如「10-19 他说想辞职，我劝他再等等」。\n" +
            "\n" +
            "要求：\n" +
            "1. 最多 3 条，每条不超过 30 字。用第三人称（「他」「她」，或省略主语）。\n" +
            "2. 经历必须是**具体事件**。不要写「聊得很开心」「关系更近了」这种废话，那种不算经历。\n" +
            "3. 不记一次性的情绪、闲聊、你对他的评价、任何猜测。\n" +
            "4. 没有值得记的就只输出 NONE。"

    /** 一条待入库的记忆：正文 + 类型（2.387）。 */
    data class ParsedMemory(val text: String, val kind: MemoryKind)

    /**
     * 解析模型输出：按行切 → 去掉 `-`/`·` 前缀 → 认「事实：」「经历：」→
     * 过滤空行与 `NONE` → 截到 40 字 → 去重。
     *
     * 兼容全角/半角冒号；**没有前缀的按事实处理** —— 模型偶尔会漏前缀，
     * 漏了不该整条丢掉（老提示词的输出也没有前缀）。
     *
     * 去重只看**本批**（同一批里模型偶尔会把同一件事写两遍）；
     * 和已有记忆的比较在 [merge] 里做（那里才知道现有条目）。
     */
    fun parse(raw: String): List<ParsedMemory> = raw.lineSequence()
        .map { line -> line.trim().trimStart('-', '·', '•', '*').trim() }
        .filter { it.isNotEmpty() && !it.equals("NONE", ignoreCase = true) }
        .map { line ->
            when {
                line.startsWith("事实：") || line.startsWith("事实:") ->
                    ParsedMemory(line.substring(3).trim(), MemoryKind.FACT)
                line.startsWith("经历：") || line.startsWith("经历:") ->
                    ParsedMemory(line.substring(3).trim(), MemoryKind.EVENT)
                else -> ParsedMemory(line, MemoryKind.FACT)
            }
        }
        .filter { it.text.isNotEmpty() }
        .map { it.copy(text = it.text.take(MAX_TEXT_CHARS)) }
        .distinctBy { normalized(it.text) }
        .take(MAX_PER_BATCH)
        .toList()

    /**
     * 归一化：只留字母和数字，去掉标点、空格、符号。
     *
     * 中文用 `isLetterOrDigit()` 也能覆盖（汉字是 letter）。
     * 用途只有去重比较 —— **不要拿它去改落盘文本**（标点是原话的一部分）。
     */
    fun normalized(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    /**
     * 判重：**相等，或者互相包含**（P3.4 的口径）。
     *
     * 为什么允许「包含」：同一件事会被不同轮次说成
     * 「下周三是考试」「下周三考试」「他下周三有场考试」——
     * 严格相等会全放过，同一件事就记三四条，10 条上限很快被一件小事占满。
     *
     * 为什么要归一化：标点/空格/全半角差异不该算两条。
     */
    fun isDuplicate(candidate: String, existingTexts: Collection<String>): Boolean {
        val c = normalized(candidate)
        if (c.isEmpty()) return true
        return existingTexts.any { e ->
            val en = normalized(e)
            en.isNotEmpty() && (en == c || en.contains(c) || c.contains(en))
        }
    }

    /**
     * 按上限收口：**pinned 永远优先保留，其余按 lastUsedAt 倒序补满**（2.387）。
     *
     * 为什么 pinned 也占名额：不占的话用户钉 30 条就把 prompt 撑爆了。
     * 占名额但优先级更高，用户能看到「我钉的还在，别的是被挤掉的」，行为可解释。
     */
    private fun cap(items: List<MemoryItem>): List<MemoryItem> {
        val order = compareByDescending<MemoryItem> { it.pinned }
            .thenByDescending { it.lastUsedAt }
        val perPersona = items.groupBy { it.personaId }
            .flatMap { (_, list) -> list.sortedWith(order).take(MAX_PER_PERSONA) }
        return perPersona.sortedWith(order).take(MAX_TOTAL)
    }

    /**
     * 把一批新记忆合并进现有列表，并**执行上限淘汰**。
     *
     * 顺序（别调换）：
     *  1. 先和**同一角色**的已有条目去重（不同角色之间不去重 —— 各记各的）；
     *  2. 新条目 `createdAt = lastUsedAt = now`，类型随 [ParsedMemory.kind]；
     *  3. 每个角色只留 [MAX_PER_PERSONA] 条（[cap] 里 pinned 优先）；
     *  4. 全局只留 [MAX_TOTAL] 条。
     *
     * @return 合并后的完整列表（调用方负责落盘）
     */
    fun merge(
        existing: List<MemoryItem>,
        personaId: String,
        newItems: List<ParsedMemory>,
        now: Long,
    ): List<MemoryItem> {
        val samePersona = existing.filter { it.personaId == personaId }
        val fresh = newItems
            .map { it.copy(text = it.text.trim().take(MAX_TEXT_CHARS)) }
            .filter { it.text.isNotEmpty() }
            .filterNot { isDuplicate(it.text, samePersona.map { item -> item.text }) }
            // 同一批里也可能有互相包含的两条
            .fold(mutableListOf<ParsedMemory>()) { acc, item ->
                if (!isDuplicate(item.text, acc.map { it.text })) acc += item
                acc
            }
        if (fresh.isEmpty()) return existing

        val added = fresh.map {
            MemoryItem(
                personaId = personaId,
                text = it.text,
                createdAt = now,
                lastUsedAt = now,
                kind = it.kind,
            )
        }
        return cap(existing + added)
    }

    /**
     * 用户手动「记住这条」（2.387）。
     *
     * 不是简单追加：**已经存在同一件事时，把那条升级成 pinned**，不新增一条。
     * 否则用户点两次会出现两条一模一样的话，16 个名额被一件事占掉两个。
     *
     * 统一按 `FACT` 归档：用户主动说「记住」的多是事实或日期；
     * 猜错类型的代价（注入时不带标签）为零，所以不值得再问一遍。
     */
    fun pin(
        existing: List<MemoryItem>,
        personaId: String,
        text: String,
        now: Long,
    ): List<MemoryItem> {
        val t = text.trim().take(MAX_TEXT_CHARS)
        if (t.isEmpty()) return existing
        val samePersona = existing.filter { it.personaId == personaId }
        val dup = samePersona.firstOrNull { isDuplicate(t, listOf(it.text)) }
        if (dup != null) {
            // 已经是 pinned 就原样返回（调用方据此提示「已经记住了」，不重复写盘）。
            if (dup.pinned) return existing
            // ⚠️ 用 data class 相等定位那条：两条完全相同的条目本来就该合并。
            return cap(existing.map { if (it == dup) it.copy(pinned = true) else it })
        }
        val added = MemoryItem(
            personaId = personaId,
            text = t,
            createdAt = now,
            lastUsedAt = now,
            kind = MemoryKind.FACT,
            pinned = true,
        )
        return cap(existing + added)
    }

    /**
     * 用户明确表达「这是要记住的」的词。
     *
     * ⚠️ 加词要克制：每个词都会让更多普通闲聊被钉成记忆，16 个名额很快被占满。
     * 要加就加「不可能是随口一说」的那种。
     */
    private val RULE_KEYS = listOf("记住", "以后别", "别再", "我叫", "我生日", "过敏", "别叫我")

    /**
     * 本地规则命中判定。**纯函数、零网络、零延迟** —— 这是它全部的价值。
     *
     * 为什么需要它：模型抽取每 6 条才跑一次，而且会把「记住我下周三考试」
     * 当成一次性的闲聊跳过（提示词明确说不记闲聊）。用户明确说了「记住」，
     * 却要等模型判断，这个体验不对。
     *
     * @return 命中时返回要入库的文本（截 40 字），没命中返回 null
     */
    fun ruleHit(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (RULE_KEYS.none { t.contains(it) }) return null
        return t.take(MAX_TEXT_CHARS)
    }

    /**
     * 拼注入块：`【你记得】` + 每个角色的最近几条。
     *
     *  * 只取**当前角色**的条目；
     *  * **pinned 排最前**（2.387），其余按 [MemoryItem.lastUsedAt] 倒序、最多 [INJECT_MAX] 条；
     *    pinned 排最前不是偏爱：用户亲手钉的东西如果在第 11 条被截掉，
     *    「我记住了」这句话就成了谎。
     *  * **没有条目就返回 null**（调用方整块跳过）——
     *    留一个空的「【你记得】」会让模型以为「这里本来该有内容」；
     *  * ⚠️ 注入**不更新** `lastUsedAt`：那会让「最近提到的」变成「最近聊的」，
     *    语义就错了（更新只发生在**重新抽到同一条**时，而同一件事按去重规则不会重复入库）。
     *  * ⚠️ **不给 EVENT 单独加标签**（2.387 红线）：模型读的是自然语言，
     *    「[经历]」这种前缀反而像在念清单，会把它写成"我记得我们 10 月 19 日…"。
     */
    fun rememberBlock(items: List<MemoryItem>, personaId: String): String? {
        val order = compareByDescending<MemoryItem> { it.pinned }
            .thenByDescending { it.lastUsedAt }
        val list = items
            .filter { it.personaId == personaId }
            .sortedWith(order)
            .take(INJECT_MAX)
            .map { it.text }
        if (list.isEmpty()) return null
        return "【你记得】\n" + list.joinToString("\n") { "- $it" }
    }

    /** 当前角色最近的一条记忆（主动消息的钩子用）。没有就 null。 */
    fun latestFor(items: List<MemoryItem>, personaId: String): MemoryItem? =
        items.filter { it.personaId == personaId }.maxByOrNull { it.lastUsedAt }

    /**
     * 启动时清理孤儿：`personaId` 已经不在 `personas.json` 里的条目直接丢。
     *
     * 为什么需要兜底（删角色时已经级联删过一遍）：
     *  * 用户可能在「删角色」与「写 memories.json」之间杀掉进程；
     *  * 也可能从手机端/清数据等路径删了角色，那条代码路径没经过 [ChatEngine.deletePersona]。
     * 启动时对齐一次，孤儿条目就不会永远占着 10/40 的名额。
     */
    fun cleanupOrphans(items: List<MemoryItem>, alivePersonaIds: Set<String>): List<MemoryItem> =
        items.filter { it.personaId in alivePersonaIds }
}
