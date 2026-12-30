package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginBookData
import com.lifehub.pluginapi.PluginBookPage
import com.lifehub.pluginapi.PluginBookSticker
import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import com.lifehub.pluginapi.PluginMotionEdge
import com.lifehub.pluginapi.PluginMotionItem
import com.lifehub.pluginapi.PluginMotionLayout
import com.lifehub.pluginapi.PluginMotionShape
import com.lifehub.pluginapi.PluginMotionStyle
import com.lifehub.pluginapi.PluginMotionTone
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 《涂黑档案》（REDACTED 机制致敬版）：黑色悬疑侦探软木墙 + 3D 机密卷宗剧本杀引擎。
 *
 * - 每起案件由牛皮纸档案袋封面、精确案发时间线、4 名复古档案照嫌疑人、8 份涂黑机密笔录与 3 组硬核逻辑矛盾构成；
 * - 软木证据墙（NORMALIZED motionBoard）：可拆封黑条、自由拖动整理线索卡位置，点选两条已解密档案拉出红色毛线举证；
 * - 红线举证命中即拉起实线红线、盖上「证词击破」红章并触发当庭质证对白；误判扣除调查信用；
 * - 3D 机密卷宗（bookReader）：随时翻阅真实纸面质感的案发时间线、笔录与结案报告；
 * - 双人热点合作（LAN_2P）：探员 A/B 互斥解密权限，拆封、红线举证与指认均通过 LAN 实时同步。
 */
internal data class RedactedSuspect(
    val id: String,
    val name: String,
    val role: String,
    val alibiSummary: String,
    val portraitId: String = id,
) {
    val portraitAsset: String
        get() = "art/redacted/suspect_$portraitId.webp"
}

internal data class RedactedClue(
    val id: String,
    val code: String,
    val source: String,
    val redactedHint: String,
    val text: String,
    /** 双人非对称模式下归属探员：0 = 探员 A（房主），1 = 探员 B（搭档）。 */
    val ownerSide: Int,
) {
    val isEvidence: Boolean
        get() = code.startsWith("物证")
}

internal data class RedactedContradiction(
    val id: String,
    val clueA: String,
    val clueB: String,
    val title: String,
    val explanation: String,
    val confrontationLine: String,
    val implicatesSuspectId: String,
)

internal data class RedactedChoice(
    val id: String,
    val label: String,
)

internal data class RedactedCase(
    val id: String,
    val code: String,
    val title: String,
    val subtitle: String,
    val coverAsset: String,
    val briefing: String,
    val timeline: List<String>,
    val suspects: List<RedactedSuspect>,
    val clues: List<RedactedClue>,
    val contradictions: List<RedactedContradiction>,
    val culpritId: String,
    val methodOptions: List<RedactedChoice>,
    val correctMethodId: String,
    val motiveOptions: List<RedactedChoice>,
    val correctMotiveId: String,
    val truthSummary: String,
)

@Serializable
internal data class RedactedBoardState(
    val caseId: String,
    val revealedIds: List<String> = emptyList(),
    /** 已归档线索的归档者映射：clueId -> "A" / "B" / "单人"。 */
    val filedBy: Map<String, String> = emptyMap(),
    /** 双人真双盲模式下，通过限量「加密传真」共享给搭档查看的线索 ID 列表（每案最多 1 份）。 */
    val sharedClueIds: List<String> = emptyList(),
    /** 搭档信号灯：正在口头讨论并高亮提示的线索 ID。 */
    val pingedClueId: String? = null,
    /** 发出信号灯的探员方：0 = 探员 A，1 = 探员 B。 */
    val pingedBySide: Int? = null,
    /** 玩家亲手通过红线举证击破的矛盾 ID 列表。 */
    val provenContradictionIds: List<String> = emptyList(),
    /** 当前在证据墙上选中的线索 ID（用于阅读全文或与第二张卡拉红线举证）。 */
    val selectedClueId: String? = null,
    /** 剩余调查信用（初始 3 点，误判红线举证扣 1 点）。 */
    val credits: Int = MAX_CREDITS,
    /** 玩家在软木证据墙上拖动后的自定义归一化坐标：clueId -> [x, y]。 */
    val cardPositions: Map<String, List<Float>> = emptyMap(),
    /** 最近一次红线举证或质证的戏剧反馈。 */
    val lastConfrontation: String = "",
    val accusedSuspectId: String? = null,
    val accusedMethodId: String? = null,
    val accusedMotiveId: String? = null,
    val lastMoveToken: String? = null,
    val revision: Int = 0,
) {
    companion object {
        const val MAX_CREDITS = 3
        const val MAX_FAX_SHARES = 1
    }
}

internal object RedactedCaseLibrary {
    const val CASE_CLOCKTOWER = "case_clocktower"
    const val CASE_EXPRESS = "case_express"
    const val CASE_THEATER = "case_theater"
    const val CASE_MANOR = "case_manor"
    const val CASE_GREENHOUSE = "case_greenhouse"
    const val CASE_SUBMARINE = "case_submarine"
    const val CASE_AUCTION = "case_auction"
    const val CASE_LIGHTHOUSE = "case_lighthouse"

    const val ART_DESK = "art/redacted/desk_noir.webp"
    const val ART_CORKBOARD = "art/redacted/corkboard.webp"
    const val ART_PAPER = "art/redacted/paper_dossier.webp"
    const val ART_CARD_SEALED = "art/redacted/card_sealed.webp"
    const val ART_CARD_TESTIMONY = "art/redacted/card_testimony.webp"
    const val ART_CARD_EVIDENCE = "art/redacted/card_evidence.webp"
    const val ART_CARD_BUSTED = "art/redacted/card_busted.webp"
    const val ART_STAMP_SECRET = "art/redacted/stamp_secret.png"
    const val ART_STAMP_BUSTED = "art/redacted/stamp_busted.png"
    const val ART_STAMP_CLOSED = "art/redacted/stamp_closed.png"

