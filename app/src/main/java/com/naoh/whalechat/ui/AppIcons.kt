package com.naoh.whalechat.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 自绘的 Material Symbols 图标（标准 24×24 pathData）。
 *
 * 全应用只用到这几个图标，为它们引入 `material-icons-extended` 会白白撑大安装包，
 * 所以按需把 pathData 抄进来。`Icon` 会用 tint 覆盖这里的填充色，写黑色只是占位。
 */
object AppIcons {

    val Mic: ImageVector by lazy { vector("Mic", MIC) }
    val Keyboard: ImageVector by lazy { vector("Keyboard", KEYBOARD) }
    val Send: ImageVector by lazy { vector("Send", SEND) }
    val Stop: ImageVector by lazy { vector("Stop", STOP) }
    val Delete: ImageVector by lazy { vector("Delete", DELETE) }
    val Settings: ImageVector by lazy { vector("Settings", GEAR) }
    val Add: ImageVector by lazy { vector("Add", ADD) }
    val Check: ImageVector by lazy { vector("Check", CHECK) }
    val Back: ImageVector by lazy { vector("Back", BACK) }
    val Sparkle: ImageVector by lazy { vector("Sparkle", SPARKLE) }
    val Phone: ImageVector by lazy { vector("Phone", PHONE) }
    val Person: ImageVector by lazy { vector("Person", PERSON) }
    val Bubble: ImageVector by lazy { vector("Bubble", BUBBLE) }
    val Eye: ImageVector by lazy { vector("Eye", EYE) }
    val Paste: ImageVector by lazy { vector("Paste", PASTE) }
    val Bookmark: ImageVector by lazy { vector("Bookmark", BOOKMARK) }
    val Close: ImageVector by lazy { vector("Close", CLOSE) }

    private const val MIC =
        "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 " +
            "1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 " +
            "6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"

    private const val KEYBOARD =
        "M20,5L4,5c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 " +
            "2,-2L22,7c0,-1.1 -0.9,-2 -2,-2zM11,8h2v2h-2L11,8zM11,11h2v2h-2v-2zM8,8h2v2L8,10L8,8zM8,11h2v2L8,13v-2zM7,13L5,13v-2h2v2zM7,10L5,10L5,8h2v2zM16,17L8,17v-2h8v2zM16,13h-2v-2h2v2zM16,10h-2L14,8h2v2zM19,13h-2v-2h2v2zM19,10h-2L17,8h2v2z"

    private const val SEND = "M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z"

    private const val STOP = "M7,7h10c1.1,0 2,0.9 2,2v6c0,1.1 -0.9,2 -2,2L7,17c-1.1,0 -2,-0.9 -2,-2L5,9c0,-1.1 0.9,-2 2,-2z"

    private const val DELETE =
        "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2L18,7L6,7v12zM19,4h-3.5l-1,-1h-5l-1,1L5,4v2h14L19,4z"

    /** Material Symbols「settings」：经典齿轮，带中心圆孔 */
    private const val GEAR =
        "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 " +
            "0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81" +
            "c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29" +
            "L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 " +
            "4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22" +
            "l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 " +
            "0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32" +
            "c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 " +
            "3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z"

    private const val ADD = "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"

    private const val CHECK = "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"

    private const val BACK = "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z"

    private const val SPARKLE =
        "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z"

    /** Material Symbols「smartphone」：手机轮廓，用于「手机扫码导入」 */
    private const val PHONE =
        "M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99zM17,19H7V5h10v14z"

    /**
     * Material Symbols「person」：一个人形，用于「手机管理人设」。
     *
     * 和 [PHONE] 分开是必须的：设置页里两张「扫码」卡片上下紧挨着，
     * 只靠标题区分的话，扫一眼根本分不清哪张管凭证、哪张管人设。
     */
    private const val PERSON =
        "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4z" +
            "M12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"

    /**
     * Material Symbols「chat_bubble」：一个带小尾巴的对话气泡，用于「显示设置」。
     *
     * 这个入口管的三件事里，两件是「用量文字显不显示」、一件是「气泡上要不要写时间」,
     * 而**气泡是这里唯一有形状的东西** —— 用量是纯文字。选它当图标，
     * 是因为圆屏上图标本来就认不太出细节，用「看得见的东西」比用抽象符号好认。
     *
     * 原来那格是账户余额在用（余额卡现改用 [SPARKLE]，和 Key 卡同一族）。
     * 这里必须和 Key 卡的 [SPARKLE] 分开：两张卡隔着一段距离，形状一样但意思不同，
     * 扫一眼会分不清哪个管钱、哪个管观感。
     */
    private const val BUBBLE =
        "M20,2L4,2c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2L22,4c0,-1.1 -0.9,-2 -2,-2z"

    /**
     * Material Symbols「visibility」：一只眼睛，用于「显示设置」二级页头。
     *
     * 二级页的表头图标只在页内出现一次，跟外面那格 [BUBBLE] 不冲突；
     * 选它是因为这一页的三个开关都是「显示 / 不显示」，
     * 一只眼睛比一个气泡更能概括整页（气泡只代表了三个开关里的第一个）。
     */
    private const val EYE =
        "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 " +
            "-6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z" +
            "M12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z"

    /**
     * Material Symbols「content_paste」：一块带夹子的板子，用于输入页的「粘贴」。
     *
     * 这颗图标必须自己画：上一页的复制动作（聊天记录长按「复制」）没有对应图标，
     * 全应用这是第一处需要「剪贴板」这个概念的地方。`material-icons-extended`
     * 为它一个图标要带上整个包，不值。
     */
    private const val PASTE =
        "M19,2h-4.18C14.4,0.84 13.3,0 12,0c-1.3,0 -2.4,0.84 -2.82,2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 " +
            "0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM12,2c0.55,0 1,0.45 1,1s-0.45,1 " +
            "-1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM19,18H5V4h2v3h10V4h2v14z"

    /**
     * Material Symbols「bookmark」：一个书签页签，语义就是「把这条标下来留着」。
     *
     * 为什么用它而不是图钉：「钉住」在中文里会让人以为能取消钉住，
     * 而这一项的实际行为是「写进她的长期记忆」—— 书签比图钉更接近「记下来」。
     */
    private const val BOOKMARK =
        "M17,3L7,3c-1.1,0 -2,0.9 -2,2v16l7,-3 7,3L19,5c0,-1.1 -0.9,-2 -2,-2z"

    /**
     * Material Symbols「close」：一个叉，用于输入页的「取消」。
     *
     * 取消从文字按钮换成图标之后必须有一个叉：这一行三颗都是图标，
     * 只有它「什么都不是」才最容易被当成坏了。叉是这三颗里唯一不需要学的符号。
     */
    private const val CLOSE =
        "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 " +
            "19,17.59 13.41,12z"

    private fun vector(name: String, pathData: String): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = PathParser().parsePathString(pathData).toNodes(),
        fill = SolidColor(Color.Black),
    ).build()
}
