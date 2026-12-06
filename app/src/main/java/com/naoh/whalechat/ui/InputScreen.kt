package com.naoh.whalechat.ui

import android.app.RemoteInput
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import com.naoh.whalechat.data.ChatEngine
import com.naoh.whalechat.data.PersonaField
import com.naoh.whalechat.data.PresetField
import com.naoh.whalechat.data.personaPresets
import com.naoh.whalechat.voice.VoicePhase
import com.naoh.whalechat.voice.rememberVoiceInput

/** 全屏文字输入页服务的各种目标。 */
sealed interface InputTarget {
    data object ApiKey : InputTarget
    data object SystemPrompt : InputTarget

    /** 通用接口（OpenAI 兼容 ASR）的接口地址。1.982 加回来 */
    data object AsrUrl : InputTarget

    /** 通用接口的 Key。**允许留空** —— 本机 whisper.cpp 一类的服务不鉴权 */
    data object AsrKey : InputTarget

    /** 通用接口的模型名 */
    data object AsrModel : InputTarget

    /** 讯飞的 AppID */
    data object XfyAppId : InputTarget

    /** 讯飞的 APIKey */
    data object XfyApiKey : InputTarget

    /** 讯飞的 APISecret */
    data object XfyApiSecret : InputTarget

    /**
     * 发消息。
     *
     * 从对话页那个键盘按钮进来，或者在设置里手打目标时用。
     * 这一页的麦克风是**另一条路**：它跟随设置里的「识别出字之后」，
     * 开着就先填字让你改，关掉就说完即发（见下方 rememberVoiceInput）。
     *
     * [draft] 是从对话页带过来的待改文字 —— 录音还没发出去时按了键盘按钮，
     * 那句识别结果就落在这儿，用户接着改。空串表示没有草稿
     * （直接按键盘按钮进来），这一页从空开始。
     *
     * [rewriteIndex] 非 null 表示这次是**编辑重发**：进来的是某条已经发过的提问
     * （[draft] 就是它的原文），发送时要把那条及其之后的全部内容作废重来，
     * 而不是当成一句新话追加进去。空串草稿在这儿不成立，所以两件事不会混。
     * ⚠️ 2.1 起不限于「最新那一问」：任意一条用户消息都能编辑重发，
     * 后果警告（后面会删掉几条）由 ChatScreen 的弹窗先给过。
     */
    data class Chat(
        val conversationId: String,
        val draft: String = "",
        val rewriteIndex: Int? = null,
    ) : InputTarget

    /**
     * 「自己说一句」：把想要的角色描述出来。
     *
     * 提交之后**不在这里导航**，只把文字交给 `ChatEngine.personaDraft` ——
     * 这一页离开时那个 `onDispose` 兜底只能写数据、不能导航（那里 navigate 是未定义行为）。
     * 往前去等待页的那一步由新建页观察到草稿之后发起，见 [ChatEngine.personaDraft]。
     */
    data object PersonaDescription : InputTarget

    /** 预设详情页里改某一格。[fieldKey] 对应 `PresetField.key`。 */
    data class PresetFieldEdit(val presetIndex: Int, val fieldKey: String) : InputTarget

    /**
     * 改已有角色的一个**短字段**（名字 / 简介 / 开场白）。
     *
     * 只有这三格走这里：六块里的其余五块是大段文字，在这块表上敲不现实，
     * 它们只在手机那一页改（见 `PersonaDetailScreen`）。
     *
     * 名字叫 `PersonaFieldEdit` 而不是 `PersonaField`，是为了不和
     * `data.PersonaField` 那个枚举撞名 —— 它就在上面几行，撞了以后
     * 这里每一处都得写全限定名。
     */
    data class PersonaFieldEdit(val personaId: String, val field: PersonaField) : InputTarget
}

