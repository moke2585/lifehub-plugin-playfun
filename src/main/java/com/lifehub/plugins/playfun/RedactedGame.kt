package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import com.lifehub.pluginapi.PluginMotionLayout
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 《涂黑档案》（REDACTED 机制致敬版）：非对称信息黑色悬疑剧本杀引擎。
 *
 * - 每起案件由手工打磨的案情简报、4 名嫌疑人、8 条涂黑机密线索与多组硬核逻辑矛盾对构成；
 * - 单人探案：策略性解密涂黑条，用尽量少的解密次数揪出矛盾并指认真凶；
 * - 双人热点合作（LAN_2P）：房主（探员 A）与搭档（探员 B）拥有互斥的档案解密权限，
 *   任何一方无法独自看全线索，必须各自解密归档到共享证据板，系统自动标红跨档案矛盾，共同破案。
 */
internal data class RedactedSuspect(
    val id: String,
    val name: String,
    val role: String,
    val alibiSummary: String,
)

internal data class RedactedClue(
    val id: String,
    val code: String,
    val source: String,
    val redactedHint: String,
    val text: String,
    /** 双人非对称模式下归属探员：0 = 探员 A（房主），1 = 探员 B（搭档）。 */
    val ownerSide: Int,
)

internal data class RedactedContradiction(
    val id: String,
    val clueA: String,
    val clueB: String,
    val title: String,
    val explanation: String,
    val implicatesSuspectId: String,
)

internal data class RedactedCase(
    val id: String,
    val code: String,
    val title: String,
    val subtitle: String,
    val briefing: String,
    val suspects: List<RedactedSuspect>,
    val clues: List<RedactedClue>,
    val contradictions: List<RedactedContradiction>,
    val culpritId: String,
    val truthSummary: String,
)

@Serializable
internal data class RedactedBoardState(
    val caseId: String,
    val revealedIds: List<String> = emptyList(),
    /** 已归档线索的归档者映射：clueId -> "A" / "B" / "单人"。 */
    val filedBy: Map<String, String> = emptyMap(),
    val accusedSuspectId: String? = null,
    val lastMoveToken: String? = null,
    val revision: Int = 0,
)

internal object RedactedCaseLibrary {
    const val CASE_CLOCKTOWER = "case_clocktower"
    const val CASE_EXPRESS = "case_express"
    const val CASE_THEATER = "case_theater"
    const val CASE_MANOR = "case_manor"

