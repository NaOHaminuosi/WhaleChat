package com.naoh.whalechat.data

import java.util.UUID

/**
 * 内置角色「大肥鱼」。
 *
 * ## 六块文本在哪
 *
 * 全在 [BuiltinFish]（2.389 起只有一套人设；多皮肤那套已整份删除，
 * 见那边的注释）。这里只负责「把六块装进一条 [Persona]」。
 *
 * ## 手表适配删掉的东西（对照 `docs/大肥鱼-五皮肤人设.md` 开头）
 *
 *  * QQ 群 / 群友 / 「群里插话」—— 手表没有群，场景统一成「圆屏里只有你们两个人」；
 *  * 认主 / `{OWNER_QQ}` / 防冒充管理员 —— 手表只有一个用户，没有「别人」可防；
 *  * QQ 个性签名、表情包与语音 —— 没有这个载体，只留文字；
 *  * 「联网查一下再答」—— 联网搜索是用户自己开的开关，人设不能假设它一定开着，
 *    统一改成「拿不准就说不确定，别编」。
 *
 * ## 为什么 id 是固定的
 *
 * [BUILTIN_FISH_ID] 是写死的 UUID 而不是随机生成：这样「装完自动出现在通讯录」
 * 可以用**幂等**的方式做 —— 每次启动检查「这个 id 在不在」，不在就补上。
 * 用随机 id 的话，用户删掉它之后下次启动又会长回来一条新的，而且会重复长。
 *
 * 2026-10-18 还踩过「两条同 id 的鱼，删一个消失两个」：`addBuiltinPersona` 按 id 去重，
 * 就是为了这个。**别再让任何路径用随机 id 种这条鱼**（[freshFishId] 只给
 * 「用户主动再要一条全新的」那条路用）。
 */
object BuiltinPersonas {

    /** 大肥鱼的固定 id。**改了它等于让老用户再收到一条新鱼**，别动。 */
    const val BUILTIN_FISH_ID = "6f2a1c40-9d3e-4b57-8a11-7c5e2d9f0a31"

    /**
     * 造一条新的大肥鱼，六块取自 [BuiltinFish]。
     *
     * [now] 由调用方给，方便测试；[id] 也开放出来是为了「重新加回」时能换一个新 id
     * （用户主动删掉再加回来，应该是一条全新的、没聊过天的鱼）。
     *
     * ⚠️ `createdAt` 取调用时刻而不是编译期常量：排序键见 [Persona.sortKey]，
     * 没聊过的角色按 `createdAt` 排，给一个古老时间戳会让它沉到列表最底、用户以为没装上。
     */
    fun fish(
        now: Long = System.currentTimeMillis(),
        id: String = BUILTIN_FISH_ID,
    ): Persona = Persona(
        id = id,
        name = BuiltinFish.NAME,
        tagline = BuiltinFish.TAGLINE,
        soul = BuiltinFish.SOUL,
        style = BuiltinFish.STYLE,
        rules = BuiltinFish.RULES,
        scenario = BuiltinFish.SCENARIO,
        examples = BuiltinFish.EXAMPLES,
        greeting = BuiltinFish.GREETING,
        sourceDescription = "内置角色：大肥鱼",
        source = PersonaSource.PRESET,
        createdAt = now,
        lastChatAt = 0L,
    )

    /**
     * 把一条 [Persona] 的六块 + name/tagline **原地**换回当前人设。
     *
     * 用在一次性迁移上（老设备盘上还是魔丸/贴吧的文本）。
     * **保留 `id / createdAt / lastChatAt / source`**：改 id 会话就找不到角色了，
     * 改 createdAt/lastChatAt 通讯录排序会跳。
     */
    fun asFish(persona: Persona): Persona = persona.copy(
        name = BuiltinFish.NAME,
        tagline = BuiltinFish.TAGLINE,
        soul = BuiltinFish.SOUL,
        style = BuiltinFish.STYLE,
        rules = BuiltinFish.RULES,
        scenario = BuiltinFish.SCENARIO,
        examples = BuiltinFish.EXAMPLES,
        greeting = BuiltinFish.GREETING,
        sourceDescription = "内置角色：大肥鱼",
    )

    /** 「重新加回」时用的新 id。 */
    fun freshFishId(): String = UUID.randomUUID().toString()
}