/**
 * 手表上的文字输入 —— **不再有内联输入框**，全部走系统的全屏输入界面。
 *
 * ## 为什么整条换掉（2.001）
 *
 * 2.0 之前这里是 Compose `BasicTextField`，在三星 HoneyBoard 上「打进去的字不刷新」。
 * 1.987~1.991 试过三条修法（永远写回 / 三星不上 Send / 顶部回显条），**真机全部无效**，
 * 2.0 因此整条回滚、把问题挂成 GitHub issue #1。
 *
 * 结论是应用侧无解：问题出在 Compose 的 `InputConnection` 同步路径与 HoneyBoard 的
 * composing 行为之间，键盘是整屏接管的，连「回显」都没地方放。
 *
 * 现在改成 Google 为 Wear 推荐的 `ACTION_REMOTE_INPUT`：输入交给**系统自己的
 * 全屏输入 Activity**，应用只负责把结果拿回来。这条路上根本没有 Compose 的编辑控件，
 * 也就没有任何 IME 兼容问题 —— Keep Notes 走的就是这条路。
 *
 * ## 代价（用户已明确接受）
 *
 * 1. **输入不再内联**：点这一页的输入卡 → 系统输入界面盖上来 → 确认后才回到本页看结果。
 *    ⚠️ 2.33 起**不再自动拉起**（见下面「黑屏」一段），进页面看到的是那张「点这里开始输入」卡。
 * 2. **拿不到预填文本**：`RemoteInput` 协议不支持带初始值进去，改 Key 这类场景
 *    只能整段重输（原值仍显示在预览卡上，方便抄写/对照）。
 * 3. **「离开即提交」的意义变了**：以前它是唯一的提交路径（Gboard 的回车和发送箭头
 *    都是坏的），现在它只是**防误触兜底** —— 用户已经有一次明确的系统界面确认，
 *    真不想发就点「取消」。
 *
 * ## 交互（两段式）
 *
 * 进页面 → **点输入卡** → 系统输入界面 → 确认 → 回到本页看到文字 → 「发送 / 保存」或「取消」。
 * 对话目标在确认那一刻就直接发出（和语音识别完自动发同一套语义），
 * 设置类目标停在页面上等用户复核 —— Key 这种长串输错一位就得重来。
 *
 * 卡片本身就是「输入 / 重新输入」按钮：想改就再点一次。
 *
 * ## ⚠️ 2.33：为什么不再自动拉起（用户实测反馈）
 *
 * 2.001 的取舍是「进页面就把系统输入界面拉起来，少点一次是一次」。但用户 2026-11-01 反馈：
 * **进输入页唤起输入法时大概率黑屏，得返回再点一次输入框才能正常输入**。
 *
 * 机理：这一页拉起的是**两层独立的系统界面** —— 先是系统的 `RemoteInputActivity`
 * （「问点什么 / 表情 / 语音 / 键盘」选择页），再是输入法自己的全屏 Activity
 * （Gboard 的 `WearRemoteInputActivity`，手表上通常是三星/系统键盘）。
 * 两者都是**冷启动**的进程/窗口：在导航转场还没结束时就拉起，会先出现一帧还没画好的
 * 黑色窗口；等用户退回来再点一次时，进程已经是热的，就正常了。
 *
 * 修法（用户选定 A）：**去掉自动拉起，只保留「点输入卡」这一条**。这条路径天然发生在
 * 页面已经稳定、用户主动点击之后，也就是原本「返回再点一次」能成功的那条路。
 * 代价是每次输入多一次点击 —— 换来的是「不再黑屏、不用退出去重来」。
 *
 * ⚠️ 不要为了「少一点一次」把自动拉起加回来；真要加，至少等到
 * `WindowInfo.isWindowFocused` 为真之后再延迟 300ms（但这仍挡不住键盘冷启动）。
 *
 * ## ⚠️ 2.384：华为鸿蒙手表一唤输入框就闪退
 *
 * 用户反馈（`HUAWEI WATCH 4`，鸿蒙 4 + 安卓兼容层跑的 APK，不是 Wear OS 原生）。
 * 两个问题叠在一起：
 *
 * 1. **这条 Intent 在鸿蒙上没有实现方**。`ACTION_REMOTE_INPUT` 是 Google 为 Wear 定的
 *    约定，接它的只有带 GMS 的系统输入界面。鸿蒙手表没有，`startActivity` 抛
 *    `ActivityNotFoundException`（这里原来靠 `runCatching` 兜住了）。
 * 2. **兜住之后自己崩**：旧代码在 catch 分支里紧接着 `focusRequester.requestFocus()`，
 *    而那个 `FocusRequester` 还没绑到任何输入控件上 —— 抛
 *    `IllegalStateException: FocusRequester is not initialized`，闪退就发生在这儿。
 *    三星/谷歌设备上这条路永远走不到，所以从 2.001 到 2.383 一直没人发现。
 *
 * 现在的做法：
 *  * 发 Intent 前 `resolveActivity` **先探一下**，没人接就直接走内置输入框，不再靠异常兜；
 *  * 内置输入框从 Compose `BasicTextField` 换成**平台 `EditText`**（`AndroidView`）。
 *    兼容层保证的是标准控件这条路径，Compose 的输入桥接不在保证范围内；
 *  * 焦点/键盘由 `EditText` 自己在 `post {}` 里要，不再经过 `FocusRequester`。
 *
 * ## 2.385：「粘贴」按钮 —— 唯一能把外部文字带进来的通道
 *
 * 上面第 2 条代价（拿不到预填文本）在 2.384 之前一直是死的：改 Key 要整段重输、
 * 编辑重发要整句重打。用户实测过两条最直觉的绕路，**都不成立**：
 *  * 系统输入界面的键盘页长按呼不出粘贴（Gboard 手表版与三星键盘都一样，
 *    那是 Google 的 Activity，我们加不了控件、也改不了它的编辑行为）；
 *  * `RemoteInput` 协议里没有「初始文本」字段，API 层面带不进去。
 *
 * 剩下能做的只有一条：**在我们自己的页面上把剪贴板内容填进 `text`**。
 * 于是操作行多了一颗剪贴板图标（对话页长按消息「复制」是剪贴板唯一的来源）。
 *
 * ⚠️ 三个刻意的取舍，别改：
 *
 * 1. **不预读剪贴板**。按钮不做「有内容才亮」的置灰逻辑 —— 那需要在组合期读一次
 *    `primaryClip`，而 Android 12 起**读一次就弹一次系统提示**，用户还没点，
 *    系统已经替他播报了一条「已粘贴」。所以按钮永远可点，点了才读，读空了给红字。
 * 2. **只认 `Item.text`，不做 `coerceToText`**。后者的语义是「尽力给出一段文字」，
 *    对图片 / 文件 URI 会返回 `uri.toString()` —— 看着像粘贴成功，发出去是一串路径。
 * 3. **粘贴后不自动发送**。这一页的规矩本来就是「看清楚再按发送」，粘贴只是把
 *    内容摆到用户面前；对话目标下自动发等于替用户按了发送键。
 *
 * ⚠️ 另外自加一条成功提示（`pasted`），和 `hint` 分两个变量：`hint` 是错误红，
 * 「已粘贴 12 字」不是错误，用红色画会让人以为粘坏了。
 *
 * 「编辑重发取回原文」**没有做**。2026-11-21 在真机同尺寸的模拟器（480×480@340dpi，
 * Gboard 手表版）上把三条路都试过了：
 *
 *  * **`setChoices()` 不通**。把原文作为唯一候选传进去，候选**确实会显示** ——
 *    系统输入界面（`RemoteInputActivity`）底部多出一张写着原文的卡片。但点它是
 *    **直接提交**：界面立刻关闭、消息当场发出去，根本没有「填进输入框让你改」这一步。
 *    那等于「一键重发原文」，改不了字，没有意义。所以我们**不传 choices** ——
 *    传了只会多一个诱导误触的入口。
 *  * **系统输入界面里没有粘贴入口**。Gboard 手表版的键盘页没有剪贴板键，
 *    在输入区上长按只出光标手柄，不出「复制 / 粘贴 / 全选」浮条。
 *    （那是 Google 的 Activity，我们加不了控件，也改不了它的编辑行为。）
 *  * **剪贴板为空时不崩**：`primaryClip` 为 null，走红字提示。
 *
 * 结论：能在应用侧做的只有「把剪贴板填进本页」这一件事，别的路都堵死了。
 */