    val cases: List<RedactedCase> = listOf(
        RedactedCase(
            id = CASE_CLOCKTOWER,
            code = "案卷 #01",
            title = "雨夜钟楼的停摆",
            subtitle = "密室毒杀 · 停电时间线之谜",
            briefing = "暴雨夜 21:40，老钟表匠沈伯被发现倒在反锁的钟楼顶层齿轮室，死于剧毒苦杏仁剂。大钟指针诡异地停在 21:25。当晚在钟楼内的四名相关者各执一词，关键档案已被涂黑。",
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
                    id = "c2", code = "物证 B-02", source = "钟楼配电箱检修单",
                    redactedHint = "当晚全楼电路与蓄电池状态检测",
                    text = "检修单记录：21:20 暴雨雷击导致钟楼总闸跳断；二楼暗房的独立蓄电池早在一周前就已拆下送修，暗房当时完全漆黑断电。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "c3", code = "物证 A-03", source = "顶层齿轮室法医笔录",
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
                    id = "c5", code = "物证 A-05", source = "一楼门廊监控与雨伞架",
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
                    id = "c8", code = "物证 B-08", source = "齿轮室暗门锁芯勘验",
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
                    implicatesSuspectId = "s_shen",
                ),
                RedactedContradiction(
                    id = "x2", clueA = "c3", clueB = "c4",
                    title = "毒杯上的显影液指纹",
                    explanation = "林管家送茶时杯口洁净，但毒杯边缘却沾有只有沈砚暗房才有的新鲜显影液残留。",
                    implicatesSuspectId = "s_shen",
                ),
                RedactedContradiction(
                    id = "x3", clueA = "c1", clueB = "c7",
                    title = "楼梯间的目击矛盾",
                    explanation = "沈砚自称 21:10 起就没离开暗房，却在 21:18 被顾律师亲眼看见持检修铜钥匙走向顶层。",
                    implicatesSuspectId = "s_shen",
                ),
            ),
            culpritId = "s_shen",
            truthSummary = "真凶是【沈砚】。得知沈伯要取消自己的继承权后，他趁 21:20 暴雨停电，带着沾有显影液的手指与检修通道铜钥匙潜入齿轮室下毒，再从暗门锁回伪造密室，并编造了「暗房蓄电池」的虚假不在场证明。",
        ),
        RedactedCase(
            id = CASE_EXPRESS,
            code = "案卷 #02",
            title = "午夜列车的蓝钻",
            subtitle = "隧道熄灯三分钟 · 密闭餐车失窃案",
            briefing = "23:00 列车驶入黑松隧道，全车照明因故障熄灭 3 分钟。复明后，古董商展柜里的蓝钻「午夜星」不翼而飞，餐车两头通道均由乘务员把守，窃贼必定就在同车四人之中。",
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
                    id = "e2", code = "物证 B-02", source = "展柜玻璃微痕报告",
                    redactedHint = "展柜内侧边缘的纤维与香气鉴定",
                    text = "展柜内侧卡着一根暗红色法国丝绒长纤维，并残留浓烈的「夜来香定制香水」气息——整节车厢只有白夫人使用该款香水。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "e3", code = "证词 A-03", source = "何记者胶卷底片",
                    redactedHint = "熄灯瞬间误按闪光灯拍下的模糊画面",
                    text = "23:01 的红外意外曝光照片显示：展柜正前方站着一名披着长披肩的女子身影，而陈侍者确实在吧台后举着托盘。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "e4", code = "物证 B-04", source = "乘务长保险柜记录",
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
                    title = "丝绒纤维与夜来香破绽",
                    explanation = "白夫人坚称未靠近展柜，但展柜内侧却留有她的丝绒披肩纤维与独有夜来香香水气息！",
                    implicatesSuspectId = "s_bai",
                ),
                RedactedContradiction(
                    id = "ex2", clueA = "e1", clueB = "e3",
                    title = "闪光底片戳穿口供",
                    explanation = "白夫人声称全程蹲在靠窗座位旁，但 23:01 的意外曝光底片拍下她正站在展柜前。",
                    implicatesSuspectId = "s_bai",
                ),
                RedactedContradiction(
                    id = "ex3", clueA = "e4", clueB = "e5",
                    title = "配电柜里的珍珠发夹",
                    explanation = "白夫人谎称发夹掉进风道，实际上却夹在被人为断电的配电柜门缝里。",
                    implicatesSuspectId = "s_bai",
                ),
            ),
            culpritId = "s_bai",
            truthSummary = "真凶是【白夫人】。身负巨债的她先借整理大衣拓印了展柜钥匙，22:55 潜至配电柜设定定时断电并遗落珍珠发夹，趁隧道熄灯三分钟悄然盗走蓝钻，却被闪光底片与丝绒纤维暴露行踪。",
        ),
        RedactedCase(
            id = CASE_THEATER,
            code = "案卷 #03",
            title = "旧剧院的最后谢幕",
            subtitle = "舞台吊灯坠落 · 绳索割痕与时间差",
            briefing = "百年红绒剧院告别演出谢幕瞬间，主舞台水晶吊灯轰然坠落，首席男主角陆鸣当场身亡。经查吊灯钢索并非自然断裂，而是被液压剪提前剪断了九成。",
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
                    id = "t2", code = "物证 B-02", source = "灯光控台自动日志",
                    redactedHint = "19:45–20:05 控台操作与切换记录",
                    text = "控台日志显示：19:45 至 20:02 整整十七分钟内，灯光处于「自动定时巡航」模式，期间零人工按键记录。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "t3", code = "物证 A-03", source = "天桥钢索现场勘查",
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
                    id = "t5", code = "证词 A-05", source = "后台化妆师笔录",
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
                    id = "t7", code = "物证 A-07", source = "吊灯定时释放装置",
                    redactedHint = "钢索为何偏偏在谢幕那一秒断裂",
                    text = "断裂处绑着一根受热熔断的细蜡线，正好配合谢幕高功率追光灯开启 15 秒后熔断——只有精通舞台灯光热量的控台主管才能算准。",
                    ownerSide = 0,
                ),
                RedactedClue(
                    id = "t8", code = "证词 B-08", source = "二楼包厢侍者证词",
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
                    implicatesSuspectId = "s_tang",
                ),
                RedactedContradiction(
                    id = "tx2", clueA = "t3", clueB = "t4",
                    title = "M-04 专属液压剪铁证",
                    explanation = "钢索切口残留 M-04 红漆碎屑，正是唐场务锁在私人抽屉里的专用液压剪。",
                    implicatesSuspectId = "s_tang",
                ),
                RedactedContradiction(
                    id = "tx3", clueA = "t1", clueB = "t8",
                    title = "19:55 藏剪刀被目击",
                    explanation = "唐场务坚称没离开过控台，却在 19:55 被包厢外侍者亲眼看见收起红漆剪刀。",
                    implicatesSuspectId = "s_tang",
                ),
            ),
            culpritId = "s_tang",
            truthSummary = "真凶是【唐场务】。为了替三年前遭陆鸣诬陷的妹妹讨回公道，他在 19:45 切入灯光自动巡航，悄悄溜上天桥用专属 M-04 液压剪剪损钢索并布设热熔蜡线，精准借谢幕追光灯制造了致命坠落。",
        ),
        RedactedCase(
            id = CASE_MANOR,
            code = "案卷 #04",
            title = "雪山庄园的匿名信",
            subtitle = "暴风雪孤岛 · 书房失窃与壁炉灰烬",
            briefing = "暴风雪封山之夜，庄园主人的书房保险箱被撬，装有新药配方的手稿失踪，壁炉里还发现了未烧尽的匿名威胁信。山庄与外界断联，潜入书房的就在留宿的四人之中。",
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
                    id = "m2", code = "物证 B-02", source = "西翼卧室垃圾桶物证",
                    redactedHint = "药瓶包装与未拆封胶囊检查",
                    text = "西翼卧室床头柜的安眠药铝箔板完好无损、一粒未动；反而在垃圾桶底层发现一块沾满黑色壁炉烟灰的手帕。",
                    ownerSide = 1,
                ),
                RedactedClue(
                    id = "m3", code = "物证 A-03", source = "雪地窗台足迹鉴定",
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
                    id = "m5", code = "证词 A-05", source = "江秘书与陆表哥互证",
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
                    id = "m7", code = "物证 A-07", source = "吴教授公文包夹层",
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
                    title = "未拆封的安眠药与烟灰手帕",
                    explanation = "吴教授谎称 22:00 吃药熟睡，但药板一粒未动，垃圾桶里还藏着沾满书房壁炉烟灰的手帕！",
                    implicatesSuspectId = "s_wu",
                ),
                RedactedContradiction(
                    id = "mx2", clueA = "m3", clueB = "m4",
                    title = "41 码雪地皮靴铁证",
                    explanation = "书房露台的新雪脚印为 41 码锯齿皮靴，全场仅吴教授符合，且其靴底仍有未化新雪。",
                    implicatesSuspectId = "s_wu",
                ),
                RedactedContradiction(
                    id = "mx3", clueA = "m1", clueB = "m6",
                    title = "壁炉里的墨绿笔迹",
                    explanation = "吴教授声称没碰过壁炉，但壁炉残页却是他独有的墨绿钢笔字迹。",
                    implicatesSuspectId = "s_wu",
                ),
            ),
            culpritId = "s_wu",
            truthSummary = "真凶是【吴教授】。受竞争药企重金收买，他假装服安眠药入睡，实则踩着 41 码防滑皮靴绕行雪地露台潜入书房盗取配方，并匆忙在壁炉焚烧匿名信以混淆视听，却被完好的药板、雪地脚印与烟灰手帕彻底出卖。",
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

    internal fun activeContradictions(
        caseData: RedactedCase,
        revealedIds: Set<String>,
    ): List<RedactedContradiction> = caseData.contradictions.filter {
        it.clueA in revealedIds && it.clueB in revealedIds
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, false, "本案已结案")
        return when (action) {
            ACTION_REVEAL -> handleReveal(state, params["clueId"].orEmpty(), nowMillis, isRemote = false)
            ACTION_ACCUSE -> handleAccuse(state, params["suspectId"].orEmpty(), nowMillis, isRemote = false)
            PLAYFUN_ACTION_TAP -> {
                val clueId = params["clueId"].orEmpty()
                val suspectId = params["suspectId"].orEmpty()
                when {
                    clueId.isNotBlank() -> handleReveal(state, clueId, nowMillis, isRemote = false)
                    suspectId.isNotBlank() -> handleAccuse(state, suspectId, nowMillis, isRemote = false)
                    else -> GameStepResult(state, false)
                }
            }
            else -> GameStepResult(state, false)
        }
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
            return GameStepResult(state, false, "该线索已归档上墙")
        }
        if (state.mode == GameMode.LAN_2P && !isRemote && clue.ownerSide != state.localSide) {
            val ownerName = if (clue.ownerSide == 0) "探员 A（房主）" else "探员 B（搭档）"
            return GameStepResult(state, false, "权限受限：该黑条仅限 $ownerName 解密归档")
        }
        val filerTag = when {
            state.mode == GameMode.SINGLE -> "单人"
            clue.ownerSide == 0 -> "探员A"
            else -> "探员B"
        }
        val newRevealed = board.revealedIds + clue.id
        val beforeConflicts = activeContradictions(caseData, board.revealedIds.toSet()).size
        val afterConflicts = activeContradictions(caseData, newRevealed.toSet()).size
        val newBoard = board.copy(
            revealedIds = newRevealed,
            filedBy = board.filedBy + (clue.id to filerTag),
            lastMoveToken = "$TOKEN_REVEAL:${clue.id}",
            revision = board.revision + 1,
        )
        val updated = state.copy(
            steps = state.steps + 1,
            elapsedMs = accumulateElapsedMs(state, nowMillis),
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(newBoard),
        )
        val msg = if (afterConflicts > beforeConflicts) {
            "⚠️ 证据板触发新矛盾！快查看红色逻辑冲突"
        } else {
            "已解密并归档「${clue.code}」"
        }
        return GameStepResult(updated, true, msg)
    }

    private fun handleAccuse(
        state: GameStateEnvelope,
        suspectId: String,
        nowMillis: Long,
        isRemote: Boolean,
    ): GameStepResult {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val suspect = caseData.suspects.firstOrNull { it.id == suspectId }
            ?: return GameStepResult(state, false, "未找到对应嫌疑人")
        val correct = suspect.id == caseData.culpritId
        val revealedCount = board.revealedIds.size
        // 解密越少越精准得分越高（1000 起步，每多解密 1 条扣 60 分，保底 400）
        val score = if (correct) (1000 - revealedCount * 60).coerceAtLeast(400) else 0
        val newBoard = board.copy(
            accusedSuspectId = suspect.id,
            lastMoveToken = "$TOKEN_ACCUSE:${suspect.id}",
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
        val msg = if (correct) {
            "🎉 破案成功！真凶正是「${suspect.name}」，推理得分 $score"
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
            TOKEN_ACCUSE -> handleAccuse(state, parts[1], nowMillis, isRemote = true)
            else -> GameStepResult(state, false)
        }
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData =
        PluginMotionBoardData(
            layout = PluginMotionLayout.GRID,
            rows = 1,
            cols = 1,
            items = emptyList(),
            locked = true,
        )

    override fun renderMetrics(
        state: GameStateEnvelope,
        viewerId: String,
    ): List<PluginMetric> {
        val board = decodeBoard(state)
        val caseData = RedactedCaseLibrary.find(board.caseId)
        val conflicts = activeContradictions(caseData, board.revealedIds.toSet())
        val roleText = when {
            state.mode == GameMode.SINGLE -> "单人探案"
            state.localSide == 0 -> "双人合作 · 探员 A"
            else -> "双人合作 · 探员 B"
        }
        val statusText = when {
            !state.finished -> "侦查中"
            state.result == HistoryResult.WIN -> "已破案"
            else -> "指认失误"
        }
        return listOf(
            PluginMetric("当前卷宗", caseData.code),
            PluginMetric("已归档线索", "${board.revealedIds.size} / ${caseData.clues.size}"),
            PluginMetric(
                "逻辑矛盾",
                "${conflicts.size} / ${caseData.contradictions.size}",
                tone = if (conflicts.isNotEmpty()) PluginDataTone.NEGATIVE else PluginDataTone.NEUTRAL,
            ),
            PluginMetric(
                roleText,
                statusText,
                tone = when {
                    !state.finished -> PluginDataTone.NEUTRAL
                    state.result == HistoryResult.WIN -> PluginDataTone.POSITIVE
                    else -> PluginDataTone.NEGATIVE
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
        val resolvedNote = "${caseData.code}《${caseData.title}》 · 解密 ${board.revealedIds.size} 条"
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = state.score,
            maxTile = board.revealedIds.size,
            steps = state.steps,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = resolvedNote,
            boardSize = state.boardSize,
            statsKey = definition.id,
        )
    }

    companion object {
        const val ACTION_REVEAL = "redacted_reveal"
        const val ACTION_ACCUSE = "redacted_accuse"
        private const val TOKEN_REVEAL = "reveal"
        private const val TOKEN_ACCUSE = "accuse"
    }
}