    val cases: List<RedactedCase> = listOf(
        RedactedCase(
            id = CASE_CLOCKTOWER,
            code = "案卷 #01",
            title = "雨夜钟楼的停摆",
            subtitle = "密室毒杀 · 停电时间线之谜",
            coverAsset = "art/redacted/case_clocktower.webp",
            briefing = "暴雨夜 21:40，老钟表匠沈伯被发现倒在反锁的钟楼顶层齿轮室，死于剧毒苦杏仁剂。大钟指针诡异地停在 21:25。当晚在钟楼内的四名相关者各执一词，关键档案已被涂黑。",
            timeline = listOf(
                "21:10  沈砚自称进入二楼暗房冲洗齿轮蓝图",
                "21:15  林管家端着安神茶上顶层，随后下楼锁门",
                "21:18  顾律师离开顶层齿轮室，打卡下至一楼客厅",
                "21:20  暴雨雷击，钟楼总闸跳断，全楼陷入漆黑",
                "21:25  大钟指针停摆，死者怀表表蒙碎裂定格",
                "21:31  苏医生冒雨抵达大门，由林管家迎入",
                "21:40  众人破门进入反锁的齿轮室，发现沈伯遇害",
            ),
            suspects = listOf(
                RedactedSuspect("s_lin", "林管家", "任职二十年的老管家", "声称 21:15 送完安神茶便下楼锁门，未再上楼。"),
                RedactedSuspect("s_shen", "沈砚", "沈伯的侄子 · 钟表学徒", "声称 21:10 起一直在二楼暗房冲洗图纸，未闻异响。"),
                RedactedSuspect("s_gu", "顾律师", "遗嘱执行律师", "声称 21:20 停电前已离开齿轮室，在一楼客厅躲雨。"),
                RedactedSuspect("s_su", "苏医生", "沈伯的私人医师", "声称 21:30 才冒雨赶到钟楼大门，被林管家迎入。"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "c1", code = "证词 A-01", source = "沈砚口供",
                    redactedHint = "关于二楼暗房 21:10–21:35 的行动记录",
                    text = "沈砚坚称：「21:10 到 21:35 我一直开着暗房红灯冲洗齿轮蓝图，连停电都没注意，因为暗房接了独立蓄电池。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "c2", code = "物证 B-02", source = "钟楼配电检修单",
                    redactedHint = "当晚全楼电路与蓄电池状态检测",
                    text = "检修单记录：21:20 暴雨雷击导致钟楼总闸跳断；二楼暗房的独立蓄电池早在一周前就已拆下送修，暗房当时完全漆黑断电。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "c3", code = "物证 A-03", source = "齿轮室法医笔录",
                    redactedHint = "死者怀表与毒药杯的现场细节",
                    text = "死者衣袋里的怀表表蒙碎裂、指针停在 21:25；茶杯边缘检测出新鲜显影液残留，与苦杏仁毒剂混合在杯口。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "c4", code = "证词 B-04", source = "林管家口供",
                    redactedHint = "关于 21:15 送茶与暗房气味的证词",
                    text = "林管家回忆：「我 21:15 端茶上去时杯口干干净净；全楼只有沈砚的暗房常备显影液，他手指上总有一股刺鼻药水味。」",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "c5", code = "物证 A-05", source = "门廊打卡记录",
                    redactedHint = "顾律师与苏医生的进出时间核验",
                    text = "大门机械打卡钟记录：顾律师 21:18 从二楼下至一楼客厅未再上楼；苏医生 21:31 才推开铁门，雨衣滴水轨迹清晰。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "c6", code = "物证 B-06", source = "遗嘱草稿残页",
                    redactedHint = "沈伯在齿轮室保险箱留下的修改条款",
                    text = "草稿写明：沈伯发现沈砚私自典当古董机芯，决定明早让顾律师把钟楼全部转赠慈善基金，取消沈砚继承权。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "c7", code = "证词 A-07", source = "顾律师补充笔录",
                    redactedHint = "停电前在楼梯间听到的脚步声",
                    text = "顾律师证实：「21:18 我下楼时，看见沈砚手里拿着一把细长铜钥匙正往顶层方向走，完全没进二楼暗房。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "c8", code = "物证 B-08", source = "暗门锁芯勘验",
                    redactedHint = "密室反锁手法的技术鉴定",
                    text = "齿轮室正门虽从内部插销反锁，但大钟检修通道可由外部用细长铜钥匙开启；锁孔内刮下一点新鲜显影液结晶。",
                    ownerSide = 1,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "x1", clueA = "c1", clueB = "c2",
                    title = "暗房蓄电池谎言",
                    explanation = "沈砚声称停电时靠独立蓄电池在暗房冲洗图纸，但配电检修单证明蓄电池一周前已拆走送修，不在场证明彻底崩塌！",
                    confrontationLine = "「沈砚，配电检修单写得清清楚楚——独立蓄电池一周前就送修了！21:20 停电后的漆黑暗房里，你究竟在洗什么图纸？！」",
                    implicatesSuspectId = "s_shen",
                ),
                RedactedContradiction(
                    id = "x2", clueA = "c3", clueB = "c4",
                    title = "毒杯显影液铁证",
                    explanation = "林管家送茶时杯口洁净，但毒杯边缘却沾有只有沈砚暗房才有的新鲜显影液残留。",
                    confrontationLine = "「林管家送茶时杯口干干净净，可法医在毒杯边缘检出了新鲜显影液——全楼只有你的手指沾着那种刺鼻药水！」",
                    implicatesSuspectId = "s_shen",
                ),
                RedactedContradiction(
                    id = "x3", clueA = "c1", clueB = "c7",
                    title = "楼梯间目击矛盾",
                    explanation = "沈砚自称 21:10 起就没离开暗房，却在 21:18 被顾律师亲眼看见持检修铜钥匙走向顶层。",
                    confrontationLine = "「21:18 顾律师在楼梯间撞见你手握铜钥匙往顶层走，你根本就不在暗房！」",
                    implicatesSuspectId = "s_shen",
                ),
            ),
            culpritId = "s_shen",
            methodOptions = listOf(
                RedactedChoice("ct_m1", "21:20 停电后持 12cm 铜钥走 D-3 暗门下毒并反锁"),
                RedactedChoice("ct_m2", "21:15 在送往顶层的安神茶壶里提前投放毒剂"),
                RedactedChoice("ct_m3", "21:31 冒雨翻窗潜入齿轮室并以针剂注射毒杀"),
            ),
            correctMethodId = "ct_m1",
            motiveOptions = listOf(
                RedactedChoice("ct_v1", "私当古董机芯暴露，即将被取消钟楼继承权"),
                RedactedChoice("ct_v2", "因医疗事故纠纷被沈伯威胁吊销行医执照"),
                RedactedChoice("ct_v3", "遗嘱佣金分歧，企图私吞慈善基金托管权"),
            ),
            correctMotiveId = "ct_v1",
            truthSummary = "真凶是【沈砚】。得知沈伯要取消自己的继承权后，他趁 21:20 暴雨停电，带着沾有显影液的手指与检修通道铜钥匙潜入齿轮室下毒，再从暗门锁回伪造密室，并编造了「暗房蓄电池」的虚假不在场证明。",
        ),
        RedactedCase(
            id = CASE_EXPRESS,
            code = "案卷 #02",
            title = "午夜列车的蓝钻",
            subtitle = "隧道熄灯三分钟 · 密闭餐车失窃案",
            coverAsset = "art/redacted/case_express.webp",
            briefing = "23:00 列车驶入黑松隧道，全车照明因故障熄灭 3 分钟。复明后，古董商展柜里的蓝钻「午夜星」不翼而飞，餐车两头通道均由乘务员把守，窃贼必定就在同车四人之中。",
            timeline = listOf(
                "22:30  周古董商向同车宾客展示蓝钻并锁上双道机械锁",
                "22:55  有乘客离座前往通道尽头的配电柜附近",
                "23:00  列车驶入黑松隧道，餐车照明突发熄灭",
                "23:01  黑暗中何记者误触闪光灯，展柜前闪过人影",
                "23:03  列车驶出隧道复明，展柜大开，蓝钻失窃",
            ),
            suspects = listOf(
                RedactedSuspect("s_chen", "陈侍者", "餐车领班", "声称熄灯时正站在吧台后擦拭酒杯，寸步未离。"),
                RedactedSuspect("s_bai", "白夫人", "知名歌剧女高音", "声称熄灯时受惊蹲在靠窗座椅旁，一直紧握丝绒披肩。"),
                RedactedSuspect("s_zhou", "周古董商", "蓝钻持有人", "声称熄灯前亲自给展柜上了双道机械锁。"),
                RedactedSuspect("s_he", "何记者", "随车专栏摄影师", "声称熄灯时正背对展柜在餐桌整理胶卷。"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "e1", code = "证词 A-01", source = "白夫人口供",
                    redactedHint = "白夫人关于熄灯期间动作与随身物品的陈述",
                    text = "白夫人坚称：「我极度怕黑，熄灯那三分钟我一直双手死死抓着座椅扶手，根本没靠近过展柜，也没戴任何手套。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "e2", code = "物证 B-02", source = "展柜微痕报告",
                    redactedHint = "展柜内侧边缘的纤维与香气鉴定",
                    text = "展柜内侧卡着一根暗红色法国丝绒长纤维，并残留浓烈的「夜来香定制香水」气息——整节车厢只有白夫人使用该款香水。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "e3", code = "证词 A-03", source = "何记者曝光底片",
                    redactedHint = "熄灯瞬间误按闪光灯拍下的模糊画面",
                    text = "23:01 的红外意外曝光照片显示：展柜正前方站着一名披着长披肩的女子身影，而陈侍者确实在吧台后举着托盘。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "e4", code = "物证 B-04", source = "配电柜检查记录",
                    redactedHint = "车厢照明总闸被动过手脚的线索",
                    text = "配电柜门缝夹着一枚珍珠发夹；22:55 曾有人借口去洗手间，在配电柜旁停留过两分钟。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "e5", code = "证词 A-05", source = "陈侍者补充证词",
                    redactedHint = "22:55 谁离开了座位并缺失饰品",
                    text = "陈侍者回忆：「22:55 白夫人离座去过通道尽头，回来时右侧鬓角的珍珠发夹不见了，她说不小心掉进了风道。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "e6", code = "物证 B-06", source = "银行催债电报",
                    redactedHint = "某位乘客隐瞒的财务危机",
                    text = "加密电报显示：白夫人因投资剧院失败欠下巨额债务，若本周五前无法偿还，她的庄园将被强制拍卖。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "e7", code = "物证 A-07", source = "展柜锁芯查验",
                    redactedHint = "机械锁为何没有暴力撬痕",
                    text = "展柜备用钥匙曾挂在周古董商大衣内袋，下午茶时白夫人主动替他整理大衣领口，随后锁芯内检出少量蜡模印痕。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "e8", code = "证词 B-08", source = "周古董商证词",
                    redactedHint = "熄灯前听到的细微金属声",
                    text = "周古董商确认：「熄灯不到三十秒，我听见极轻的钥匙转动声，接着一阵夜来香香水味从我桌边掠过。」",
                    ownerSide = 1,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "ex1", clueA = "e1", clueB = "e2",
                    title = "丝绒与夜来香破绽",
                    explanation = "白夫人坚称未靠近展柜，但展柜内侧却留有她的丝绒披肩纤维与独有夜来香香水气息！",
                    confrontationLine = "「白夫人，你说你寸步未近展柜，可展柜内侧偏偏挂着你的暗红丝绒纤维，还弥漫着你独有的夜来香！」",
                    implicatesSuspectId = "s_bai",
                ),
                RedactedContradiction(
                    id = "ex2", clueA = "e1", clueB = "e3",
                    title = "闪光底片戳穿口供",
                    explanation = "白夫人声称全程蹲在靠窗座位旁，但 23:01 的意外曝光底片拍下她正站在展柜前。",
                    confrontationLine = "「何记者 23:01 的底片可不会说谎——站在展柜正前方的长披肩身影，正是你！」",
                    implicatesSuspectId = "s_bai",
                ),
                RedactedContradiction(
                    id = "ex3", clueA = "e4", clueB = "e5",
                    title = "配电柜珍珠发夹",
                    explanation = "白夫人谎称发夹掉进风道，实际上却夹在被人为断电的配电柜门缝里。",
                    confrontationLine = "「你说发夹掉进了风道？我们偏偏在被人动过手脚的配电柜门缝里，找到了你的珍珠发夹！」",
                    implicatesSuspectId = "s_bai",
                ),
            ),
            culpritId = "s_bai",
            methodOptions = listOf(
                RedactedChoice("ex_m1", "蜡模拓钥 + 22:55 配电柜定时断电，趁熄灯三分钟盗钻"),
                RedactedChoice("ex_m2", "吧台调包玻璃罩，借擦杯掩护用备用总钥开柜"),
                RedactedChoice("ex_m3", "闪光灯强光致盲后暴力撬断展柜双道机械锁"),
            ),
            correctMethodId = "ex_m1",
            motiveOptions = listOf(
                RedactedChoice("ex_v1", "剧院投资巨亏，庄园面临本周五强制拍卖"),
                RedactedChoice("ex_v2", "伪造保险索赔，监守自盗骗取高额保金"),
                RedactedChoice("ex_v3", "报复古董商当年压价收购家族遗物"),
            ),
            correctMotiveId = "ex_v1",
            truthSummary = "真凶是【白夫人】。身负巨债的她先借整理大衣拓印了展柜钥匙，22:55 潜至配电柜设定定时断电并遗落珍珠发夹，趁隧道熄灯三分钟悄然盗走蓝钻，却被闪光底片与丝绒纤维暴露行踪。",
        ),
        RedactedCase(
            id = CASE_THEATER,
            code = "案卷 #03",
            title = "旧剧院的最后谢幕",
            subtitle = "舞台吊灯坠落 · 绳索割痕与时间差",
            coverAsset = "art/redacted/case_theater.webp",
            briefing = "百年红绒剧院告别演出谢幕瞬间，主舞台水晶吊灯轰然坠落，首席男主角陆鸣当场身亡。经查吊灯钢索并非自然断裂，而是被液压剪提前剪断了九成。",
            timeline = listOf(
                "19:00  唐场务签字确认吊索安全巡检完毕",
                "19:30  告别演出正式开场，许导演坐镇前排",
                "19:45  灯光控台切入自动定时巡航模式",
                "19:55  二楼包厢外楼梯传出天桥铁门开关声",
                "20:15  谢幕追光灯亮起 15 秒后，水晶吊灯轰然坠落",
            ),
            suspects = listOf(
                RedactedSuspect("s_tang", "唐场务", "舞台机械主管", "声称开演前 19:00 已完成全部吊索巡检，随后一直在控台。"),
                RedactedSuspect("s_qin", "秦替身", "陆鸣的 B 角替身演员", "声称整场演出都在后台三号化妆间背台词，未上过天桥。"),
                RedactedSuspect("s_xu", "许导演", "剧团总导演", "声称全程坐在观众席第一排指挥灯光节奏。"),
                RedactedSuspect("s_mo", "莫老板", "剧院投资人", "声称开演后一直在二楼包厢接待宾客。"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "t1", code = "证词 A-01", source = "唐场务口供",
                    redactedHint = "关于 19:00 巡检与控台值守的陈述",
                    text = "唐场务强调：「19:00 我检查时钢索完好无损；19:30 开演后我寸步没离开一楼灯光控台，绝不可能爬上十二米高的天桥。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "t2", code = "物证 B-02", source = "控台自动日志",
                    redactedHint = "19:45–20:05 控台操作与切换记录",
                    text = "控台日志显示：19:45 至 20:02 整整十七分钟内，灯光处于「自动定时巡航」模式，期间零人工按键记录。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "t3", code = "物证 A-03", source = "天桥钢索勘查",
                    redactedHint = "剪断钢索的工具痕迹与残留物",
                    text = "天桥栏杆上沾有防滑黑松香与机油混合指印；液压剪刃口留有编号「M-04」的红色烤漆碎屑——属于唐场务私人的专用工具箱。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "t4", code = "证词 B-04", source = "道具师证词",
                    redactedHint = "谁持有天桥检修钥匙与红漆液压剪",
                    text = "道具师证实：「天桥铁门只有唐场务有钥匙，他那把标着 M-04 的红漆液压剪平时锁在控台抽屉里，别人根本碰不到。」",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "t5", code = "证词 A-05", source = "化妆师笔录",
                    redactedHint = "秦替身与许导演的不在场核验",
                    text = "化妆师与场记共同证明：19:30 至谢幕，秦替身一直在化妆间补妆候场，许导演则全程在观众席前排被十余名观众目击。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "t6", code = "物证 B-06", source = "剧团旧档案",
                    redactedHint = "唐场务与死者陆鸣三年前的隐秘恩怨",
                    text = "三年前巡演事故调查表：陆鸣当年在舞台擅自更改走位，却将责任全部推给唐场务的妹妹（原助理场务），导致其被开除并背负巨额赔偿。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "t7", code = "物证 A-07", source = "定时释放装置",
                    redactedHint = "钢索为何偏偏在谢幕那一秒断裂",
                    text = "断裂处绑着一根受热熔断的细蜡线，正好配合谢幕高功率追光灯开启 15 秒后熔断——只有精通舞台灯光热量的控台主管才能算准。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "t8", code = "证词 B-08", source = "包厢侍者证词",
                    redactedHint = "19:55 天桥铁门传出的异响",
                    text = "包厢外侍者证实：莫老板一直在包厢签合同；19:55 侍者路过楼梯时，看见穿灰色工装的唐场务正把一把红漆剪刀塞回工具袋。",
                    ownerSide = 1,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "tx1", clueA = "t1", clueB = "t2",
                    title = "控台空岗十七分钟",
                    explanation = "唐场务谎称全程守在灯光控台，但控台自动日志揭露 19:45–20:02 处于无人自动巡航状态！",
                    confrontationLine = "「唐主管，你说你寸步未离控台？那 19:45 到 20:02 这十七分钟的自动巡航日志，怎么解释！」",
                    implicatesSuspectId = "s_tang",
                ),
                RedactedContradiction(
                    id = "tx2", clueA = "t3", clueB = "t4",
                    title = "M-04 液压剪铁证",
                    explanation = "钢索切口残留 M-04 红漆碎屑，正是唐场务锁在私人抽屉里的专用液压剪。",
                    confrontationLine = "「钢索断口卡着 M-04 红漆碎屑，而这把剪刀连同天桥钥匙，全都锁在你一个人的抽屉里！」",
                    implicatesSuspectId = "s_tang",
                ),
                RedactedContradiction(
                    id = "tx3", clueA = "t1", clueB = "t8",
                    title = "19:55 藏剪刀目击",
                    explanation = "唐场务坚称没离开过控台，却在 19:55 被包厢外侍者亲眼看见收起红漆剪刀。",
                    confrontationLine = "「19:55 侍者在天桥楼梯撞见你把红漆剪刀塞回工具袋——你当时分明刚从天桥下来！」",
                    implicatesSuspectId = "s_tang",
                ),
            ),
            culpritId = "s_tang",
            methodOptions = listOf(
                RedactedChoice("th_m1", "19:45 切自动巡航溜上天桥，用 M-04 液压剪割索并设热熔蜡线"),
                RedactedChoice("th_m2", "开演前在后台化妆间替换吊灯配重铁块使其超载坠落"),
                RedactedChoice("th_m3", "在二楼包厢用遥控电磁铁在谢幕时直接拉断钢索"),
            ),
            correctMethodId = "th_m1",
            motiveOptions = listOf(
                RedactedChoice("th_v1", "替三年前遭陆鸣甩锅开除并背负巨债的妹妹复仇"),
                RedactedChoice("th_v2", "急于接替首席男主角位置，抢夺告别演出头条"),
                RedactedChoice("th_v3", "剧院票房惨淡，制造事故骗取巨额演出责任险"),
            ),
            correctMotiveId = "th_v1",
            truthSummary = "真凶是【唐场务】。为了替三年前遭陆鸣诬陷的妹妹讨回公道，他在 19:45 切入灯光自动巡航，悄悄溜上天桥用专属 M-04 液压剪剪损钢索并布设热熔蜡线，精准借谢幕追光灯制造了致命坠落。",
        ),
        RedactedCase(
            id = CASE_MANOR,
            code = "案卷 #04",
            title = "雪山庄园的匿名信",
            subtitle = "暴风雪孤岛 · 书房失窃与壁炉灰烬",
            coverAsset = "art/redacted/case_manor.webp",
            briefing = "暴风雪封山之夜，庄园主人的书房保险箱被撬，装有新药配方的手稿失踪，壁炉里还发现了未烧尽的匿名威胁信。山庄与外界断联，潜入书房的就在留宿的四人之中。",
            timeline = listOf(
                "21:30  暴风雪封山，叶向导在门房烤火清雪",
                "22:00  吴教授声称服下安眠药回西翼卧室入睡",
                "22:20  江秘书在温室、陆表哥在台球室隔窗互见",
                "22:30  降雪暂歇，书房外露台留下新鲜雪地脚印",
                "22:40  书房方向传出金属撞击声，随后壁炉起烟",
            ),
            suspects = listOf(
                RedactedSuspect("s_wu", "吴教授", "受邀评审的药学专家", "声称 22:00 吃过安眠药便回西翼卧室熟睡，未出房门。"),
                RedactedSuspect("s_jiang", "江秘书", "庄园主的贴身秘书", "声称 22:00 后一直在温室整理实验记录。"),
                RedactedSuspect("s_lu", "陆表哥", "庄园主的远房亲戚", "声称一直在台球室独自打球到午夜。"),
                RedactedSuspect("s_ye", "叶向导", "雪山护林向导", "声称 21:30 起在门房烤火并清理积雪。"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "m1", code = "证词 A-01", source = "吴教授口供",
                    redactedHint = "吴教授关于 22:00 后服药入睡的陈述",
                    text = "吴教授坚称：「我 22:00 准时吃了两粒白色安眠药就睡死了，整晚没离开西翼卧室，更没碰过书房壁炉。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "m2", code = "物证 B-02", source = "卧室垃圾桶物证",
                    redactedHint = "药瓶包装与未拆封胶囊检查",
                    text = "西翼卧室床头柜的安眠药铝箔板完好无损、一粒未动；反而在垃圾桶底层发现一块沾满黑色壁炉烟灰的手帕。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "m3", code = "物证 A-03", source = "露台雪地足迹",
                    redactedHint = "书房外雪地脚印尺码与鞋底花纹",
                    text = "22:30 降雪暂歇后，书房外露台留下一串 41 码锯齿防滑皮靴脚印，一路延伸回西翼一楼走廊的偏门。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "m4", code = "证词 B-04", source = "叶向导鞋架核查",
                    redactedHint = "四名留宿者的鞋码与靴型对照",
                    text = "门厅登记：陆表哥与叶向导均穿 44 码雪地靴，江秘书穿 37 码短靴；只有吴教授穿 41 码锯齿防滑皮靴，且靴底尚有未化尽的新雪。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "m5", code = "证词 A-05", source = "温室台球室互证",
                    redactedHint = "22:20–23:00 温室与台球室的对面视野",
                    text = "温室玻璃正对台球室落地窗，江秘书与陆表哥 22:20–23:00 互相隔窗看见对方在灯下活动，且 22:40 共同听见书房方向传来金属撞击声。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "m6", code = "物证 B-06", source = "壁炉半烧残页",
                    redactedHint = "残页上的钢笔墨水与字迹线索",
                    text = "壁炉余烬中抢救出的半页信纸，使用的是罕见的「墨绿色钢笔墨水」，字迹与吴教授签名簿上的连笔习惯完全吻合。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "m7", code = "物证 A-07", source = "公文包夹层协议",
                    redactedHint = "竞争药企的秘密协议",
                    text = "公文包夹层藏着一份高额顾问协议：只要吴教授在封山结束前拿到新药配方原稿，对家药企将支付其三百万研发费。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "m8", code = "证词 B-08", source = "庄园主密码回忆",
                    redactedHint = "为何保险箱没有破坏报警却被打开",
                    text = "庄园主想起：白天的评审会上，只有吴教授曾借口翻阅数据独自留在书房桌前，并用墨绿色钢笔在便签上记下过一串数字。",
                    ownerSide = 1,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "mx1", clueA = "m1", clueB = "m2",
                    title = "未动安眠药与烟灰",
                    explanation = "吴教授谎称 22:00 吃药熟睡，但药板一粒未动，垃圾桶里还藏着沾满书房壁炉烟灰的手帕！",
                    confrontationLine = "「吴教授，床头柜的安眠药一粒没少，反倒是垃圾桶里藏着沾满壁炉烟灰的手帕——你根本没睡！」",
                    implicatesSuspectId = "s_wu",
                ),
                RedactedContradiction(
                    id = "mx2", clueA = "m3", clueB = "m4",
                    title = "41 码雪地皮靴",
                    explanation = "书房露台的新雪脚印为 41 码锯齿皮靴，全场仅吴教授符合，且其靴底仍有未化新雪。",
                    confrontationLine = "「全场只有你穿 41 码锯齿皮靴，靴底还带着未化的新雪，露台那一串脚印正是你踩出来的！」",
                    implicatesSuspectId = "s_wu",
                ),
                RedactedContradiction(
                    id = "mx3", clueA = "m1", clueB = "m6",
                    title = "壁炉墨绿笔迹",
                    explanation = "吴教授声称没碰过壁炉，但壁炉残页却是他独有的墨绿钢笔字迹。",
                    confrontationLine = "「你说没碰过壁炉，可火堆里抢救出的半页匿名信，用的是你独有的墨绿色钢笔墨水！」",
                    implicatesSuspectId = "s_wu",
                ),
            ),
            culpritId = "s_wu",
            methodOptions = listOf(
                RedactedChoice("mn_m1", "假装服药，穿 41 码皮靴走雪地露台用偷记密码开箱并焚信"),
                RedactedChoice("mn_m2", "22:40 用台球杆撬开书房门锁并强行破拆保险箱"),
                RedactedChoice("mn_m3", "从门房烟囱垂降进入书房，顺手点燃壁炉销毁痕迹"),
            ),
            correctMethodId = "mn_m1",
            motiveOptions = listOf(
                RedactedChoice("mn_v1", "受竞争药企三百万顾问协议收买，窃取新药配方原稿"),
                RedactedChoice("mn_v2", "因遗产分配不均，企图抢走庄园地契抵债"),
                RedactedChoice("mn_v3", "发现实验数据造假，潜入书房销毁原始评审记录"),
            ),
            correctMotiveId = "mn_v1",
            truthSummary = "真凶是【吴教授】。受竞争药企重金收买，他假装服安眠药入睡，实则踩着 41 码防滑皮靴绕行雪地露台潜入书房盗取配方，并匆忙在壁炉焚烧匿名信以混淆视听，却被完好的药板、雪地脚印与烟灰手帕彻底出卖。",
        ),
        RedactedCase(
            id = CASE_GREENHOUSE,
            code = "案卷 #05",
            title = "玻璃花房的毒玫瑰",
            subtitle = "恒温密室 · 喷淋液位与蓝光示踪剂",
            coverAsset = "art/redacted/case_manor.webp",
            briefing = "20:30 植物学泰斗陆教授被发现昏迷倒在全玻璃反锁的恒温兰花房内，死于高浓度乌头碱雾化吸入中毒。19:50–20:30 间花房正门电子锁从未开启，四名相关者均坚称未踏足花房，但定时喷淋系统恰好在 20:10 启动了 3 分钟。",
            timeline = listOf(
                "19:45  齐博士声称离开花房返回二楼标本室整理资料",
                "19:52  毒理试剂柜刷卡记录有人领走乌头碱母液与示踪剂",
                "19:56  花房北侧工具间换气百叶窗触发微弱磁控告警",
                "19:58  恒温喷淋主药箱液位传感曲线突增 450mL",
                "20:10  自动喷淋系统按设定启动 3 分钟，雾气笼罩花房",
                "20:30  众人破开反锁玻璃门，发现陆教授中毒遇害",
            ),
            suspects = listOf(
                RedactedSuspect("g_qi", "齐博士", "首席研究员 · 陆教授助手", "声称 19:45 后一直在 2F 实验室整理标本，未碰任何药剂。", portraitId = "s_xu"),
                RedactedSuspect("g_han", "韩园丁", "花房恒温设备主管", "声称 19:40–20:25 一直在地下锅炉房盯表并签名值班。", portraitId = "s_lin"),
                RedactedSuspect("g_wen", "温小姐", "科研基金投资代表", "声称 19:50–20:20 一直在前台门厅打跨洋电话。", portraitId = "s_ye"),
                RedactedSuspect("g_du", "杜教授", "植物所学术竞争对手", "声称 19:55 已刷闸驾车离开园区。", portraitId = "s_gu"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "g1", code = "证词 A-01", source = "齐博士口供",
                    redactedHint = "关于 19:45–20:30 实验室行动与药剂接触自述",
                    text = "齐博士坚称：「19:45 离开花房后我就锁在 2F 实验室整理兰花标本，整晚根本没进过毒理试剂间，也没碰过喷淋药箱。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "g2", code = "物证 B-02", source = "喷淋液位曲线图",
                    redactedHint = "恒温花房自动喷淋主药箱传感日志",
                    text = "液位曲线显示：喷淋药箱在 19:58 异常突增 450mL 液体，20:10 自动喷淋启动 3 分钟将毒液雾化释放到密闭花房内。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "g3", code = "物证 A-03", source = "喷头残液光谱报告",
                    redactedHint = "花房喷淋喷头与空气采样的化学成分检测",
                    text = "毒理光谱显示：20:10 喷出的水雾含致死量乌头碱，并混有罕见的蓝色实验示踪剂 Indigo-7（紫外灯下呈亮蓝荧光）。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "g4", code = "物证 B-04", source = "毒理试剂柜刷卡表",
                    redactedHint = "19:50–20:00 剧毒试剂柜电子门禁与领用明细",
                    text = "门禁系统记录：19:52 工牌 ID-02（齐博士）刷卡打开毒理柜，一次性领走 500mL 乌头碱母液与 Indigo-7 蓝色示踪剂。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "g5", code = "物证 A-05", source = "花房玻璃幕墙勘验图",
                    redactedHint = "正门锁芯与北侧换气百叶窗的密室勘查",
                    text = "正门电子锁当晚确未开启，但北侧通往喷淋药箱的 40cm 换气百叶窗滤网有新拧动痕迹，滤网钩挂着一枚刻有「Q」字的银袖扣。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "g6", code = "物证 B-06", source = "其余三人不在场核验",
                    redactedHint = "韩园丁、温小姐与杜教授的客观时间轨迹",
                    text = "核验确认：韩园丁 19:40–20:25 在锅炉房每十分钟手签压力表；温小姐 19:50–20:20 通话基站位于门厅；杜教授 19:55 已驾车离园。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "g7", code = "物证 B-07", source = "齐博士衣袖荧光检测",
                    redactedHint = "对嫌疑人衣物袖口进行的细节勘查",
                    text = "勘查发现齐博士西装左袖恰好缺失一枚银色袖扣（右袖刻字为「Q」），且袖口边缘在紫外灯下显出微弱 Indigo-7 蓝色荧光渍。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "g8", code = "物证 A-08", source = "国际期刊撤稿草稿",
                    redactedHint = "陆教授书桌抽屉中尚未发出的邮件打印稿",
                    text = "打印稿载明：陆教授查实齐博士主笔的核心论文实验数据造假，决定明早正式致函撤稿并撤销其副所长提名。",
                    ownerSide = 0,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "gx1", clueA = "g1", clueB = "g4",
                    title = "试剂柜刷卡铁证",
                    explanation = "齐博士谎称 19:45 后一直待在标本室未进毒理间，但电子门禁清清楚楚记录他 19:52 刷工牌领走了乌头碱与示踪剂！",
                    confrontationLine = "「齐博士，你说整晚没进过毒理试剂间，可 19:52 刷工牌 ID-02 领走 500mL 乌头碱和 Indigo-7 示踪剂的正是你！」",
                    implicatesSuspectId = "g_qi",
                ),
                RedactedContradiction(
                    id = "gx2", clueA = "g3", clueB = "g4",
                    title = "蓝色示踪剂同源",
                    explanation = "喷淋喷头检出「乌头碱 + Indigo-7 蓝色示踪剂」罕见组合，与齐博士 19:52 领走的试剂完全一致！",
                    confrontationLine = "「花房喷淋头检出了乌头碱和罕见的 Indigo-7 蓝色示踪剂——正好就是你 19:52 领走的那一套药剂！」",
                    implicatesSuspectId = "g_qi",
                ),
                RedactedContradiction(
                    id = "gx3", clueA = "g5", clueB = "g7",
                    title = "百叶窗袖扣与荧光渍",
                    explanation = "通往喷淋箱的北侧百叶窗滤网勾下了刻有「Q」字的银袖扣，齐博士左袖恰好缺失同款且沾有 Indigo-7 蓝光渍！",
                    confrontationLine = "「通往喷淋药箱的百叶窗滤网勾着你的『Q』字银袖扣，你左袖口上还闪着 Indigo-7 蓝光——你还能抵赖吗？」",
                    implicatesSuspectId = "g_qi",
                ),
            ),
            culpritId = "g_qi",
            methodOptions = listOf(
                RedactedChoice("gh_m1", "19:52 领毒液从北侧换气百叶窗注入喷淋箱，借 20:10 定时喷淋毒杀"),
                RedactedChoice("gh_m2", "19:40 在锅炉房调高蒸汽压力令花房缺氧窒息"),
                RedactedChoice("gh_m3", "将毒粉涂抹在兰花花瓣上由陆教授徒手触碰吸收"),
            ),
            correctMethodId = "gh_m1",
            motiveOptions = listOf(
                RedactedChoice("gh_v1", "核心论文造假败露，即将被陆教授发函撤稿并取消副所长提名"),
                RedactedChoice("gh_v2", "投资方削减经费，试图侵吞科研基金账户尾款"),
                RedactedChoice("gh_v3", "因花房修缮回扣问题被陆教授勒令停职"),
            ),
            correctMotiveId = "gh_v1",
            truthSummary = "真凶是【齐博士】。因核心论文数据造假即将被陆教授发函撤稿，他在 19:52 刷卡领走乌头碱与蓝光示踪剂，19:58 从花房北侧换气百叶窗将毒液倒入自动喷淋药箱，借 20:10 定时喷淋制造完美恒温密室，却在窗网遗落「Q」字银袖扣并被刷卡与液位日志彻底戳穿。",
        ),
        RedactedCase(
            id = CASE_SUBMARINE,
            code = "案卷 #06",
            title = "深海潜艇的失踪黑匣子",
            subtitle = "千米潜航 · 热成像与压载舱增重之谜",
            coverAsset = "art/redacted/case_express.webp",
            briefing = "科考潜艇「海渊七号」下潜至深海 1200 米时，重 4.8kg 的核心海底矿脉黑匣子在 02:15–02:35 间从密码舱失窃。水密隔舱全程处于闭锁潜航状态，黑匣子绝不可能带离潜艇，窃贼就在四名值班人员之中。",
            timeline = listOf(
                "02:10  雷艇长与白研究员共同核验黑匣子封条完好",
                "02:15  主声呐进入 12 分钟例行校准盲区",
                "02:21  密码舱门禁出现一次使用万能检修卡的静默开启",
                "02:24  艇尾 3 号备用压载箱电子称重读数骤增 4.8kg",
                "02:35  白研究员复检发现黑匣子失踪，全艇拉响警报",
            ),
            suspects = listOf(
                RedactedSuspect("u_lei", "雷艇长", "海渊七号指挥官", "声称 02:10–02:35 全程在舰桥操控台盯着深度仪表。", portraitId = "s_zhou"),
                RedactedSuspect("u_fang", "方轮机长", "动力与液压首席工程师", "声称 02:10–02:35 一直守在高温轮机舱维修水泵，一步未离。", portraitId = "s_mo"),
                RedactedSuspect("u_song", "宋声呐员", "声呐与通信值班员", "声称 02:15–02:35 都在声呐室做例行频段校准。", portraitId = "s_he"),
                RedactedSuspect("u_bai", "白研究员", "深海测绘项目负责人", "声称 02:12 回宿舍取记录本，02:35 返回密码舱发现失窃。", portraitId = "s_su"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "u1", code = "证词 A-01", source = "方轮机长口供",
                    redactedHint = "关于 02:10–02:35 轮机舱值守与检修卡去向",
                    text = "方轮机长坚称：「02:10 到 02:35 我一直闷在 42°C 的轮机舱抢修循环泵，根本没出过舱门；我的万能检修卡早就在上潜前锁进抽屉了。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "u2", code = "物证 B-02", source = "轮机舱红外热成像日志",
                    redactedHint = "动力舱自动安全监控的人体热源曲线",
                    text = "热成像日志铁证：轮机舱内唯一人体热源在 02:17 离开舱室，直到 02:29 才重新出现，中间空岗整整 12 分钟！",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "u3", code = "物证 A-03", source = "密码舱防盗锁勘验",
                    redactedHint = "02:21 静默开门记录与锁扣残留物检测",
                    text = "电子锁读取显示 02:21 由编号 ENG-01 万能检修卡静默解锁；固定黑匣子的钛合金卡扣上沾有新鲜白色特氟龙高压密封脂。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "u4", code = "物证 B-04", source = "艇内耗材领用清单",
                    redactedHint = "特种润滑脂与万能检修卡归属核查",
                    text = "清单显示：编号 ENG-01 万能检修卡归方轮机长个人持有；全艇仅轮机舱高压水泵使用白色特氟龙密封脂，其余舱室均无配发。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "u5", code = "物证 A-05", source = "3 号压载箱称重曲线",
                    redactedHint = "艇尾压载箱异常增重与封口螺栓记录",
                    text = "称重曲线显示 02:24 艇尾 3 号备用压载箱突然增重 4.8kg（与黑匣子净重分毫不差），且箱盖六角螺栓刚被 18mm 扭矩扳手拧紧过。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "u6", code = "物证 B-06", source = "舰桥与声呐舱互证日志",
                    redactedHint = "雷艇长、宋声呐员与白研究员的轨迹核验",
                    text = "航行仪与通话录音证实：雷艇长与宋声呐员 02:15–02:32 全程保持内线语音同步校准；白研究员刷卡进宿舍后直到 02:34 才刷卡出门。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "u7", code = "物证 B-07", source = "轮机工具箱扭矩扳手",
                    redactedHint = "方轮机长随身工具的微量痕迹检验",
                    text = "方轮机长工具腰包里的 18mm 扭矩扳手钳口卡着碎裂的蓝色防拆铅封漆片——与 3 号压载箱刚被拧开的封口漆完全同批次。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "u8", code = "物证 A-08", source = "加密卫星短报残页",
                    redactedHint = "方轮机长私人储物柜夹层发现的交易暗语",
                    text = "短报写明：某境外深海采矿财团愿出价五百万收购海渊七号矿脉黑匣子，要求在返港检修时趁拆洗 3 号压载箱夹带交货。",
                    ownerSide = 0,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "ux1", clueA = "u1", clueB = "u2",
                    title = "热成像空岗十二分钟",
                    explanation = "方轮机长谎称 02:10–02:35 寸步未离轮机舱，但红外热成像清楚记录他在 02:17–02:29 整整空岗 12 分钟！",
                    confrontationLine = "「方轮机长，轮机舱的红外热成像不会说谎——02:17 到 02:29 你根本不在舱里，那十二分钟你去哪了？！」",
                    implicatesSuspectId = "u_fang",
                ),
                RedactedContradiction(
                    id = "ux2", clueA = "u3", clueB = "u4",
                    title = "检修卡与特氟龙密封脂",
                    explanation = "02:21 静默打开密码舱的正是他持有的 ENG-01 检修卡，黑匣子卡扣还沾着只有轮机舱才有的白色特氟龙密封脂！",
                    confrontationLine = "「ENG-01 检修卡和白色特氟龙密封脂全艇只有你轮机舱独有，02:21 潜进密码舱拆走黑匣子的就是你！」",
                    implicatesSuspectId = "u_fang",
                ),
                RedactedContradiction(
                    id = "ux3", clueA = "u5", clueB = "u7",
                    title = "压载箱增重与铅封漆片",
                    explanation = "02:24 艇尾 3 号压载箱刚好增重 4.8kg，方轮机长的 18mm 扭矩扳手上还卡着压载箱防拆铅封的同批次碎漆片！",
                    confrontationLine = "「3 号压载箱 02:24 凭空重了 4.8 公斤，你腰包里 18mm 扳手还卡着压载箱的蓝色封口漆片——黑匣子就在里面！」",
                    implicatesSuspectId = "u_fang",
                ),
            ),
            culpritId = "u_fang",
            methodOptions = listOf(
                RedactedChoice("sb_m1", "02:17 离岗刷 ENG-01 检修卡潜入密码舱盗取，藏入 3 号备用压载箱待返港夹带"),
                RedactedChoice("sb_m2", "通过鱼雷发射管将黑匣子装入浮标提前释放到海面"),
                RedactedChoice("sb_m3", "借声呐校准黑屏瞬间拆走主控台芯片并伪造失窃"),
            ),
            correctMethodId = "sb_m1",
            motiveOptions = listOf(
                RedactedChoice("sb_v1", "与境外深海采矿财团勾结，收受五百万重金盗卖矿脉数据"),
                RedactedChoice("sb_v2", "不满艇长排班苛刻，蓄意破坏科考任务迫使提前返航"),
                RedactedChoice("sb_v3", "隐瞒轮机舱重大机械故障，销毁航行数据免责"),
            ),
            correctMotiveId = "sb_v1",
            truthSummary = "真凶是【方轮机长】。为境外采矿财团盗卖深海矿脉黑匣子，他趁 02:15 声呐校准空窗离开轮机舱，刷自己的 ENG-01 检修卡进入密码舱拆下 4.8kg 黑匣子，迅速锁进艇尾 3 号备用压载箱图谋返港拆洗时夹带出艇，最终被红外热成像、特氟龙密封脂与压载箱称重曲线彻底锁死。",
        ),
        RedactedCase(
            id = CASE_AUCTION,
            code = "案卷 #07",
            title = "拍卖行的真假星月夜",
            subtitle = "众目睽睽调包 · 恒湿曲线与双层画筒",
            coverAsset = "art/redacted/case_theater.webp",
            briefing = "20:00 压轴名画《雾港星月》在万众瞩目下从防弹恒湿箱取出上拍，专家用紫外灯复核时却惊呼画作竟是赝品！恒湿箱 19:30 封箱上锁后一直停在后台准备室，究竟谁在短短 30 分钟内完成了惊天调包？",
            timeline = listOf(
                "19:30  鉴定专家核验真迹无误，装入防弹恒湿箱并锁死",
                "19:38  肖修复师拎着自带画筒进入准备室，称仅做箱外除尘",
                "19:42  恒湿箱内部湿度传感器出现 90 秒骤降异常波谷",
                "19:50  罗保安队长完成换岗交接并护送展箱推向舞台",
                "20:00  开箱揭幕，紫外灯检出画作颜料系现代钛白赝品",
            ),
            suspects = listOf(
                RedactedSuspect("a_cheng", "程拍卖师", "首席主拍官", "声称 19:30–19:58 一直在前台主持前序拍品，全场目睹。", portraitId = "s_qin"),
                RedactedSuspect("a_xiao", "肖修复师", "特聘油画修复顾问", "声称 19:38 进准备室只擦了玻璃箱外框，绝未开箱也没碰画作。", portraitId = "s_bai"),
                RedactedSuspect("a_luo", "罗保安队长", "展厅安保负责人", "声称 19:30–19:50 在门外走廊值守，仅见肖修复师进出一次。", portraitId = "s_wu"),
                RedactedSuspect("a_meng", "孟收藏家", "特邀 VIP 竞拍嘉宾", "声称 19:25 起一直在二楼贵宾包厢品酒，有侍者作证。", portraitId = "s_jiang"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "a1", code = "证词 A-01", source = "肖修复师口供",
                    redactedHint = "关于 19:38 进入准备室与手提画筒的供述",
                    text = "肖修复师一口咬定：「19:38 我进去只是拿鹿皮布擦了擦玻璃外壳反光，恒湿箱门我连碰都没碰；我背的画筒里只装了几张空保护纸。」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "a2", code = "物证 B-02", source = "恒湿箱温湿度曲线",
                    redactedHint = "19:30–20:00 密闭展箱内部湿度传感记录",
                    text = "传感器曲线显示：19:30 封箱后箱内恒定 50% RH，但在 19:42 骤降至与室内一致的 34% RH 持续 90 秒——证明展箱在 19:42 被实实在在打开过！",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "a3", code = "物证 A-03", source = "赝品紫外光谱分析",
                    redactedHint = "台上假《雾港星月》颜料与快干剂检测",
                    text = "光谱分析显示：假画并非旧仿品，右下角补笔处检出未彻底挥发的「快干亚麻油 + 编号 TW-9 钛白荧光剂」，干燥时间不足 12 小时。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "a4", code = "物证 B-04", source = "修复工具箱成分核查",
                    redactedHint = "肖修复师随身修复颜料管与备份钥匙检查",
                    text = "稽查人员在肖修复师工具包里查获整管「编号 TW-9 钛白荧光剂」与同款快干亚麻油，且在准备室门框上方磁铁盒内发现了配制的备用展箱钥匙。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "a5", code = "物证 A-05", source = "手提画筒 X 光透视图",
                    redactedHint = "对肖修复师随身碳纤维画筒的安检透视",
                    text = "X 光透视震撼曝光：肖修复师声称只装保护纸的画筒竟是双层夹壁结构，内胆暗格里严丝合缝卷着一张带 19 世纪铅白底层的油画真迹！",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "a6", code = "物证 B-06", source = "前台与贵宾席核验表",
                    redactedHint = "程拍卖师、罗保安与孟收藏家的时间证明",
                    text = "录像核验确认：程拍卖师 19:30–19:58 全程站在聚光灯台上落槌；孟收藏家未离包厢；准备室走廊监控证实 19:30–19:50 仅肖修复师独自入室 7 分钟。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "a7", code = "物证 B-07", source = "画框暗扣微痕比对",
                    redactedHint = "恒湿箱内衬与备用钥匙齿痕鉴定",
                    text = "显微镜检出恒湿箱铜锁芯有新配黄铜钥匙刮痕，箱底绒布掉落一根与肖修复师白手套纤维完全吻合的蚕丝线头。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "a8", code = "物证 A-08", source = "地下画廊抵押催债函",
                    redactedHint = "肖修复师手机备份中恢复的加密函件",
                    text = "催债函披露：肖修复师因投资艺术品期货爆仓欠下八百万巨债，债主限他今晚交出《雾港星月》真迹抵债，否则将其移送法办。",
                    ownerSide = 0,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "ax1", clueA = "a1", clueB = "a2",
                    title = "19:42 开箱湿度骤降",
                    explanation = "肖修复师声称 19:38 进准备室只擦外壳未曾开箱，但 19:42 恒湿箱湿度从 50% 骤降至室内 34%，证明箱门在他独处时被打开了整整 90 秒！",
                    confrontationLine = "「肖修复师，恒湿箱 19:42 湿度瞬间从 50% 跌到 34% 整整 90 秒——当时屋里只有你一个人，你还敢说没开过箱？！」",
                    implicatesSuspectId = "a_xiao",
                ),
                RedactedContradiction(
                    id = "ax2", clueA = "a3", clueB = "a4",
                    title = "TW-9 钛白颜料同源",
                    explanation = "台上刚干不到 12 小时的假画检出特有 TW-9 钛白荧光剂，正是肖修复师随身工具箱里的独门颜料！",
                    confrontationLine = "「赝品上刚干不到半天的 TW-9 钛白荧光剂，和你工具包里那管颜料成分分毫不差——假画就是你亲手画的！」",
                    implicatesSuspectId = "a_xiao",
                ),
                RedactedContradiction(
                    id = "ax3", clueA = "a1", clueB = "a5",
                    title = "双层画筒暗格藏真迹",
                    explanation = "肖修复师谎称画筒里只有空保护纸，X 光却直接照出双层夹壁暗格里卷着 19 世纪铅白真迹！",
                    confrontationLine = "「你说画筒里只装了空保护纸？X 光清清楚楚照出你双层暗格里卷着的 19 世纪铅白真迹——人赃并获！」",
                    implicatesSuspectId = "a_xiao",
                ),
            ),
            culpritId = "a_xiao",
            methodOptions = listOf(
                RedactedChoice("ac_m1", "19:42 借除尘独处用私配钥匙开恒湿箱，将亲绘赝品换入并把真迹卷藏进双层画筒"),
                RedactedChoice("ac_m2", "20:00 推车上台经过幕布暗角时由保安顺手抽换画框"),
                RedactedChoice("ac_m3", "提前三天在仓库把赝品装入展箱并篡改鉴定证书"),
            ),
            correctMethodId = "ac_m1",
            motiveOptions = listOf(
                RedactedChoice("ac_v1", "艺术品期货爆仓欠下八百万巨债，被迫盗取真迹抵债"),
                RedactedChoice("ac_v2", "受孟收藏家重金收买故意搅黄拍卖压低流拍价"),
                RedactedChoice("ac_v3", "不满拍卖行拖欠修复顾问费，企图公开羞辱主拍官"),
            ),
            correctMotiveId = "ac_v1",
            truthSummary = "真凶是【肖修复师】。因期货爆仓背负八百万巨债，他连夜用自带 TW-9 钛白颜料赶制高仿赝品，19:38 借口给防弹恒湿箱除尘支开众人，19:42 用私配钥匙开箱完成调包，并把真迹卷入双层碳纤维画筒夹层，却被湿度曲线、颜料光谱与 X 光透视图彻底揭穿。",
        ),
        RedactedCase(
            id = CASE_LIGHTHOUSE,
            code = "案卷 #08",
            title = "孤岛灯塔的第七次雾笛",
            subtitle = "潮汐时间差 · 远程雾笛与高潮鞋印",
            coverAsset = "art/redacted/case_clocktower.webp",
            briefing = "大雾封岛夜，灯塔收藏家老严被发现遇害于码头货仓。岛上众人在 22:00 听见刺耳的第七次雾笛并随后发现尸体，四名登岛者在 22:00 时均身处餐厅互相作证——可码头潮汐水位线却揭露了一个令人震惊的时间差诡计！",
            timeline = listOf(
                "21:15  赵船长独自离开餐厅，称去检查防波堤缆绳",
                "21:20  孤岛迎来当晚最高满潮水位（+3.2m，淹没码头低阶）",
                "21:35  赵船长浑身带着水汽回到餐厅，与众人喝茶聊天",
                "22:00  灯塔第七次雾笛突然反常拉响长鸣，随后潮水已退至 +2.1m",
                "22:06  众人闻声赶往码头货仓，发现老严早已倒地身亡",
            ),
            suspects = listOf(
                RedactedSuspect("l_yan", "严少爷", "老严侄子 · 唯一亲属", "声称 21:00 起一直在餐厅弹琴，22:00 雾笛响时众人都在。", portraitId = "s_shen"),
                RedactedSuspect("l_zhao", "赵船长", "补给船船长 · 老严合伙人", "声称 21:15 仅在北防波堤绑缆绳，22:00 雾笛响时人在餐厅。", portraitId = "s_tang"),
                RedactedSuspect("l_ning", "宁医生", "驻岛随行医师", "声称 21:00–22:00 在医务室整理药柜，21:50 进入餐厅。", portraitId = "s_lu"),
                RedactedSuspect("l_mei", "梅厨娘", "灯塔老管家", "声称 21:00–22:00 在厨房与餐厅准备宵夜，从未去过码头。", portraitId = "s_chen"),
            ),
            clues = listOf(
                RedactedClue(
                    id = "l1", code = "证词 A-01", source = "赵船长口供",
                    redactedHint = "关于 21:15 外出路线与 22:00 案发时间的辩解",
                    text = "赵船长冷笑辩称：「22:00 雾笛拉响那会儿我正和大家坐在餐厅喝茶！至于 21:15 我只去了北侧防波堤紧缆绳，根本没靠近过南码头货仓！」",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "l2", code = "物证 B-02", source = "孤岛潮汐水位曲线图",
                    redactedHint = "海事局实测 21:00–22:30 潮位升降记录",
                    text = "潮汐曲线证实：当晚 21:20 迎来最高满潮（+3.2m，刚好漫过南码头货仓门前石阶），到 22:00 潮水已退落至 +2.1m，石阶完全干涸！",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "l3", code = "物证 A-03", source = "南码头货仓勘验图",
                    redactedHint = "死前挣扎水痕、血迹冲刷线与铁钩残漆",
                    text = "现场勘验惊现铁证：货仓门口石阶上的凶手撤离脚印边缘被海水冲刷半融，水线高达 +3.1m；凶器船用铁钩柄上蹭落着一块鲜红防锈漆。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "l4", code = "物证 B-04", source = "雾笛控制箱电路勘验",
                    redactedHint = "灯塔第七次雾笛为何在 22:00 自动长鸣",
                    text = "电工拆检发现雾笛开关箱被人并联了一块延时 40 分钟的船用机械定时继电器（设定于 21:20 触发、22:00 准时拉响长鸣误导众人听觉时间）。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "l5", code = "物证 A-05", source = "补给船工具间与漆面核查",
                    redactedHint = "赵船长补给船甲板漆色与定时继电器来源",
                    text = "核查发现：岛上唯有赵船长的补给船使用同型号船用定时继电器（备件箱恰好少了一块），且其船舷与铁钩收纳架涂的正是同批号鲜红防锈漆！",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "l6", code = "物证 B-06", source = "餐厅与北防波堤核验",
                    redactedHint = "其余三人不在场证明及北防波堤缆绳状态",
                    text = "查验确认：21:10–21:40 严少爷、梅厨娘与宁医生均有互证；北防波堤缆绳结上积满干盐霜，当晚根本无人触碰过！",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "l7", code = "物证 B-07", source = "赵船长胶靴泥沙检验",
                    redactedHint = "21:35 回餐厅时靴底残留的海砂成分",
                    text = "赵船长 21:35 脱在门口的防滑胶靴齿缝里嵌着南码头独有的黑玄武岩碎砂与湿润铁锈末，与北防波堤白砂完全不同。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "l8", code = "物证 A-08", source = "走私账册与举报信草稿",
                    redactedHint = "老严锁在货仓铁盒里的海运审计记录",
                    text = "审计草稿揭露：老严查实赵船长长期借补给船名义走私珍贵海洋文物并虚报保险，准备明早雾散后向海事警方实名举报。",
                    ownerSide = 0,
                ),
            ),
            contradictions = listOf(
                RedactedContradiction(
                    id = "lx1", clueA = "l2", clueB = "l3",
                    title = "高潮水线戳穿死亡时间",
                    explanation = "货仓门口凶手脚印被 +3.1m 海水冲刷，但 22:00 潮位已退到 +2.1m！证明真正行凶时间是 21:20 满潮时分，22:00 的雾笛纯属时间诡计！",
                    confrontationLine = "「22:00 潮水早就退到 2.1 米了！货仓门口那串被 3.1 米高潮冲融的脚印铁证如山——真正案发是在 21:20，正是你离席的那段时间！」",
                    implicatesSuspectId = "l_zhao",
                ),
                RedactedContradiction(
                    id = "lx2", clueA = "l4", clueB = "l5",
                    title = "40 分钟定时雾笛继电器",
                    explanation = "雾笛控制箱被并联了 40 分钟延时船用继电器，恰好与赵船长补给船备件箱丢失的型号完全一致！",
                    confrontationLine = "「雾笛箱里多出一块 40 分钟延时船用继电器，正好和你船上少掉的那块同型号——是你 21:20 行凶后定时制造了 22:00 的假警报！」",
                    implicatesSuspectId = "l_zhao",
                ),
                RedactedContradiction(
                    id = "lx3", clueA = "l1", clueB = "l7",
                    title = "南码头玄武岩黑砂靴印",
                    explanation = "赵船长谎称 21:15 只去过白砂北防波堤，胶靴齿缝里却嵌着南码头货仓独有的玄武岩黑砂与铁锈末！",
                    confrontationLine = "「北防波堤全是白砂，缆绳结满干盐霜根本没人动过——你胶靴缝里的南码头黑玄武岩砂已经彻底出卖了你！」",
                    implicatesSuspectId = "l_zhao",
                ),
            ),
            culpritId = "l_zhao",
            methodOptions = listOf(
                RedactedChoice("lh_m1", "21:20 满潮时在南码头货仓行凶，并在雾笛箱接入 40 分钟延时继电器伪造 22:00 不在场证明"),
                RedactedChoice("lh_m2", "22:00 趁大雾用渔网从灯塔顶层将老严推落防波堤"),
                RedactedChoice("lh_m3", "21:50 在老严的夜间安神茶中下入河豚毒素"),
            ),
            correctMethodId = "lh_m1",
            motiveOptions = listOf(
                RedactedChoice("lh_v1", "借补给船走私海洋文物败露，阻止老严明早向海事警方实名举报"),
                RedactedChoice("lh_v2", "觊觎灯塔古董藏品，企图抢走家族继承权"),
                RedactedChoice("lh_v3", "因医疗费结算纠纷怀恨在心报复老严"),
            ),
            correctMotiveId = "lh_v1",
            truthSummary = "真凶是【赵船长】。为掩盖走私海洋文物罪行，他趁 21:15 借口查缆绳潜赴南码头货仓在 21:20 满潮时杀害老严，同时在灯塔雾笛控制箱接入 40 分钟船用延时继电器，21:35 回到餐厅与众人同坐，借 22:00 响起的第七次雾笛伪造不在场证明，却被潮汐高水位冲刷线与南码头黑砂胶靴彻底击破。",
        ),
    )