@Composable
fun InputScreen(target: InputTarget, onDone: () -> Unit) {
    val settings by ChatEngine.settings.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    /**
     * 当前默认输入法的 id，**只在降级到内置输入框时才显示**。
     *
     * 2.384 加这个是为了对付「没有设备、只有用户口述闪退」的情况：鸿蒙手表上到底是哪家的
     * 输入法在接这条路，我们猜不出来，让用户截一张图就够了。正常设备上永远看不到它。
     */
    val imeId = remember {
        runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty()
    }

    val isChat = target is InputTarget.Chat

    val title = when (target) {
        // 全名而不是「API Key」：语音那一侧也有 Key，进来只看这一行得能分清是哪一套。
        InputTarget.ApiKey -> "DeepSeek API Key"
        InputTarget.SystemPrompt -> "系统提示词"
        // 三格都带「识别」二字：这一页上还有 DeepSeek 的 Key 和讯飞的 Key，
        // 只说「接口地址」「Key」在手表这一条窄标题上分不出是哪一套。
        InputTarget.AsrUrl -> "识别接口地址"
        InputTarget.AsrKey -> "识别接口 Key"
        InputTarget.AsrModel -> "识别模型名"
        InputTarget.XfyAppId -> "讯飞 AppID"
        InputTarget.XfyApiKey -> "讯飞 APIKey"
        InputTarget.XfyApiSecret -> "讯飞 APISecret"
        // 「问点什么」是主动进来的（对话页那个键盘按钮），「改这句」是长按某条提问来的。
        // 两件事的动作不同，标题也该不同 —— 否则用户看不出这次点「发送」会不会覆盖旧内容。
        is InputTarget.Chat -> if (target.rewriteIndex != null) "改这句重发" else "问点什么"
        InputTarget.PersonaDescription -> "想要什么样的人"
        // 标题直接用这一行的字段名（「称呼」「背景」…），用户改的时候一眼知道在改哪一项
        is InputTarget.PresetFieldEdit -> target.field()?.label ?: "改一改"
        // 同样用字段名当标题：从详情页点进来时，用户刚看到的就是这几个字
        is InputTarget.PersonaFieldEdit -> when (target.field) {
            PersonaField.NAME -> "角色名"
            PersonaField.TAGLINE -> "一句简介"
            PersonaField.GREETING -> "开场白"
        }
    }
    val placeholder = when (target) {
        InputTarget.ApiKey -> "sk-…"
        InputTarget.SystemPrompt -> "留空表示不加设定"
        // 地址要写全：这一格填什么就直接 POST 什么，App 不会帮你补 /v1/audio/transcriptions
        // 那一段（各家路径不一样）。占位符里给个完整样例，省得用户只填主机名然后收 404。
        InputTarget.AsrUrl -> "https://…/v1/audio/transcriptions"
        // 「可留空」必须写出来：本机跑的服务通常不鉴权，而「Key」两个字会让人以为必填
        InputTarget.AsrKey -> "可留空"
        InputTarget.AsrModel -> "FunAudioLLM/SenseVoiceSmall"
        // 讯飞控制台里三样都是十六进制串，长度固定，写出来省得用户怀疑自己抄错了
        InputTarget.XfyAppId -> "8 位十六进制"
        InputTarget.XfyApiKey -> "32 位十六进制"
        InputTarget.XfyApiSecret -> "32 位十六进制"
        is InputTarget.Chat -> "点这里开始输入"
        InputTarget.PersonaDescription -> "比如：一个嘴硬心软的剑修理匠"
        is InputTarget.PresetFieldEdit -> target.field()?.placeholder ?: "可以留空"
        // 长度上限写出来，用户才知道为什么会被截断（手表列表的标题位就这么宽）
        is InputTarget.PersonaFieldEdit -> when (target.field) {
            PersonaField.NAME -> "不超过 6 个字"
            PersonaField.TAGLINE -> "不超过 12 个字"
            PersonaField.GREETING -> "TA 进来说的第一句话"
        }
    }
    // 「生成」而不是「保存」：这一格按下去换来的是一次造人，不是一个存下来的设置项。
    val confirmLabel = when (target) {
        is InputTarget.Chat -> "发送"
        InputTarget.PersonaDescription -> "生成"
        else -> "保存"
    }

    /**
     * 当前内容。
     *
     * ⚠️ 这里**不再需要光标**：文字只在系统输入界面里编辑，本页只负责显示和交付。
     * 所以从 `TextFieldValue` 退回裸 `String` —— 留着那个类型只会让人以为这儿还能编辑。
     */
    var text by remember(target) {
        mutableStateOf(
            when (target) {
                InputTarget.ApiKey -> settings.apiKey
                InputTarget.SystemPrompt -> settings.systemPrompt
                InputTarget.AsrUrl -> settings.asrUrl
                InputTarget.AsrKey -> settings.asrKey
                InputTarget.AsrModel -> settings.asrModel
                InputTarget.XfyAppId -> settings.xfyAppId
                InputTarget.XfyApiKey -> settings.xfyApiKey
                InputTarget.XfyApiSecret -> settings.xfyApiSecret
                // 带草稿进来（录音还没发就按了键盘按钮）就先填上，用户接着改就是；
                // 没草稿则是空的，跟以前完全一样
                is InputTarget.Chat -> target.draft
                // 「自己说一句」永远是空：这一句是从零开始想，没有可继承的旧值
                InputTarget.PersonaDescription -> ""
                // 预设那几格从页面级草稿里取，用户之前改过什么就接着改什么
                is InputTarget.PresetFieldEdit -> ChatEngine.presetDraft.value
                    ?.takeIf { it.presetIndex == target.presetIndex }
                    ?.valueOf(target.fieldKey)
                    .orEmpty()

                is InputTarget.PersonaFieldEdit -> when (target.field) {
                    PersonaField.NAME -> ChatEngine.findPersona(target.personaId)?.name
                    PersonaField.TAGLINE -> ChatEngine.findPersona(target.personaId)?.tagline
                    PersonaField.GREETING -> ChatEngine.findPersona(target.personaId)?.greeting
                }.orEmpty()
            },
        )
    }

    /** 已经提交过一次就别再自动提交（成功路径会把这面旗立起来）。 */
    var submitted by remember { mutableStateOf(false) }

    /** 本地提示（识别失败之类）。 */
    var hint by remember { mutableStateOf<String?>(null) }

    /**
     * 粘贴成功的回执（「已粘贴 12 字」）。
     *
     * 和 [hint] 分成两个变量，因为状态行只有一条位置、但有三种语气：
     * 错误（红）、成功（中性）、常态说明（中性）。合成一个变量就得在里面塞颜色，
     * 那是把表现层的东西混进状态里。
     *
     * 不设自动消失的定时器：这条回执一直留到用户下一次动作为止（再点卡片、
     * 再粘一次、开始说话）。加个 `delay` 反而要在离开页面时取消协程，不值。
     */
    var pasted by remember { mutableStateOf<String?>(null) }

    /**
     * 系统输入界面拉不起来时置 true，退回内联输入。
     *
     * 理论上 Wear OS 一定有这个 Activity（`ACTION_REMOTE_INPUT` 从 Wear 1.0 就在），
     * 但这里必须留退路：拉不起来的话用户会面对一张点不出任何反应的卡片，那比
     * 「三星上看得见看不见」糟糕得多。降级路径用的是 2.0 那套内联实现。
     */
    var inlineFallback by remember { mutableStateOf(false) }

    /** 把内容写进对应的目标（发消息 / 存 Key / 存提示词 / 存识别配置），不碰导航。 */
    fun applyTarget(value: String) {
        when (target) {
            InputTarget.ApiKey -> ChatEngine.settings.setApiKey(value)
            InputTarget.SystemPrompt -> ChatEngine.settings.setSystemPrompt(value)
            InputTarget.AsrUrl -> ChatEngine.settings.setAsrUrl(value)
            InputTarget.AsrKey -> ChatEngine.settings.setAsrKey(value)
            InputTarget.AsrModel -> ChatEngine.settings.setAsrModel(value)
            InputTarget.XfyAppId -> ChatEngine.settings.setXfyAppId(value)
            InputTarget.XfyApiKey -> ChatEngine.settings.setXfyApiKey(value)
            InputTarget.XfyApiSecret -> ChatEngine.settings.setXfyApiSecret(value)
            // 编辑重发走的是另一条路：不是往下追加，而是把这条提问及其之后的内容
            // 一起作废再重来（ChatEngine.rewrite 里有理由）。
            is InputTarget.Chat -> {
                val index = target.rewriteIndex
                if (index != null) {
                    ChatEngine.rewrite(target.conversationId, index, value)
                } else {
                    ChatEngine.send(target.conversationId, value)
                }
            }

            // 只落到草稿里，导航由新建页接力 —— 理由见 InputTarget.PersonaDescription
            InputTarget.PersonaDescription -> ChatEngine.setPersonaDraft(value)

            is InputTarget.PresetFieldEdit ->
                ChatEngine.updatePresetDraft { it.with(target.fieldKey, value) }

            is InputTarget.PersonaFieldEdit ->
                ChatEngine.updatePersonaField(target.personaId, target.field, value)
        }
    }

    /**
     * 提交。raw 缺省取当前内容。
     */
    fun submit(raw: String = text) {
        val value = raw.replace('\n', ' ').trim()
        // 空值一律不提交 —— 只有一个例外：改预设的某一格时，**清空就是「这一项不要了」**。
        // 拼生成描述时空白字段本来就会被略过，所以空串在这一处是有意义的输入，
        // 不能被当成「什么都没输入」挡回去（否则预设自带的默认值永远删不掉）。
        //
        // 角色的短字段（名字 / 简介 / 开场白）**不吃这个例外**：这一页的规矩是
        // 「离开 = 提交」，而离开时框里是空的最常见的成因就是手滑 ——
        // 让那一下顺手把简介或开场白抹掉，代价比「手表上清不掉」大得多。
        if (value.isEmpty() && target !is InputTarget.PresetFieldEdit) return
        submitted = true
        applyTarget(value)
        keyboard?.hide()
        onDone()
    }

    /**
     * 把剪贴板里的文字填进来。
     *
     * 这是全页**唯一**能把页外内容带进 [text] 的入口：系统输入界面从空开始（协议没有
     * 初始值字段），而它自己的键盘页又不给粘贴入口，所以只能在这儿补。
     *
     * 取不到内容的每种情况都收敛成「剪贴板里没有文字」一句话：剪贴板为空、
     * 第一项不是文本（图片 / URI / Intent）、系统服务拿不到 —— 对用户来说都是
     * 同一个动作没成，分五条文案只会让他更不知道该干什么。
     *
     * `runCatching` 兜的不是我们自己算错，是 `primaryClip` 这条跨进程调用：
     * 有些定制系统在剪贴板被隐私开关关掉时会直接抛。这里绝不能让一次点击把页面搞崩。
     */
    fun pasteFromClipboard() {
        val fromClip = runCatching {
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
            if (clip == null || clip.itemCount == 0) {
                null
            } else {
                // 只要 text。`coerceToText` 会把 uri.toString() 也当成文字返回，
                // 那等于把「/storage/emulated/0/…jpg」当成一句话发出去
                clip.getItemAt(0).text?.toString()
            }
        }.getOrNull()

        // 换行压成空格：整条发送链（submit / 系统界面回传 / 语音）都是这么处理的，
        // 粘贴不该是唯一的例外 —— 否则预览卡上一行、发出去还有换行，看着像两件事
        val value = fromClip?.replace('\n', ' ')?.trim().orEmpty()
        if (value.isEmpty()) {
            pasted = null
            hint = "剪贴板里没有文字"
            return
        }

        text = value
        hint = null
        // 报字数而不是「已粘贴」：长文本从手机复制过来时，用户靠这个数确认是不是整段
        pasted = "已粘贴 ${value.length} 字"
    }

    /**
     * 系统输入界面的回传。
     *
     * 拿到文字后的处理分两种：
     *  * 对话目标本来就是「说完就发」，直接 submit —— 用户在系统界面按的那一下确认，
     *    和语音识别完自动发是同一套语义；
     *  * 设置类目标先填回本页让用户看一眼再点保存。
     */
    val remoteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        // 刻意不判 resultCode：有实现即使确认了也不置 RESULT_OK，只把 data 带回来。
        // 「有没有拿到字」用文字本身判断最靠得住。
        val got = result.data
            ?.let { RemoteInput.getResultsFromIntent(it) }
            ?.getCharSequence(REMOTE_INPUT_KEY)
            ?.toString()
            ?.replace('\n', ' ')
            ?.trim()
            .orEmpty()
        // 取消（没拿到字）就停在本页。用户可以再点卡片重来，或者直接取消离开。
        if (got.isEmpty()) return@rememberLauncherForActivityResult
        text = got
        if (isChat) submit(got)
    }

    /**
     * 系统输入界面拉不起来时切到内置输入框。
     *
     * ⚠️ 2.384：这里**不能**顺手 `requestFocus()`。以前那版在 `runCatching` 兜住
     * `ActivityNotFoundException` 之后，紧接着就对一个还没进组合的 `FocusRequester`
     * 要焦点 —— 那一下抛 `IllegalStateException: FocusRequester is not initialized`，
     * 直接崩在主线程，表现就是「一点输入卡就闪退」。
     * 焦点现在由 EditText 自己在 `post {}` 里要（见下方 `AndroidView`），不经过 Compose。
     */
    fun useInlineInput() {
        inlineFallback = true
    }

    /** 拉起系统输入界面；拉不起来就降级成内联输入。 */
    fun launchRemoteInput() {
        // 用户要自己重打了，上一条「已粘贴 N 字」的回执就该退场；留着会让状态行
        // 说一件已经过去的事
        pasted = null
        hint = null
        // ⚠️ `INPUT_ACTION_TYPE` 这个 extra 是必需的，不是可选项。
        // 不传它，Gboard 的输入界面不知道该把右下角那颗键画成「发送」还是「换行」，
        // 表现是：字能打出来、点了键也清空，但**结果不回传**，页面停在原地。
        // 模拟器实测就卡在这里。取值见 WearableRemoteInputExtender 的反编译结果：
        //   0=SEND 1=SEARCH 2=DONE 3=GO
        // 对话是「发送」，设置类是「保存」，各自对上。
        val actionType = if (isChat) INPUT_ACTION_SEND else INPUT_ACTION_DONE
        val input = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel(title)
            .addExtras(
                Bundle().apply {
                    putInt(EXTRA_INPUT_ACTION_TYPE, actionType)
                },
            )
            .build()
        val intent = Intent(ACTION_REMOTE_INPUT).apply {
            putExtra(EXTRA_REMOTE_INPUTS, arrayOf(input))
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_CONFIRM_LABEL, confirmLabel)
        }

        // ⚠️ 2.384：**先问系统有没有人能接，再决定发不发**。
        // 这条 Intent 是 Google 在 Wear 上定的约定，实现它的只有带 GMS 的那套系统输入界面
        // （`com.google.android.wearable.app` 里的 RemoteInputActivity）。
        // 华为鸿蒙手表的安卓兼容层没有它 —— 在那边要么没人接、要么接下之后不认这套协议。
        // 提前问一句，用户看到的才是「直接给个能打字的框」，而不是点下去一闪。
        //
        // 包可见性：`resolveActivity` 在 API 30+ 受 `<queries>` 限制，manifest 里必须
        // 声明这个 action（已加），否则在正经 Wear OS 机器上也会返回 null、白白降级。
        val canResolve = runCatching {
            context.packageManager.resolveActivity(intent, 0) != null
        }.getOrDefault(false)
        if (!canResolve) {
            useInlineInput()
            return
        }

        if (runCatching { remoteLauncher.launch(intent) }.isFailure) useInlineInput()
    }

    /**
     * 这一页的麦克风：**说完先出字、你改完再发**，和对话页那支刻意不一样。
     *
     * 差别来自语境：用户已经站在编辑页上，识别错字是常态（「骁龙8gen3」听成「8阵3」），
     * 这一页本来就给了改字的机会，不如先用上。
     */
    val voice = rememberVoiceInput(
        onResult = { spoken ->
            text = spoken
            pasted = null
        },
        onMessage = { message -> hint = message },
        // 边说边把识别到的字填进来：识别得对不对，当场就能看出来
        onPartial = { partial ->
            text = partial
            // 语音一开始写 text，粘贴那条回执说的内容就不在了
            pasted = null
        },
    )

    // ---------------------------------------------------------------- 提交兜底
    //
    // ⚠️ 2.001：提交路径现在是**明确的**（系统界面确认 → 本页按钮），这套兜底的意义
    // 从「唯一的提交方式」降级成「防误触兜底」：在手表这块屏上，边缘滑动很容易被误触，
    // 用户敲完一段话却因为手一滑丢掉，比多存一条更难受。
    //
    // 所以语义保持不变：**有内容、没提交，离开就交出去**。想放弃必须点「取消」
    // （它先把 submitted 立起来，跳过下面两道兜底），或者把内容清空。
    BackHandler(enabled = !submitted && text.isNotBlank()) { submit() }

    // 再兜一层：SwipeDismissableNavHost 的边缘滑动在部分系统上不走 BackHandler。
    // 只写数据、不做导航 —— onDispose 阶段再 popBackStack 是未定义行为。
    DisposableEffect(target) {
        onDispose {
            // 这里读 text 而不是某个快照值：onDispose 只在离开这一页时跑一次，
            // 而 DisposableEffect 的 key 是 target、中途不会重建 —— 任何在组合期
            // 捕获下来的字符串都会是「刚进页面时」的旧值。
            if (!submitted && text.isNotBlank()) {
                submitted = true
                applyTarget(text.trim())
            }
        }
    }

    // 这一页按官方「滚动应用布局」做成可滚的：输入卡 + 状态行 + 操作行三个元素
    // 竖排在一个 ScalingLazyColumn 里。此前是固定 Column —— 预览文本一长
    // （系统提示词这种 119 字的），卡片被撑高，「保存/取消」那行就被顶出圆屏下沿，
    // 按钮只露一半（2.1.1 用户截图）。官方对这类「内容可能超高」的页的答案就是
    // 滚动布局：内容按顺序滚，「按钮列表」排在内容末尾、天然跟着进来。
    //
    // ⚠️ ScreenScaffold 的 scrollState + ScalingLazyColumn 的 autoCentering 组合：
    //   * autoCentering = null + 顶部/底部 GapItem：内容少时不强推到圆心，
    //     首屏和旧版 Column 的观感一致；内容多时能滚到底、按钮完整可点。
    //   * 滚动指示器（ScrollIndicator）交给 ScreenScaffold 的槽，滚起来才出现。
    val scrollState = rememberScalingLazyListState()
    ScreenScaffold(
        scrollState = scrollState,
        scrollIndicator = { ScrollIndicator(state = scrollState) },
    ) { contentPadding ->
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            state = scrollState,
            autoCentering = null,
            contentPadding = PaddingValues(top = 0.dp, bottom = 28.dp),
        ) {
            // 顶部留白：避开时间胶囊。ScreenScaffold 的 contentPadding 已含
            // 顶部 10% 屏高，这里只是给首项一点呼吸（旧版 Column 的 8dp 行距等价物）。
            item(key = "top_gap") { GapItem(4.dp) }

            item(key = "input") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Card(
                        // 这张卡就是「重新输入」：本页没有可编辑的输入框，想改只能回系统界面。
                        onClick = { launchRemoteInput() },
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        // 下面那段平台 EditText 用：factory 不是 @Composable，取不到 MaterialTheme
                        val scheme = MaterialTheme.colorScheme
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (inlineFallback) {
                                // ⚠️ 2.384：从 Compose 的 BasicTextField 换成**平台 EditText**。
                                //
                                // 2.001 之所以整条换掉内联输入框，是因为 Compose 的 InputConnection
                                // 和某些输入法（三星 HoneyBoard）对不上。鸿蒙手表的安卓兼容层更极端：
                                // 它只保证「标准 Android 控件 + 系统输入法」这条路能用，Compose
                                // 自己那套编辑/输入法桥接是应用侧的私货，兼容层没义务照顾它。
                                // 所以降级路径上别再赌 Compose 的输入控件。
                                //
                                // 语义和 2.0 保持一致：换行压成空格（手表上没有多行的用法）。
                                val applyInput: (String) -> Unit = { raw ->
                                    text = raw.replace('\n', ' ')
                                }
                                // 在建 view 之前先取出来：`apply` 里面 `text` 指的是
                                // EditText 自己的 text，不是这一页的 state（同名不同物）
                                val initialText = text
                                AndroidView(
                                    modifier = Modifier.fillMaxWidth(),
                                    factory = { ctx ->
                                        EditText(ctx).apply {
                                            background = null
                                            setPadding(0, 0, 0, 0)
                                            // 不设 singleLine：设了以后长内容只能横向滚，
                                            // 我们要的是在这张卡里换行显示、最多三行
                                            maxLines = 3
                                            inputType = InputType.TYPE_CLASS_TEXT or
                                                InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                            imeOptions = if (isChat) {
                                                EditorInfo.IME_ACTION_SEND
                                            } else {
                                                EditorInfo.IME_ACTION_DONE
                                            }
                                            // 平台控件要的是 ARGB int，Compose 的 Color 是值类，得转一下
                                            setTextColor(scheme.onSurface.toArgb())
                                            setHintTextColor(scheme.onSurfaceVariant.toArgb())
                                            hint = placeholder
                                            textSize = 16f
                                            setText(initialText)
                                            setSelection(this.text.length)
                                            addTextChangedListener(object : TextWatcher {
                                                override fun beforeTextChanged(
                                                    s: CharSequence?,
                                                    start: Int,
                                                    count: Int,
                                                    after: Int,
                                                ) = Unit

                                                override fun onTextChanged(
                                                    s: CharSequence?,
                                                    start: Int,
                                                    before: Int,
                                                    count: Int,
                                                ) = Unit

                                                override fun afterTextChanged(s: Editable?) {
                                                    applyInput(s?.toString().orEmpty())
                                                }
                                            })
                                            setOnEditorActionListener { _, _, _ ->
                                                submit()
                                                true
                                            }
                                            // 焦点和键盘都在这儿要 —— 用户刚点过的就是这张卡，
                                            // 进来直接能打字，别让他再点一次框。
                                            // post：等它真正 attach 到窗口，早了 showSoftInput 无效。
                                            post {
                                                requestFocus()
                                                ctx.getSystemService(InputMethodManager::class.java)
                                                    ?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                                            }
                                        }
                                    },
                                    update = { view ->
                                        // 只在外部内容变了才回写：每敲一个字都 setText 会互相打架、光标乱跳
                                        if (view.text.toString() != text) {
                                            view.setText(text)
                                            view.setSelection(view.text.length)
                                        }
                                    },
                                )
                            } else {
                                // 只读预览。⚠️ 不设 maxLines：这块屏上长内容宁可撑高一点，
                                // 也别把用户刚确认的那句话截掉一半 —— 他就是要复核它。
                                // 整页现在可滚，卡片撑高不再挤走按钮。
                                Text(
                                    text = text.ifEmpty { placeholder },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (text.isEmpty()) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    FilledTonalIconButton(
                        onClick = {
                            if (voice.phase == VoicePhase.RECORDING) voice.stop() else voice.start()
                        },
                        // tonal 而不是主色填充（2.385 改）：操作行那颗「发送」已经是本页
                        // 唯一的主动作。麦克风原先也是主色，屏上就有两个同样亮的圆在抢主次，
                        // 用户第一眼分不出哪颗是把话发出去。语音只是「另一种填字方式」，
                        // 降一档正好；对话页那颗麦克风本来也是 tonal，两页终于一致了。
                        //
                        // 上传识别中再点没有意义（取消不了已经发出去的那次请求），
                        // 与其让它看起来能点、点了没反应，不如明确置灰
                        enabled = voice.phase != VoicePhase.TRANSCRIBING,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (voice.phase == VoicePhase.RECORDING) {
                                AppIcons.Stop
                            } else {
                                AppIcons.Mic
                            },
                            contentDescription = if (voice.phase == VoicePhase.RECORDING) {
                                "结束录音并识别"
                            } else {
                                "语音输入"
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            item(key = "status") {
                // 一行状态说明，四种情况按优先级：
                //  * 本地提示（识别失败、剪贴板是空的）—— 红字，必须被看见；
                //  * 粘贴成功 —— 中性色（它不是错误），顺带报字数；
                //  * 语音在跑 —— 见下面「为什么挪到这儿」；
                //  * 系统界面拉不起来 / 常态。
                val statusLine = hint ?: pasted ?: when {
                    // 操作行改成纯图标之后，这两个状态就没地方写了
                    // （原先写在发送键的文字上：识别中 / 聆听中）。挪到这一行 ——
                    // 这一行本来就承担「现在到底在干什么」。删掉它的话，用户说话时
                    // 界面会一动不动，看起来像点了没反应。
                    voice.phase == VoicePhase.TRANSCRIBING -> "正在识别…"
                    voice.listening -> "正在听…"
                    // 顺手把默认输入法 id 摆出来：鸿蒙手表上到底是谁在接这条路，
                    // 让用户截一张图就够，省得为了一个字段反复来回问
                    inlineFallback -> if (imeId.isBlank()) {
                        "系统输入界面不可用，已切换为直接输入"
                    } else {
                        "系统输入界面不可用，已切换为直接输入\n输入法：$imeId"
                    }
                    else -> "点上方卡片可以修改"
                }
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hint != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    textAlign = TextAlign.Center,
                )
            }

            item(key = "actions") {
                // ★ M3E 的 ButtonGroup + **纯图标**。
                //
                // 为什么是 ButtonGroup：M3E 里「一排按钮」有专门的组件，按下时被按的
                // 那颗长胖、邻居被挤窄（`animateWidth` 就是这套手势），整组总宽不变。
                // 官方 UX 建议一组最多 3 颗 —— 这里正好 3 颗。
                //
                // 为什么全换成图标：这一行只有 200dp 出头（384px 屏上只有 173dp），
                // 三颗带字的按钮要抢同一块地方，字一挤就是省略号。图标不吃宽度、
                // 也不用为「识别中」这种三字状态预留余量，三颗等宽反而更稳、更干净。
                // 代价是丢了文字标签的直白 —— 三个形状（纸飞机 / 剪贴板 / 叉）都是
                // 通用符号，contentDescription 兜住无障碍。
                //
                // ⚠️ 语音那两个状态（识别中 / 聆听中）原先写在发送键的文字上，
                // 改成图标后没地方写了，已挪到上面状态行（见 item(key = "status")）。
                // 别让它俩悄悄消失 —— 用户会以为点了没反应。
                //
                // 实测（480×480@340dpi = 226dp）：每颗 **54×52dp**，宽高接近相等
                // ⇒ 渲染成圆，不是胶囊。这是正常的：组内可用宽度被
                // `ButtonGroupDefaults.fullWidthPaddings()` 的横向内边距收窄，
                // 三颗等分之后就接近正方形。整组居中、左右各留约 14dp。
                // 想要「宽胶囊」得把组的 contentPadding 压到 0 —— 但图标按钮拉成
                // 扁椭圆反而更难看，所以停在这里。3 颗也是官方上限，别再往里加。
                val sendInteraction = remember { MutableInteractionSource() }
                val pasteInteraction = remember { MutableInteractionSource() }
                val cancelInteraction = remember { MutableInteractionSource() }
                ButtonGroup(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 官方「元素之间」间距 4dp 的档位；再给操作行留出
                        // 与状态的呼吸空间，滚动到底时按钮完整落在圆内
                        // （ScalingLazyColumn 的 contentPadding.bottom 再兜一层）。
                        .padding(top = 4.dp),
                ) {
                    Button(
                        onClick = { submit() },
                        // 三颗等宽：没有文字要放，就没有「谁该更宽」的理由。
                        // 权重显式写 1f 而不是省略 —— 省略时宽度依赖组内的默认分配，
                        // 以后往组里加一颗就全乱了
                        modifier = Modifier
                            .weight(1f)
                            .animateWidth(sendInteraction),
                        interactionSource = sendInteraction,
                    ) {
                        // 组里按钮的内容槽是 RowScope，要自己居中 —— 官方 ButtonGroup
                        // 示例就是 Box(fillMaxWidth) + Center 这么写的
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = AppIcons.Send,
                                contentDescription = "发送",
                                // 24dp：M3E 图标按钮里图标与容器的比例，18dp 在 52dp 高的
                                // 胶囊里偏小、像没填满
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Button(
                        onClick = { pasteFromClipboard() },
                        // 次级动作：同一族胶囊，但用 tonal 不用主色。层次靠颜色分，
                        // 不靠形状分 —— 形状分家正是上一版不像 M3E 的原因
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .animateWidth(pasteInteraction),
                        interactionSource = pasteInteraction,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = AppIcons.Paste,
                                contentDescription = "粘贴剪贴板",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Button(
                        // 取消 = 明确放弃：先把旗立起来，跳过 BackHandler/onDispose 两道
                        // 提交兜底 —— 否则「取消」也会把内容偷偷存进去，取消就名存实亡
                        onClick = {
                            submitted = true
                            onDone()
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .animateWidth(cancelInteraction),
                        interactionSource = cancelInteraction,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "取消",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 找到这次要改的那一行预设字段的定义。
 *
 * 标题、占位文案都从这儿来，不在导航参数里传一份 —— 传一份就多一个会和
 * `PersonaPresets` 对不上的地方。拿不到就返回 null，调用方各自有兜底文案。
 */
private fun InputTarget.PresetFieldEdit.field(): PresetField? =
    personaPresets().getOrNull(presetIndex)?.fields?.firstOrNull { it.key == fieldKey }

// ------------------------------------------------------------------ 系统输入界面的协议
//
// 为什么是「手抄协议」而不是加 `androidx.wear:wear-input` 依赖：
// 那个库只干一件事 —— 拼这几个字符串常量。为了 4 个字符串引入一个 aar，
// 在这台长期离线构建的机器上要额外解决依赖解析，不值。常量取值直接从
// wear-input 1.1.0 的 aar 里反编译核对过（`RemoteInputIntentHelper`）：
//   * ACTION_REMOTE_INPUT —— Intent 的 action
//   * EXTRA_REMOTE_INPUTS —— **RemoteInput 的数组**（不是 ArrayList）
//   * EXTRA_TITLE / EXTRA_CONFIRM_LABEL —— 系统界面上的标题与确认键
// 这三个是 Wear 平台的跨进程契约（命名空间还是 Wear 1.0 时代的
// `android.support.wearable`），不随 AndroidX 版本变。
private const val ACTION_REMOTE_INPUT = "android.support.wearable.input.action.REMOTE_INPUT"
private const val EXTRA_REMOTE_INPUTS = "android.support.wearable.input.extra.REMOTE_INPUTS"
private const val EXTRA_TITLE = "android.support.wearable.input.extra.TITLE"
private const val EXTRA_CONFIRM_LABEL = "android.support.wearable.input.extra.CONFIRM_LABEL"

/**
 * 输入法的「动作类型」。
 *
 * ⚠️ 这个 extra 挂在 **`RemoteInput` 自己的 extras** 上（`Builder.addExtras`），
 * 不是 Intent 上 —— 反编译 `WearableRemoteInputExtender.get()` 确认过。
 */
private const val EXTRA_INPUT_ACTION_TYPE = "android.support.wearable.input.extra.INPUT_ACTION_TYPE"

/** `INPUT_ACTION_TYPE` 的取值（同一份反编译结果）。 */
private const val INPUT_ACTION_SEND = 0
private const val INPUT_ACTION_DONE = 2

/** 结果回传用的 key，自己定；系统界面只负责原样带回来。 */
private const val REMOTE_INPUT_KEY = "whalechat.input"