    fun find(caseId: String?): RedactedCase =
        cases.firstOrNull { it.id == caseId } ?: cases.first()

    /** 根据 seed 稳定挑选案卷（也允许通过 caseIndex 明确指定）。 */
    fun pickForSeed(seed: Long, caseIndex: Int = 0): RedactedCase {
        if (caseIndex in cases.indices) return cases[caseIndex]
        val idx = ((seed % cases.size) + cases.size).toInt() % cases.size
        return cases[idx]
    }
}

internal class RedactedGameEngine(
    override val definition: GameDefinition,
) : PlayFunGameEngine {

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override val hasBoardSizeOption: Boolean = false

    override fun sanitizeBoardSize(value: Int): Int =
        if (value in 1..RedactedCaseLibrary.cases.size) value else 1

    override fun boardLabel(boardSize: Int): String =
        RedactedCaseLibrary.cases.getOrNull(sanitizeBoardSize(boardSize) - 1)?.code ?: "案卷 #01"

    override fun detailStatsKey(boardSize: Int): String = definition.id

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = options.playFunLocalSide()
        val caseIndex = (options["caseIndex"]?.toIntOrNull()?.let { it - 1 })
            ?: (options[PLAYFUN_OPTION_BOARD_SIZE]?.toIntOrNull()?.let { it - 1 })
            ?: 0
        val selectedCase = if (options.containsKey("caseId")) {
            RedactedCaseLibrary.find(options["caseId"])
        } else {
            RedactedCaseLibrary.cases.getOrElse(caseIndex.coerceIn(0, RedactedCaseLibrary.cases.lastIndex)) {
                RedactedCaseLibrary.cases.first()
            }
        }
        val board = RedactedBoardState(caseId = selectedCase.id)
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = RedactedCaseLibrary.cases.indexOfFirst { it.id == selectedCase.id }.coerceAtLeast(0) + 1,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(board),
        )
    }

    internal fun decodeBoard(state: GameStateEnvelope): RedactedBoardState =
        runCatching { playFunJson.decodeFromString<RedactedBoardState>(state.boardJson) }
            .getOrElse { RedactedBoardState(caseId = RedactedCaseLibrary.CASE_CLOCKTOWER) }

    /** 离线理论可见矛盾（用于单元测试可解性检查）。 */
    internal fun activeContradictions(
        caseData: RedactedCase,
        revealedIds: Set<String>,
    ): List<RedactedContradiction> = caseData.contradictions.filter {
        it.clueA in revealedIds && it.clueB in revealedIds
    }

    /** 玩家已亲手通过红线举证击破的矛盾列表。 */
    internal fun provenContradictions(
        caseData: RedactedCase,
        provenIds: Set<String>,
    ): List<RedactedContradiction> = caseData.contradictions.filter { it.id in provenIds }

    /**
     * 真正双盲可见性判定：
     * - 单人模式或已结案：只要已拆封（或结案）即可查看完整图表与正文；
     * - 双人联机未结案：仅可查看「己方已拆封」或「搭档通过限量加密传真共享」的档案；
     *   搭档已拆封但未传真的档案，本机绝对看不到具体内容，必须口头沟通核对！
     */
    internal fun canViewClueContent(
        state: GameStateEnvelope,
        board: RedactedBoardState,
        clue: RedactedClue,
    ): Boolean {
        if (state.finished) return true
        if (clue.id !in board.revealedIds) return false
        if (state.mode == GameMode.SINGLE) return true
        return clue.ownerSide == state.localSide || clue.id in board.sharedClueIds
    }

    internal fun detectiveGrade(
        state: GameStateEnvelope,
        board: RedactedBoardState,
    ): String {
        if (!state.finished) return "侦查中"
        if (state.result != HistoryResult.WIN) return "C 级 · 悬案未决"
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val proven = board.provenContradictionIds.size
        val methodOk = board.accusedMethodId == caseData.correctMethodId
        val motiveOk = board.accusedMotiveId == caseData.correctMotiveId
        val fullIndictment = methodOk && motiveOk
        return when {
            fullIndictment && proven >= 2 && board.credits >= RedactedBoardState.MAX_CREDITS -> "S+ · 传奇神探"
            proven >= 2 && board.credits >= RedactedBoardState.MAX_CREDITS -> "S 级 · 神探"
            (fullIndictment || proven >= 1) && board.credits >= 2 -> "A 级 · 资深探员"
            else -> "B 级 · 见习侦探"
        }
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (action == ACTION_DROP) {
            return handleDrop(state, params, nowMillis)
        }
        if (action == ACTION_CLEAR_SELECTION) {
            val board = decodeBoard(state)
            if (board.selectedClueId == null) return GameStepResult(state, false)
            val newBoard = board.copy(selectedClueId = null, revision = board.revision + 1)
            return GameStepResult(
                state.copy(boardJson = playFunJson.encodeToString(newBoard)),
                true,
                "已取消选中线索",
            )
        }
        if (state.finished) {
            // 结案后仍允许点击软木墙卡片查看全文，但不修改对局结果。
            val clueId = params["clueId"].orEmpty().ifBlank { params["itemId"].orEmpty() }
            if (clueId.isNotBlank()) {
                val board = decodeBoard(state)
                val newBoard = board.copy(selectedClueId = clueId, revision = board.revision + 1)
                return GameStepResult(
                    state.copy(boardJson = playFunJson.encodeToString(newBoard)),
                    true,
                )
            }
            return GameStepResult(state, false, "本案已结案")
        }
        return when (action) {
            ACTION_REVEAL -> handleReveal(state, params["clueId"].orEmpty(), nowMillis, isRemote = false)
            ACTION_FAX_SHARE -> handleFaxShare(state, params["clueId"].orEmpty(), nowMillis, isRemote = false)
            ACTION_PING -> handlePing(state, params["clueId"].orEmpty(), nowMillis, isRemote = false, remoteSide = null)
            ACTION_LINK -> handleLink(
                state = state,
                clueA = params["clueA"].orEmpty(),
                clueB = params["clueB"].orEmpty(),
                nowMillis = nowMillis,
                isRemote = false,
            )
            ACTION_ACCUSE -> handleAccuse(
                state = state,
                suspectId = params["suspectId"].orEmpty(),
                methodId = params["methodId"]?.ifBlank { null },
                motiveId = params["motiveId"]?.ifBlank { null },
                nowMillis = nowMillis,
                isRemote = false,
            )
            PLAYFUN_ACTION_TAP -> {
                val faxClueId = params["faxClueId"].orEmpty()
                val pingClueId = params["pingClueId"].orEmpty()
                val clueId = params["clueId"].orEmpty().ifBlank { params["itemId"].orEmpty() }
                val suspectId = params["suspectId"].orEmpty()
                when {
                    faxClueId.isNotBlank() -> handleFaxShare(state, faxClueId, nowMillis, isRemote = false)
                    pingClueId.isNotBlank() -> handlePing(state, pingClueId, nowMillis, isRemote = false, remoteSide = null)
                    clueId.isNotBlank() -> handleBoardCardTap(state, clueId, nowMillis)
                    suspectId.isNotBlank() -> handleAccuse(
                        state = state,
                        suspectId = suspectId,
                        methodId = params["methodId"]?.ifBlank { null },
                        motiveId = params["motiveId"]?.ifBlank { null },
                        nowMillis = nowMillis,
                        isRemote = false,
                    )
                    else -> GameStepResult(state, false)
                }
            }
            else -> GameStepResult(state, false)
        }
    }

    /**
     * 软木证据墙卡片点击：
     * - 未解密 -> 直接拆封揭开黑条并选中阅读；
     * - 已解密且未选中其他卡 -> 锁定为红线起点；
     * - 再次点自己 -> 取消锁定；
     * - 已锁定另一张已解密卡 -> 自动发起红线举证！
     */
    private fun handleBoardCardTap(
        state: GameStateEnvelope,
        clueId: String,
        nowMillis: Long,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val clue = caseData.clues.firstOrNull { it.id == clueId }
            ?: return GameStepResult(state, false, "未找到对应机密档案")
        if (clue.id !in board.revealedIds) {
            return handleReveal(state, clue.id, nowMillis, isRemote = false)
        }
        val currentSelected = board.selectedClueId
        if (currentSelected == null) {
            val newBoard = board.copy(selectedClueId = clue.id, revision = board.revision + 1)
            return GameStepResult(
                state.copy(boardJson = playFunJson.encodeToString(newBoard)),
                true,
                "已锁定「${clue.code}」：再点另一张已解密档案即可拉红线举证",
            )
        }
        if (currentSelected == clue.id) {
            val newBoard = board.copy(selectedClueId = null, revision = board.revision + 1)
            return GameStepResult(
                state.copy(boardJson = playFunJson.encodeToString(newBoard)),
                true,
                "已取消锁定",
            )
        }
        return handleLink(state, currentSelected, clue.id, nowMillis, isRemote = false)
    }

    private fun handleDrop(
        state: GameStateEnvelope,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        val clueId = params["itemId"].orEmpty().ifBlank { params["clueId"].orEmpty() }
        val x = params["dropX"]?.toFloatOrNull()?.coerceIn(0.12f, 0.88f)
        val y = params["dropY"]?.toFloatOrNull()?.coerceIn(0.18f, 0.84f)
        if (clueId.isBlank() || x == null || y == null) return GameStepResult(state, false)
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        if (caseData.clues.none { it.id == clueId }) return GameStepResult(state, false)
        val newPositions = board.cardPositions + (clueId to listOf(x, y))
        val newBoard = board.copy(
            cardPositions = newPositions,
            revision = board.revision + 1,
        )
        return GameStepResult(
            state.copy(
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(newBoard),
            ),
            true,
        )
    }

    private fun handleReveal(
        state: GameStateEnvelope,
        clueId: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val clue = caseData.clues.firstOrNull { it.id == clueId }
            ?: return GameStepResult(state, false, "未找到对应机密条目")
        if (clue.id in board.revealedIds) {
            return GameStepResult(state, false, "该线索已拆封归档")
        }
        if (state.mode == GameMode.LAN_2P && !isRemote && clue.ownerSide != state.localSide) {
            val ownerName = if (clue.ownerSide == 0) "探员 A（房主）" else "探员 B（搭档）"
            return GameStepResult(state, false, "权限受限：该黑条仅限 $ownerName 拆封归档")
        }
        val filerTag = when {
            state.mode == GameMode.SINGLE -> "单人"
            clue.ownerSide == 0 -> "探员A"
            else -> "探员B"
        }
        val newRevealed = board.revealedIds + clue.id
        val newBoard = board.copy(
            revealedIds = newRevealed,
            filedBy = board.filedBy + (clue.id to filerTag),
            selectedClueId = if (!isRemote) clue.id else board.selectedClueId,
            lastMoveToken = "$TOKEN_REVEAL:${clue.id}",
            revision = board.revision + 1,
        )
        val updated = state.copy(
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        return GameStepResult(updated, true, "已拆封「${clue.code} · ${clue.source}」——可查阅下方笔录或与其他证据拉红线举证")
    }

    private fun handleLink(
        state: GameStateEnvelope,
        clueA: String,
        clueB: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        if (clueA.isBlank() || clueB.isBlank() || clueA == clueB) {
            return GameStepResult(state, false, "请选择两条不同的已拆封线索")
        }
        if (clueA !in board.revealedIds || clueB !in board.revealedIds) {
            return GameStepResult(state, false, "两条线索均需先拆封后才能拉红线举证")
        }
        val match = caseData.contradictions.firstOrNull { c ->
            (c.clueA == clueA && c.clueB == clueB) || (c.clueA == clueB && c.clueB == clueA)
        }
        if (match == null) {
            val nextCredits = (board.credits - 1).coerceAtLeast(0)
            val newBoard = board.copy(
                credits = nextCredits,
                selectedClueId = if (!isRemote) null else board.selectedClueId,
                lastConfrontation = "举证未成立：这两份档案之间暂未发现直接逻辑矛盾（剩余调查信用 $nextCredits/${RedactedBoardState.MAX_CREDITS}）。试着将某位嫌疑人的口供与现场物证对照！",
                lastMoveToken = "$TOKEN_MISS:$clueA+$clueB",
                revision = board.revision + 1,
            )
            val updated = state.copy(
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(newBoard),
            )
            return GameStepResult(
                updated,
                true,
                "红线举证未成立（信用 $nextCredits/${RedactedBoardState.MAX_CREDITS}），请换一组线索对照",
            )
        }
        if (match.id in board.provenContradictionIds) {
            val newBoard = board.copy(selectedClueId = clueB, revision = board.revision + 1)
            return GameStepResult(
                state.copy(boardJson = playFunJson.encodeToString(newBoard)),
                true,
                "「${match.title}」早已红线归档",
            )
        }
        val newProven = board.provenContradictionIds + match.id
        val newBoard = board.copy(
            provenContradictionIds = newProven,
            selectedClueId = null,
            lastConfrontation = "⚡ 证词击破【${match.title}】：${match.confrontationLine}",
            lastMoveToken = "$TOKEN_LINK:${match.clueA}+${match.clueB}",
            revision = board.revision + 1,
        )
        val updated = state.copy(
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        return GameStepResult(
            updated,
            true,
            "⚡ 红线击破谎言！【${match.title}】已串联上墙",
        )
    }

    /**
     * 限量「加密传真」：双人真双盲模式下，每案仅限 1 次将己方已拆封的一份复杂图纸/表格
     * 传真解密给搭档查看；双方通过 LAN token 同步。
     */
    private fun handleFaxShare(
        state: GameStateEnvelope,
        clueId: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val clue = caseData.clues.firstOrNull { it.id == clueId }
            ?: return GameStepResult(state, false, "未找到对应档案")
        if (clue.id !in board.revealedIds) {
            return GameStepResult(state, false, "请先拆封该档案后再传真给搭档")
        }
        if (clue.id in board.sharedClueIds) {
            return GameStepResult(state, false, "该档案已加密传真给搭档")
        }
        if (!isRemote && state.mode == GameMode.LAN_2P && clue.ownerSide != state.localSide) {
            return GameStepResult(state, false, "只能传真己方权限下的档案给搭档")
        }
        if (board.sharedClueIds.size >= RedactedBoardState.MAX_FAX_SHARES) {
            return GameStepResult(state, false, "本案加密传真额度已用尽（每案限 ${RedactedBoardState.MAX_FAX_SHARES} 份）")
        }
        val newBoard = board.copy(
            sharedClueIds = board.sharedClueIds + clue.id,
            lastConfrontation = "📠 加密传真已送达：「${clue.code} · ${clue.source}」现已向搭档解密共享！",
            lastMoveToken = "$TOKEN_FAX:${clue.id}",
            revision = board.revision + 1,
        )
        val updated = state.copy(
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        return GameStepResult(updated, true, "📠 已将「${clue.code} · ${clue.source}」加密传真给搭档")
    }

    /**
     * 搭档信号灯（Ping）：口头沟通时点亮对方软木墙上对应档案的金色脉冲提示，
     * 快速对齐「我正在说你那张 B-04」。
     */
    private fun handlePing(
        state: GameStateEnvelope,
        clueId: String,
        nowMillis: Long,
        isRemote: Boolean,
        remoteSide: Int?,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val clue = caseData.clues.firstOrNull { it.id == clueId }
            ?: return GameStepResult(state, false, "未找到对应档案")
        val senderSide = if (isRemote) {
            remoteSide ?: (1 - state.localSide)
        } else {
            state.localSide
        }
        val senderName = if (senderSide == 0) "探员 A" else "探员 B"
        val newBoard = board.copy(
            pingedClueId = clue.id,
            pingedBySide = senderSide,
            lastMoveToken = "$TOKEN_PING:${clue.id}:$senderSide",
            revision = board.revision + 1,
        )
        val updated = state.copy(
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        return GameStepResult(updated, true, "🔔 $senderName 已在软木墙标亮「${clue.code} · ${clue.source}」")
    }

    private fun handleAccuse(
        state: GameStateEnvelope,
        suspectId: String,
        methodId: String?,
        motiveId: String?,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val suspect = caseData.suspects.firstOrNull { it.id == suspectId }
            ?: return GameStepResult(state, false, "未找到对应嫌疑人")
        val validMethod = methodId?.takeIf { id -> caseData.methodOptions.any { it.id == id } }
        val validMotive = motiveId?.takeIf { id -> caseData.motiveOptions.any { it.id == id } }
        val correct = suspect.id == caseData.culpritId
        val methodBonus = if (correct && validMethod == caseData.correctMethodId) 150 else 0
        val motiveBonus = if (correct && validMotive == caseData.correctMotiveId) 120 else 0
        val revealedCount = board.revealedIds.size
        val provenCount = board.provenContradictionIds.size
        val score = if (correct) {
            (600 + provenCount * 150 + board.credits * 60 + methodBonus + motiveBonus - revealedCount * 25)
                .coerceIn(300, 1500)
        } else {
            0
        }
        val accuseToken = if (validMethod != null || validMotive != null) {
            "$TOKEN_ACCUSE:${suspect.id}|${validMethod.orEmpty()}|${validMotive.orEmpty()}"
        } else {
            "$TOKEN_ACCUSE:${suspect.id}"
        }
        val newBoard = board.copy(
            accusedSuspectId = suspect.id,
            accusedMethodId = validMethod,
            accusedMotiveId = validMotive,
            selectedClueId = null,
            pingedClueId = null,
            lastMoveToken = accuseToken,
            revision = board.revision + 1,
        )
        val updated = state.copy(
            finished = true,
            result = if (correct) HistoryResult.WIN else HistoryResult.LOSE,
            score = score,
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        val grade = detectiveGrade(updated, newBoard)
        val msg = if (correct) {
            "🎉 破案成功！真凶正是「${suspect.name}」 · $grade（$score 分）"
        } else {
            val realName = caseData.suspects.firstOrNull { it.id == caseData.culpritId }?.name.orEmpty()
            "指认失误：「${suspect.name}」并非真凶，真正凶手是「$realName」"
        }
        return GameStepResult(updated, true, msg)
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? = decodeBoard(state).lastMoveToken

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, false)
        val parts = token.split(":", limit = 2)
        if (parts.size != 2) return GameStepResult(state, false)
        return when (parts[0]) {
            TOKEN_REVEAL -> handleReveal(state, parts[1], nowMillis, isRemote = true)
            TOKEN_FAX -> handleFaxShare(state, parts[1], nowMillis, isRemote = true)
            TOKEN_PING -> {
                val p = parts[1].split(":", limit = 2)
                handlePing(
                    state = state,
                    clueId = p[0],
                    nowMillis = nowMillis,
                    isRemote = true,
                    remoteSide = p.getOrNull(1)?.toIntOrNull(),
                )
            }
            TOKEN_LINK, TOKEN_MISS -> {
                val pair = parts[1].split("+", limit = 2)
                if (pair.size != 2) GameStepResult(state, false)
                else handleLink(state, pair[0], pair[1], nowMillis, isRemote = true)
            }
            TOKEN_ACCUSE -> {
                val seg = parts[1].split("|")
                handleAccuse(
                    state = state,
                    suspectId = seg.getOrNull(0).orEmpty(),
                    methodId = seg.getOrNull(1)?.ifBlank { null },
                    motiveId = seg.getOrNull(2)?.ifBlank { null },
                    nowMillis = nowMillis,
                    isRemote = true,
                )
            }
            else -> GameStepResult(state, false)
        }
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val revealedSet = board.revealedIds.toSet()
        val provenList = provenContradictions(caseData, board.provenContradictionIds.toSet())
        val bustedClueIds = provenList.flatMap { listOf(it.clueA, it.clueB) }.toSet()

        val items = caseData.clues.mapIndexed { idx, clue ->
            val defaultPos = DEFAULT_SLOTS.getOrElse(idx) { 0.5f to 0.5f }
            val customPos = board.cardPositions[clue.id]
            val cx = customPos?.getOrNull(0)?.coerceIn(0.12f, 0.88f) ?: defaultPos.first
            val cy = customPos?.getOrNull(1)?.coerceIn(0.18f, 0.84f) ?: defaultPos.second
            val rot = DEFAULT_ROTATIONS.getOrElse(idx) { 0f }
            val revealed = clue.id in revealedSet || state.finished
            val isSelected = !state.finished && board.selectedClueId == clue.id
            val isBusted = clue.id in bustedClueIds
            val canReveal = !state.finished && !revealed &&
                (state.mode == GameMode.SINGLE || clue.ownerSide == state.localSide)

            val artAsset = when {
                !revealed -> RedactedCaseLibrary.ART_CARD_SEALED
                isBusted -> RedactedCaseLibrary.ART_CARD_BUSTED
                clue.isEvidence -> RedactedCaseLibrary.ART_CARD_EVIDENCE
                else -> RedactedCaseLibrary.ART_CARD_TESTIMONY
            }
            val tone = when {
                !revealed -> PluginMotionTone.MUTED
                isSelected -> PluginMotionTone.TERTIARY
                isBusted -> PluginMotionTone.NEGATIVE
                else -> PluginMotionTone.PRIMARY
            }
            val leadingText = when {
                isSelected -> "📌 已锁定"
                !revealed -> clue.code
                isBusted -> "⚡ ${clue.code}"
                else -> clue.code
            }
            val label = when {
                !revealed -> "████ 机密"
                else -> clue.source
            }
            val subLabel = when {
                !revealed && canReveal -> "点此拆封"
                !revealed -> if (clue.ownerSide == 0) "限探员A" else "限探员B"
                isSelected -> "点另一卡举证"
                isBusted -> "已红线击破"
                else -> if (clue.isEvidence) "物证 · 可拖拽" else "口供 · 可拖拽"
            }

            PluginMotionItem(
                id = clue.id,
                x = cx,
                y = cy,
                widthFraction = 0.22f,
                heightFraction = 0.36f,
                shape = PluginMotionShape.CARD,
                motion = PluginMotionStyle.SPRING,
                label = label,
                subLabel = subLabel,
                leadingText = leadingText,
                artAsset = artAsset,
                tone = tone,
                level = if (isSelected) 11 else 0,
                zIndex = if (isSelected) 20 else idx + 1,
                merged = isBusted,
                interactive = true,
                draggable = !state.finished,
                rotation = rot,
                overlayLabels = true,
                params = mapOf("gameId" to GameCatalog.ID_REDACTED, "clueId" to clue.id),
            )
        }

        val edges = buildList {
            provenList.forEach { c ->
                add(
                    PluginMotionEdge(
                        id = "edge-${c.id}",
                        fromId = c.clueA,
                        toId = c.clueB,
                        label = c.title,
                        tone = PluginMotionTone.NEGATIVE,
                        dashed = false,
                        strokeWidthDp = 2.8f,
                    ),
                )
            }
            // 结案后用虚线补全玩家漏掉的矛盾，方便复盘全局。
            if (state.finished) {
                val provenSet = board.provenContradictionIds.toSet()
                caseData.contradictions.filter { it.id !in provenSet }.forEach { c ->
                    add(
                        PluginMotionEdge(
                            id = "edge-missed-${c.id}",
                            fromId = c.clueA,
                            toId = c.clueB,
                            label = "漏查：${c.title}",
                            tone = PluginMotionTone.TERTIARY,
                            dashed = true,
                            strokeWidthDp = 2.2f,
                        ),
                    )
                }
            }
        }

        val subtitle = when {
            state.finished -> "本案已结案 · 实线为已击破红线，虚线为未发掘矛盾"
            board.selectedClueId != null -> "已锁定 1 张线索卡：再点另一张已拆封档案即可拉红线举证（拖动卡片可整理证据墙）"
            else -> "点击黑封条拆封线索；依次点选两张已拆封档案可拉红线举证；按住拖动可整理软木墙"
        }

        return PluginMotionBoardData(
            layout = PluginMotionLayout.NORMALIZED,
            rows = 2,
            cols = 4,
            items = items,
            edges = edges,
            subtitle = subtitle,
            locked = false,
            revision = board.revision,
            defaultMotion = PluginMotionStyle.SPRING,
            defaultDurationMs = 220,
            backgroundAsset = RedactedCaseLibrary.ART_CORKBOARD,
        )
    }

    /** 生成 3D 翻页机密卷宗（bookReader 数据源）。 */
    internal fun buildDossierBook(state: GameStateEnvelope): PluginBookData {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val revealedSet = board.revealedIds.toSet()
        val provenList = provenContradictions(caseData, board.provenContradictionIds.toSet())
        val implicatedIds = provenList.map { it.implicatesSuspectId }.toSet()

        val p1 = PluginBookPage(
            id = "p-brief",
            paperAsset = RedactedCaseLibrary.ART_PAPER,
            headerArtAsset = RedactedCaseLibrary.ART_STAMP_SECRET,
            dateStamp = "${caseData.code} · 绝密勘验档案",
            badge = caseData.subtitle,
            title = "《${caseData.title}》案发简报",
            subtitle = "机密等级：绝密  |  状态：${if (state.finished) detectiveGrade(state, board) else "侦查中"}",
            body = buildString {
                appendLine("【案情摘要】")
                appendLine(caseData.briefing)
                appendLine()
                appendLine("【案发关键时间线】")
                caseData.timeline.forEach { appendLine("• $it") }
            }.trim(),
            footer = "向右滑动翻阅嫌疑人供述档案 →",
            tags = listOf(caseData.code, "时间线", "现场勘验"),
            stickers = listOf(
                PluginBookSticker(
                    id = "st-secret",
                    artAsset = RedactedCaseLibrary.ART_STAMP_SECRET,
                    x = 0.82f,
                    y = 0.16f,
                    widthFraction = 0.24f,
                    rotation = -14f,
                ),
            ),
        )

        val p2 = PluginBookPage(
            id = "p-suspects",
            paperAsset = RedactedCaseLibrary.ART_PAPER,
            dateStamp = "卷宗二 · 相关人物",
            badge = "共 ${caseData.suspects.size} 名嫌疑人",
            title = "嫌疑人供述与不在场证明",
            subtitle = "请比对下方证词与软木证据墙上的现场物证",
            body = buildString {
                caseData.suspects.forEachIndexed { i, s ->
                    val statusTag = when {
                        state.finished && s.id == caseData.culpritId -> "【真凶】"
                        s.id in implicatedIds -> "【⚡ 证词已击破】"
                        else -> "【在查】"
                    }
                    appendLine("${i + 1}. ${s.name}（${s.role}）$statusTag")
                    appendLine("   不在场声明：${s.alibiSummary}")
                    appendLine()
                }
            }.trim(),
            footer = "继续翻页查看 A / B 系列涂黑笔录 →",
            tags = listOf("人物档案", "不在场证明"),
        )

        fun buildCluePage(pageId: String, seriesLabel: String, side: Int): PluginBookPage {
            val scoped = caseData.clues.filter { it.ownerSide == side }
            val revealedCount = scoped.count { it.id in revealedSet || state.finished }
            return PluginBookPage(
                id = pageId,
                paperAsset = RedactedCaseLibrary.ART_PAPER,
                dateStamp = "机密笔录 · $seriesLabel",
                badge = "已拆封 $revealedCount / ${scoped.size}",
                title = "$seriesLabel 调查笔录与物证",
                subtitle = "未拆封段落以黑条涂抹，请在软木证据墙点击揭开",
                body = buildString {
                    scoped.forEach { clue ->
                        val revealed = clue.id in revealedSet || state.finished
                        val viewable = canViewClueContent(state, board, clue)
                        if (viewable) {
                            appendLine("■ ${clue.code} · ${clue.source}")
                            appendLine("  ${clue.text}")
                        } else if (revealed) {
                            appendLine("■ ${clue.code} · ${clue.source}")
                            appendLine("  【双盲加密】搭档已检视该档案，请通过口头比对细节，或由搭档使用加密传真共享。")
                        } else {
                            appendLine("■ ${clue.code} · ████████")
                            appendLine("  【机密涂黑】${clue.redactedHint}：████████████████████")
                        }
                        appendLine()
                    }
                }.trim(),
                footer = "双人合作模式下，A/B 系列分属两位探员互斥拆封",
                tags = listOf(seriesLabel, "涂黑档案"),
            )
        }

        val p3 = buildCluePage("p-series-a", "A 系列", 0)
        val p4 = buildCluePage("p-series-b", "B 系列", 1)

        val p5 = PluginBookPage(
            id = "p-verdict",
            paperAsset = RedactedCaseLibrary.ART_PAPER,
            headerArtAsset = if (state.finished) RedactedCaseLibrary.ART_STAMP_CLOSED else RedactedCaseLibrary.ART_STAMP_BUSTED,
            dateStamp = if (state.finished) "结案归档 · CASE CLOSED" else "质证进展",
            badge = "已击破 ${provenList.size} / ${caseData.contradictions.size}",
            title = if (state.finished) "结案报告：${detectiveGrade(state, board)}" else "红线质证记录",
            subtitle = if (state.finished) "推理得分：${state.score} 分" else "在软木证据墙依次点选两条冲突证据即可拉出红线",
            body = buildString {
                if (provenList.isEmpty()) {
                    appendLine("尚未击破任何证词谎言。")
                    appendLine("提示：回到软木证据墙，拆封黑条后对比口供与物证，依次点选两条互相矛盾的线索卡即可拉起红线！")
                } else {
                    provenList.forEachIndexed { idx, c ->
                        appendLine("⚡ 击破 #${idx + 1}：${c.title}")
                        appendLine("  ${c.explanation}")
                        appendLine("  质证：${c.confrontationLine}")
                        appendLine()
                    }
                }
                if (state.finished) {
                    appendLine("━━━━━━━━ 案件真相还原 ━━━━━━━━")
                    appendLine(caseData.truthSummary)
                }
            }.trim(),
            footer = if (state.finished) "本案已封存归档" else "返回软木证据墙继续搜证与指认",
            tags = if (state.finished) listOf("结案", detectiveGrade(state, board)) else listOf("质证台"),
            stickers = if (state.finished) {
                listOf(
                    PluginBookSticker(
                        id = "st-closed",
                        artAsset = RedactedCaseLibrary.ART_STAMP_CLOSED,
                        x = 0.80f,
                        y = 0.78f,
                        widthFraction = 0.28f,
                        rotation = -16f,
                    ),
                )
            } else {
                emptyList()
            },
        )

        return PluginBookData(
            title = "${caseData.code}《${caseData.title}》",
            subtitle = caseData.subtitle,
            deskAsset = RedactedCaseLibrary.ART_DESK,
            coverAsset = caseData.coverAsset,
            coverBadge = "${caseData.code} · 绝密",
            initialPageIndex = if (state.finished) 5 else 0,
            pages = listOf(p1, p2, p3, p4, p5),
        )
    }

    override fun renderMetrics(
        state: GameStateEnvelope,
        viewerId: String,
    ): List<PluginMetric> {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val provenCount = board.provenContradictionIds.size
        val creditTone = when {
            board.credits <= 1 -> PluginDataTone.NEGATIVE
            board.credits == 2 -> PluginDataTone.NEUTRAL
            else -> PluginDataTone.POSITIVE
        }
        return listOf(
            PluginMetric("当前卷宗", caseData.code),
            PluginMetric("已拆封", "${board.revealedIds.size} / ${caseData.clues.size}"),
            PluginMetric(
                "红线击破",
                "$provenCount / ${caseData.contradictions.size}",
                tone = if (provenCount > 0) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
            ),
            PluginMetric(
                if (state.finished) "结案评级" else "调查信用",
                if (state.finished) detectiveGrade(state, board) else "${board.credits} / ${RedactedBoardState.MAX_CREDITS}",
                tone = if (state.finished) {
                    if (state.result == HistoryResult.WIN) PluginDataTone.POSITIVE else PluginDataTone.NEGATIVE
                } else {
                    creditTone
                },
            ),
        )
    }

    override fun statsFor(
        records: List<HistoryRecord>,
        statsKey: String,
    ): List<PlayFunStat> {
        val scoped = records.filter { GameCatalog.normalizeId(it.gameId) == definition.id }
        val wins = scoped.count { it.result == HistoryResult.WIN }
        val plays = scoped.size
        val best = scoped.maxOfOrNull { it.score } ?: 0
        return listOf(
            PlayFunStat(BOARD_STAT_WINS, "成功破案", "$wins 案", if (wins > 0) PluginDataTone.POSITIVE else PluginDataTone.NEUTRAL),
            PlayFunStat(BOARD_STAT_PLAYS, "参与探案", "$plays 局"),
            PlayFunStat("best", "最高推理分", if (best > 0) "$best 分" else "—"),
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val grade = detectiveGrade(state, board)
        val resolvedNote = "${caseData.code}《${caseData.title}》 · 击破 ${board.provenContradictionIds.size} 处矛盾 · $grade"
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = board.provenContradictionIds.size,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = resolvedNote,
            boardSize = state.boardSize,
            statsKey = definition.id,
        )
    }

    companion object {
        const val ACTION_REVEAL = "redacted_reveal"
        const val ACTION_FAX_SHARE = "redacted_fax"
        const val ACTION_PING = "redacted_ping"
        const val ACTION_LINK = "redacted_link"
        const val ACTION_DROP = "redacted_drop"
        const val ACTION_CLEAR_SELECTION = "redacted_clear_selection"
        const val ACTION_ACCUSE = "redacted_accuse"
        private const val TOKEN_REVEAL = "reveal"
        private const val TOKEN_FAX = "fax"
        private const val TOKEN_PING = "ping"
        private const val TOKEN_LINK = "link"
        private const val TOKEN_MISS = "miss"
        private const val TOKEN_ACCUSE = "accuse"

        private val DEFAULT_SLOTS: List<Pair<Float, Float>> = listOf(
            0.15f to 0.27f,
            0.38f to 0.25f,
            0.62f to 0.28f,
            0.85f to 0.26f,
            0.16f to 0.72f,
            0.39f to 0.75f,
            0.61f to 0.71f,
            0.84f to 0.74f,
        )

        private val DEFAULT_ROTATIONS: List<Float> = listOf(
            -2.8f, 2.2f, -1.6f, 2.6f,
            2.0f, -2.5f, 1.8f, -2.2f,
        )
    }
}
