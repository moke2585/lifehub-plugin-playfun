/* 涂黑档案 · 32 份高精度视觉化证物库（SVG 平面图 / 电路图 / 仪器图 / 机打表格 / 机密残页）
 * 设计目标：拒绝纯文字读稿，双人必须通过口头描述房号、时间、化学式、尺寸、轮廓与电路状态协作破案。
 */
window.REDACTED_EXHIBITS = (function () {
  function svgWrap(viewBox, body) {
    return `<svg class="ex-svg" viewBox="${viewBox}" xmlns="http://www.w3.org/2000/svg">${body}</svg>`;
  }

  return {
    /* ======================== 案卷 #01：雨夜钟楼的停摆 ======================== */
    c1: {
      kindTag: '📐 剖面图 + 自述表',
      caption: '沈砚供述动线图 · 请与配电图/打卡表核对 21:10–21:35 区间',
      svg: svgWrap('0 0 360 156', `
        <rect x="4" y="4" width="352" height="148" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#7c231e">钟楼三层剖面（沈砚自述）</text>
        <rect x="24" y="28" width="210" height="34" fill="#efe0be" stroke="#5f4a32" stroke-width="1.2"/>
        <text x="32" y="43" font-size="10" font-weight="700" fill="#2c2016">3F · 齿轮室（案发地）</text>
        <text x="32" y="56" font-size="9" fill="#6b543a">21:15 林管家送茶 / 21:25 停摆</text>
        <rect x="24" y="66" width="210" height="38" fill="#f6d8d2" stroke="#a62420" stroke-width="1.6"/>
        <text x="32" y="82" font-size="10" font-weight="700" fill="#8b1b17">2F · 202 暗房（沈砚自称位置）</text>
        <text x="32" y="96" font-size="9" fill="#5e1b18">称 21:10–21:35 一直亮红灯（独立蓄电池）</text>
        <rect x="24" y="108" width="210" height="34" fill="#efe0be" stroke="#5f4a32" stroke-width="1.2"/>
        <text x="32" y="123" font-size="10" font-weight="700" fill="#2c2016">1F · 门廊与客厅</text>
        <text x="32" y="136" font-size="9" fill="#6b543a">21:18 顾律师下楼 / 21:31 苏医生入内</text>
        <rect x="246" y="28" width="96" height="114" rx="4" fill="#e8d6b2" stroke="#7c6343" stroke-dasharray="4 3"/>
        <text x="294" y="46" text-anchor="middle" font-size="9.5" font-weight="700" fill="#3a2a1c">垂直楼梯井</text>
        <line x1="294" y1="54" x2="294" y2="128" stroke="#8a714d" stroke-width="2" stroke-dasharray="3 3"/>
        <circle cx="218" cy="84" r="6" fill="#c62828"/>
        <text x="294" y="138" text-anchor="middle" font-size="8.5" fill="#7c231e">供称：零移动</text>
      `),
      table: {
        headers: ['自述时段', '申报房号', '申报光源/电源', '自称状态'],
        rows: [
          ['21:10 - 21:20', '2F-202 暗房', '市电 + 暗房红灯', '冲洗齿轮蓝图'],
          ['21:20 - 21:35', '2F-202 暗房', '独立蓄电池 B-202', '未察觉全楼停电'],
        ],
      },
    },

    c2: {
      kindTag: '⚡ 电路图 + 检修单',
      caption: '钟楼配电回路检测单 · 21:20 雷击跳闸记录',
      svg: svgWrap('0 0 360 148', `
        <rect x="4" y="4" width="352" height="140" rx="6" fill="#182026" stroke="#5c7688" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#9dd5f5">CLOCKTOWER POWER SCHEMATIC · 21:20 TRIP</text>
        <rect x="16" y="44" width="76" height="58" rx="4" fill="#23303a" stroke="#e57373" stroke-width="1.5"/>
        <text x="54" y="68" text-anchor="middle" font-size="10" font-weight="700" fill="#ffcdd2">总闸 MAIN</text>
        <text x="54" y="84" text-anchor="middle" font-size="9" fill="#ef9a9a">21:20 断开</text>
        <path d="M92 56 H148 M92 74 H148 M92 92 H148" stroke="#7fb3d5" stroke-width="1.6"/>
        <rect x="148" y="34" width="194" height="24" rx="3" fill="#22323d" stroke="#587b92"/>
        <text x="156" y="50" font-size="9.5" fill="#d7ecf8">回路#1 · 1F 客厅 — 断电（无备电）</text>
        <rect x="148" y="64" width="194" height="28" rx="3" fill="#3b1d1d" stroke="#ef5350" stroke-width="1.6"/>
        <text x="156" y="77" font-size="9.5" font-weight="700" fill="#ffcdd2">回路#2 · 2F-202 暗房</text>
        <text x="156" y="88" font-size="8.5" fill="#ff8a80">蓄电池 B-202：7天前拆机送修（空槽）</text>
        <rect x="148" y="98" width="194" height="24" rx="3" fill="#1e362c" stroke="#66bb6a"/>
        <text x="156" y="114" font-size="9.5" fill="#c8e6c9">回路#3 · 3F 齿轮室 — 应急灯正常</text>
      `),
      table: {
        headers: ['回路编号', '供电房间', '备用蓄电池', '当晚 21:20 状态'],
        rows: [
          ['回路 #1', '1F 客厅/门廊', '无', '全暗'],
          ['回路 #2', '2F-202 暗房', 'B-202（拆机送修中）', '彻底断电漆黑'],
          ['回路 #3', '3F 齿轮室', '自带应急灯', '微弱照明'],
        ],
      },
    },

    c3: {
      kindTag: '📐 现场图 + 色谱表',
      caption: '3F 齿轮室勘验平面图与毒杯成分检测',
      svg: svgWrap('0 0 360 150', `
        <rect x="4" y="4" width="352" height="142" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <rect x="20" y="24" width="186" height="108" fill="#efe2c4" stroke="#4a3825" stroke-width="2"/>
        <text x="28" y="40" font-size="9.5" font-weight="700" fill="#2c2016">3F 齿轮室俯视图</text>
        <rect x="100" y="128" width="38" height="8" fill="#7c231e"/>
        <text x="119" y="144" text-anchor="middle" font-size="8.5" fill="#7c231e">正门（内插销反锁）</text>
        <rect x="202" y="54" width="8" height="34" fill="#c62828"/>
        <text x="215" y="68" font-size="9" font-weight="700" fill="#b71c1c">后墙暗门 D-3</text>
        <text x="215" y="81" font-size="8.5" fill="#5e432c">通大钟检修道</text>
        <circle cx="88" cy="84" r="14" fill="rgba(198,40,40,0.16)" stroke="#c62828" stroke-dasharray="3 2"/>
        <text x="88" y="87" text-anchor="middle" font-size="8.5" font-weight="700" fill="#8b1b17">死者</text>
        <circle cx="146" cy="70" r="8" fill="#fff7e2" stroke="#6d4c2c" stroke-width="1.4"/>
        <text x="146" y="88" text-anchor="middle" font-size="8.5" fill="#3a2a1c">安神茶杯</text>
        <rect x="218" y="96" width="126" height="38" rx="4" fill="#fff8e8" stroke="#9c825d"/>
        <text x="226" y="111" font-size="9" font-weight="700" fill="#2a1e14">碎裂怀表定格：21:25</text>
        <text x="226" y="125" font-size="8.5" fill="#9c221d">杯口：C6H5CHO + Na2SO3</text>
      `),
      table: {
        headers: ['检材部位', '检出化学成分', '状态/读数'],
        rows: [
          ['死者茶水', 'C6H5CHO（苦杏仁剧毒）', '致死剂量'],
          ['茶杯外沿指痕', 'Na2SO3（新鲜工业还原剂）', '未完全干涸'],
          ['死者怀表', '表蒙碎裂停摆', '21:25:00'],
        ],
      },
    },

    c4: {
      kindTag: '📊 化学品领用表',
      caption: '楼内特殊药剂领用登记簿 + 21:15 送茶核验',
      table: {
        headers: ['药剂名称', '化学式', '领用保管人', '存放位置', '特征'],
        rows: [
          ['漂白消毒液', 'NaClO', '林管家', '1F 杂物间', '淡氯味'],
          ['医用乙醇', 'C2H5OH', '苏医生', '随身药箱', '酒精挥发'],
          ['暗房显影液', 'Na2SO3', '沈砚', '2F-202 暗房', '刺鼻硫味·沾指难洗'],
          ['钟表润滑油', '烃类混合', '沈伯', '3F 工具柜', '无色微粘'],
        ],
      },
      note: '附林管家笔录核验：21:15 端茶上 3F 时，茶杯外沿洁净无任何药水味。',
    },

    c5: {
      kindTag: '📊 机械打卡纸带',
      caption: '门廊机械打卡钟原始记录 · 21:10–21:40',
      table: {
        headers: ['时间戳', '人员', '触发点位', '方向/状态'],
        rows: [
          ['21:16:04', '林管家', '3F→1F 楼梯口', '下楼锁门'],
          ['21:18:22', '顾律师', '2F→1F 门廊', '入 1F 客厅躲雨未再上楼'],
          ['21:20:00', '系统记录', '主电源', '雷击断电（机械钟继续走时）'],
          ['21:31:15', '苏医生', '室外铁门→1F', '雨衣滴水轨迹清晰'],
        ],
      },
    },

    c6: {
      kindTag: '📄 当票流水 + 遗嘱残页',
      caption: '保险箱内查获的典当追踪表与遗嘱修改草稿',
      table: {
        headers: ['单据编号', '涉及物品', '经手签名', '核查结论'],
        rows: [
          ['#CK-1908', '瑞士古董怀表机芯', '沈砚', '私自典当套现'],
          ['遗嘱草稿-04', '钟楼产权归属', '沈伯批注', '明早改赠慈善基金，取消侄子继承权'],
        ],
      },
    },

    c7: {
      kindTag: '📐 楼梯间目击草图',
      caption: '21:18 顾律师下楼瞬间目击方位还原',
      svg: svgWrap('0 0 360 138', `
        <rect x="4" y="4" width="352" height="130" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#2c2016">21:18 二楼转角目击草图（顾律师视角）</text>
        <rect x="20" y="34" width="84" height="40" fill="#e8d6b2" stroke="#5f4a32"/>
        <text x="62" y="58" text-anchor="middle" font-size="9.5" fill="#3a2a1c">202 暗房门(空)</text>
        <path d="M104 54 L188 54 L250 38" stroke="#c62828" stroke-width="2.2" fill="none" stroke-dasharray="5 3"/>
        <polygon points="254,37 244,34 246,43" fill="#c62828"/>
        <circle cx="192" cy="54" r="10" fill="#3e2723"/>
        <text x="192" y="57" text-anchor="middle" font-size="8.5" fill="#fff">沈砚</text>
        <text x="205" y="76" font-size="9" font-weight="700" fill="#9c221d">走向 3F 齿轮室方向</text>
        <rect x="24" y="88" width="312" height="36" rx="4" fill="#fff9eb" stroke="#a68a60"/>
        <text x="34" y="103" font-size="9.5" font-weight="700" fill="#2b1e14">手持物品：细长黄铜 T 型钥匙（目测长度约 12cm）</text>
        <text x="34" y="117" font-size="9" fill="#5e4730">目击者顾律师：当时沈砚完全未进入 202 暗房</text>
      `),
    },

    c8: {
      kindTag: '📊 锁具参数 + 显微图',
      caption: '钟楼门锁规格对照与锁芯显微刮取物',
      table: {
        headers: ['门位编号', '锁芯规格', '匹配钥匙特征', '锁孔显微检出'],
        rows: [
          ['3F 正门', '内侧插销机械锁', '无外侧锁孔', '无异常'],
          ['2F-202 门', '普通弹子锁', '5cm 扁平银钥', '灰尘'],
          ['3F 后墙暗门 D-3', '深槽检修通道锁', '12cm 细长黄铜 T 型钥', '新鲜 Na2SO3 结晶'],
        ],
      },
    },

    /* ======================== 案卷 #02：午夜列车的蓝钻 ======================== */
    e1: {
      kindTag: '📐 餐车平面图 + 自述表',
      caption: '白夫人自称 23:00–23:03 全程紧握 4A 座椅扶手',
      svg: svgWrap('0 0 360 132', `
        <rect x="4" y="4" width="352" height="124" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#2c2016">3 号餐车平面布局（隧道熄灯 23:00-23:03）</text>
        <rect x="18" y="32" width="60" height="82" fill="#e5d0aa" stroke="#5c4630"/>
        <text x="48" y="75" text-anchor="middle" font-size="9.5" font-weight="700" fill="#3a2a1c">吧台(陈)</text>
        <rect x="142" y="48" width="62" height="44" rx="4" fill="#d9eef7" stroke="#1565c0" stroke-width="1.8"/>
        <text x="173" y="68" text-anchor="middle" font-size="9.5" font-weight="700" fill="#0d47a1">蓝钻展柜</text>
        <text x="173" y="81" text-anchor="middle" font-size="8" fill="#1565c0">双道机械锁</text>
        <rect x="266" y="32" width="72" height="36" fill="#f6d8d2" stroke="#b71c1c" stroke-width="1.6"/>
        <text x="302" y="49" text-anchor="middle" font-size="9" font-weight="700" fill="#8b1b17">4A 靠窗(白)</text>
        <text x="302" y="61" text-anchor="middle" font-size="8" fill="#7c231e">称寸步未离</text>
        <rect x="266" y="78" width="72" height="36" fill="#ece0c6" stroke="#6c553b"/>
        <text x="302" y="99" text-anchor="middle" font-size="9" fill="#3a2a1c">2B(周) / 3B(何)</text>
      `),
      table: {
        headers: ['自述人', '自称坐标', '手部/配饰声明'],
        rows: [['白夫人', '4A 靠窗座椅', '双手紧抓扶手，未近展柜，未戴手套']],
      },
    },

    e2: {
      kindTag: '📊 微痕纤维对照表',
      caption: '展柜内侧边缘物证提取与乘客特征登记',
      table: {
        headers: ['乘客', '衣料材质', '惯用香氛', '展柜内壁比对'],
        rows: [
          ['陈侍者', '深蓝涤棉制服', '无', '不匹配'],
          ['白夫人', '暗红法国丝绒披肩', '夜来香定制 #NL-09', '纤维与香氛双吻合'],
          ['周古董商', '驼色羊绒大衣', '雪松古龙', '不匹配'],
          ['何记者', '卡其帆布夹克', '胶卷定影味', '不匹配'],
        ],
      },
    },

    e3: {
      kindTag: '⚡ 23:01 红外曝光底片',
      caption: '何记者黑暗中误触闪光灯拍下的负片轮廓',
      svg: svgWrap('0 0 360 144', `
        <rect x="4" y="4" width="352" height="136" rx="6" fill="#101318" stroke="#607d8b" stroke-width="1.5"/>
        <text x="14" y="19" font-size="9.5" font-family="monospace" fill="#90caf9">NEG-FILM #23:01:14 · FLASH ACCIDENTAL</text>
        <rect x="20" y="34" width="76" height="92" fill="#1b222c" stroke="#455a64"/>
        <circle cx="58" cy="64" r="10" fill="#78909c"/>
        <rect x="44" y="76" width="28" height="32" rx="4" fill="#607d8b"/>
        <line x1="74" y1="84" x2="92" y2="84" stroke="#cfd8dc" stroke-width="3"/>
        <text x="58" y="121" text-anchor="middle" font-size="8.5" fill="#b0bec5">吧台：持托盘男子</text>
        <rect x="150" y="32" width="106" height="94" fill="#1c2733" stroke="#ef5350" stroke-dasharray="4 2"/>
        <rect x="176" y="72" width="54" height="44" fill="none" stroke="#80deea" stroke-width="1.5"/>
        <circle cx="203" cy="52" r="9" fill="#eceff1"/>
        <path d="M184 62 Q203 56 222 62 L232 108 L174 108 Z" fill="rgba(236,239,241,0.72)"/>
        <text x="203" y="122" text-anchor="middle" font-size="8.5" font-weight="700" fill="#ffab91">展柜前：长披肩女子</text>
        <text x="272" y="64" font-size="8.5" fill="#b0bec5">4A 靠窗位：</text>
        <text x="272" y="79" font-size="9" font-weight="700" fill="#ff8a80">空座无人</text>
      `),
    },

    e4: {
      kindTag: '⚡ 配电柜接线与物证',
      caption: '餐车通道尽头配电柜人为定时装置',
      svg: svgWrap('0 0 360 130', `
        <rect x="4" y="4" width="352" height="122" rx="6" fill="#1d2228" stroke="#8d6e63" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#ffe082">车厢照明配电柜（通道尽头）</text>
        <rect x="20" y="34" width="150" height="78" rx="4" fill="#263238" stroke="#78909c"/>
        <text x="30" y="54" font-size="9.5" fill="#cfd8dc">定时继电器设定：</text>
        <text x="30" y="72" font-size="11" font-weight="700" fill="#ff8a80">23:00 断电 · 持续 180s</text>
        <text x="30" y="92" font-size="8.5" fill="#b0bec5">操作窗口：约 22:55 前后</text>
        <rect x="188" y="34" width="152" height="78" rx="4" fill="#2e241f" stroke="#d4a64a"/>
        <circle cx="222" cy="72" r="14" fill="#fff8e1" stroke="#bcaaa4" stroke-width="2"/>
        <text x="246" y="64" font-size="9.5" font-weight="700" fill="#ffe082">门缝夹杂物证</text>
        <text x="246" y="80" font-size="9" fill="#f5e6cc">11mm 淡水珍珠发夹</text>
        <text x="246" y="95" font-size="8.5" fill="#d7ccc8">金属夹扣微弯</text>
      `),
    },

    e5: {
      kindTag: '📊 乘务巡舱记录表',
      caption: '22:45–23:00 乘客离座及饰品变化登记',
      table: {
        headers: ['时刻', '乘客', '去向/停留', '归座外观变化'],
        rows: [
          ['22:48', '何记者', '吧台取冰水（30秒）', '无异常'],
          ['22:55', '白夫人', '通道尽头方向（停留2分钟）', '右侧鬓角珍珠发夹缺失（自称掉风道）'],
          ['22:58', '周古董商', '原地未动', '核查展柜锁闭'],
        ],
      },
    },

    e6: {
      kindTag: '📄 加密催债电报',
      caption: '截获的银行紧急电报抄件',
      table: {
        headers: ['收报人', '欠款来源', '违约金额', '强制执行期'],
        rows: [['白夫人', '大剧院投资担保违约', '420 万法郎', '本周五 12:00 拍卖庄园']],
      },
    },

    e7: {
      kindTag: '📊 锁芯查验 + 接触表',
      caption: '机械锁无暴力撬痕 · 钥匙拓印时间线',
      table: {
        headers: ['检查项', '技术结论', '关联事件'],
        rows: [
          ['展柜锁芯', '无撬痕，检出微量蜂蜡印痕', '疑似蜡模复制备用钥匙'],
          ['备用钥匙位置', '原挂于周古董商大衣内袋', '下午茶时白夫人主动整理其大衣领口'],
        ],
      },
    },

    e8: {
      kindTag: '📊 熄灯期间感官记录',
      caption: '23:00–23:03 黑暗中声源与气味核对表',
      table: {
        headers: ['相对时刻', '目击/听觉人', '感知内容', '方向'],
        rows: [
          ['23:00:25', '周古董商（2B）', '极轻金属钥匙转动声', '展柜方向'],
          ['23:00:50', '周古董商（2B）', '浓烈夜来香香水味掠过', '展柜 → 4A 方向'],
        ],
      },
    },

    /* ======================== 案卷 #03：旧剧院的最后谢幕 ======================== */
    t1: {
      kindTag: '📐 剧院剖面 + 口供表',
      caption: '唐场务巡检签字与“寸步未离控台”声明',
      svg: svgWrap('0 0 360 138', `
        <rect x="4" y="4" width="352" height="130" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#2c2016">红绒剧院纵剖面（高度 12m）</text>
        <rect x="20" y="30" width="320" height="24" fill="#d7ccc8" stroke="#5d4037"/>
        <text x="30" y="46" font-size="9.5" font-weight="700" fill="#3e2723">12m 顶部天桥（吊灯钢索锚点 · 铁门上锁）</text>
        <line x1="180" y1="54" x2="180" y2="82" stroke="#c62828" stroke-width="2" stroke-dasharray="3 2"/>
        <polygon points="180,82 162,96 198,96" fill="#ffe082" stroke="#b28704"/>
        <text x="206" y="92" font-size="9" fill="#8b1b17">20:15 谢幕坠落</text>
        <rect x="20" y="102" width="132" height="24" fill="#f6d8d2" stroke="#b71c1c"/>
        <text x="86" y="118" text-anchor="middle" font-size="9" font-weight="700" fill="#8b1b17">1F 控台(唐称寸步未离)</text>
        <rect x="164" y="102" width="176" height="24" fill="#efe0be" stroke="#5f4a32"/>
        <text x="252" y="118" text-anchor="middle" font-size="9" fill="#3a2a1c">主舞台（陆鸣） / 前排（许导演）</text>
      `),
      table: {
        headers: ['申报时段', '申报位置', '核心声明'],
        rows: [
          ['19:00', '12m 天桥', '签字确认钢索完好无损'],
          ['19:30 - 20:15', '1F 灯光控台', '全程手动控光，未离开过控台'],
        ],
      },
    },

    t2: {
      kindTag: '⚡ 控台信号波形日志',
      caption: '一楼灯光控制台自动操作记录',
      svg: svgWrap('0 0 360 124', `
        <rect x="4" y="4" width="352" height="116" rx="6" fill="#141b22" stroke="#546e7a" stroke-width="1.5"/>
        <text x="14" y="20" font-size="9.5" font-family="monospace" fill="#80cbc4">LIGHTING CONSOLE LOG · 19:30 - 20:15</text>
        <polyline points="20,66 40,48 56,74 78,44 98,66 116,66 238,66 254,44 276,72 308,42 336,66" fill="none" stroke="#4dd0e1" stroke-width="2"/>
        <rect x="116" y="34" width="122" height="58" fill="rgba(239,83,80,0.22)" stroke="#ef5350" stroke-dasharray="4 2"/>
        <text x="177" y="54" text-anchor="middle" font-size="9.5" font-weight="700" fill="#ffcdd2">AUTO-CRUISE</text>
        <text x="177" y="68" text-anchor="middle" font-size="8.5" fill="#ff8a80">19:45 - 20:02</text>
        <text x="177" y="82" text-anchor="middle" font-size="8.5" fill="#ffcdd2">零人工按键（17分钟）</text>
        <text x="22" y="108" font-size="8.5" fill="#90a4ae">19:30</text>
        <text x="177" y="108" text-anchor="middle" font-size="8.5" fill="#ef9a9a">空岗窗口</text>
        <text x="316" y="108" font-size="8.5" fill="#90a4ae">20:15</text>
      `),
    },

    t3: {
      kindTag: '⚡ 断口显微 + 残留表',
      caption: '天桥钢索断口物证鉴定',
      table: {
        headers: ['提取位置', '检出物特征', '技术含义'],
        rows: [
          ['钢索主切口', '液压剪预剪 90% 截面积', '人为预破坏，仅靠细线维持'],
          ['切口边缘', '红色烤漆碎屑（喷码碎片 M-04）', '作案工具专属编号'],
          ['天桥栏杆', '防滑黑松香 + 机油混合指印', '机械操控人员常见残留'],
        ],
      },
    },

    t4: {
      kindTag: '📊 钥匙与工具保管表',
      caption: '剧院重型工具与门禁钥匙登记簿',
      table: {
        headers: ['物品名称', '资产编号', '唯一保管人', '存放位置'],
        rows: [
          ['天桥检修铁门钥匙', 'KEY-CAT-01', '唐场务', '控台带锁抽屉'],
          ['红漆重型液压剪', 'M-04', '唐场务', '控台带锁抽屉'],
          ['化妆间备用钥匙', 'KEY-MK-03', '道具师/秦替身', '后台挂钩'],
        ],
      },
    },

    t5: {
      kindTag: '📊 演出期间点名互证表',
      caption: '19:30–20:15 后台与观众席在场核验',
      table: {
        headers: ['嫌疑人', '核验区间', '见证人', '核验结论'],
        rows: [
          ['秦替身', '19:30 - 20:15', '化妆师 + 场记', '全程在三号化妆间候场'],
          ['许导演', '19:30 - 20:15', '前排十余名观众', '全程坐于前排指挥节奏'],
        ],
      },
    },

    t6: {
      kindTag: '📄 三年前事故旧档',
      caption: '剧团内部事故调查结案表（已封存）',
      table: {
        headers: ['时间', '真实起因', '被问责人', '后果'],
        rows: [['三年前巡演', '陆鸣私改走位引发坠落险情', '唐场务之妹（原助理场务）', '遭诬陷开除并背负巨额赔偿']],
      },
    },

    t7: {
      kindTag: '⚡ 定时释放机制图',
      caption: '吊灯精准在谢幕瞬间坠落的原理还原',
      svg: svgWrap('0 0 360 116', `
        <rect x="4" y="4" width="352" height="108" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#2c2016">热熔蜡线延时触发结构</text>
        <rect x="20" y="36" width="84" height="44" rx="4" fill="#fff3cd" stroke="#b28704"/>
        <text x="62" y="56" text-anchor="middle" font-size="9" font-weight="700" fill="#5c4300">谢幕追光灯</text>
        <text x="62" y="70" text-anchor="middle" font-size="8.5" fill="#7c5d00">高功率瞬热</text>
        <path d="M104 58 H142" stroke="#c62828" stroke-width="2"/>
        <rect x="142" y="36" width="90" height="44" rx="4" fill="#f6d8d2" stroke="#b71c1c"/>
        <text x="187" y="56" text-anchor="middle" font-size="9" font-weight="700" fill="#8b1b17">细蜡线熔断</text>
        <text x="187" y="70" text-anchor="middle" font-size="8.5" fill="#8b1b17">精确延迟 15 秒</text>
        <path d="M232 58 H266" stroke="#c62828" stroke-width="2"/>
        <rect x="266" y="36" width="76" height="44" rx="4" fill="#3e2723"/>
        <text x="304" y="56" text-anchor="middle" font-size="9" font-weight="700" fill="#ffe0b2">钢索崩断</text>
        <text x="304" y="70" text-anchor="middle" font-size="8" fill="#ffcc80">熟悉灯热者可算准</text>
      `),
    },

    t8: {
      kindTag: '📐 包厢楼梯目击表',
      caption: '19:55 二楼包厢外楼梯间侍者核验',
      table: {
        headers: ['时刻', '区域', '目击对象', '关键动作'],
        rows: [
          ['19:50 - 20:10', '二楼包厢内', '莫老板', '与宾客签署投资合同未离场'],
          ['19:55', '天桥下楼楼梯', '灰工装男子（唐场务）', '急匆匆将红漆剪刀塞回工具袋'],
        ],
      },
    },

    /* ======================== 案卷 #04：雪山庄园的匿名信 ======================== */
    m1: {
      kindTag: '📐 西翼平面 + 口供表',
      caption: '吴教授自称 22:00 服药熟睡，未离西翼卧室',
      table: {
        headers: ['自述人', '22:00 行为', '22:00 后行踪', '壁炉声明'],
        rows: [['吴教授', '服两粒白色安眠药', '在西翼卧室熟睡未出门', '从未碰过书房壁炉']],
      },
    },

    m2: {
      kindTag: '⚡ 药板核验 + 垃圾桶物证',
      caption: '西翼卧室搜查实物比对',
      svg: svgWrap('0 0 360 120', `
        <rect x="4" y="4" width="352" height="112" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#2c2016">床头柜安眠药铝箔板（10/10 完好未拆封）</text>
        <rect x="20" y="30" width="166" height="68" rx="6" fill="#e0e0e0" stroke="#757575"/>
        ${[0,1,2,3,4].map(i => `<circle cx="${42+i*30}" cy="50" r="8" fill="#fff" stroke="#9e9e9e"/><circle cx="${42+i*30}" cy="78" r="8" fill="#fff" stroke="#9e9e9e"/>`).join('')}
        <rect x="202" y="30" width="140" height="68" rx="6" fill="#2b2420" stroke="#b71c1c" stroke-width="1.5"/>
        <text x="272" y="54" text-anchor="middle" font-size="9.5" font-weight="700" fill="#ffccbc">垃圾桶底层物证</text>
        <text x="272" y="72" text-anchor="middle" font-size="9" fill="#f5e6cc">沾满壁炉黑烟灰手帕</text>
        <text x="272" y="88" text-anchor="middle" font-size="8.5" fill="#ff8a80">残留松木灰烬颗粒</text>
      `),
    },

    m3: {
      kindTag: '📐 露台雪地足迹测量图',
      caption: '22:30 停雪后书房外露台新鲜足迹勘验',
      svg: svgWrap('0 0 360 128', `
        <rect x="4" y="4" width="352" height="120" rx="6" fill="#eaf2f8" stroke="#607d8b" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#1c313a">书房外露台雪地足迹（22:30 降雪暂歇后）</text>
        <rect x="18" y="32" width="76" height="72" rx="4" fill="#d7ccc8" stroke="#5d4037"/>
        <text x="56" y="71" text-anchor="middle" font-size="9.5" font-weight="700" fill="#3e2723">书房露台门</text>
        <path d="M98 68 Q158 48 214 68" stroke="#1565c0" stroke-width="2" fill="none" stroke-dasharray="6 4"/>
        <rect x="218" y="32" width="124" height="72" rx="4" fill="#fff" stroke="#1565c0"/>
        <text x="228" y="50" font-size="9.5" font-weight="700" fill="#0d47a1">足迹实测参数</text>
        <text x="228" y="66" font-size="9" fill="#263238">尺码：41 码（26.8cm）</text>
        <text x="228" y="81" font-size="9" fill="#263238">花纹：深锯齿防滑纹</text>
        <text x="228" y="96" font-size="8.5" fill="#b71c1c">走向：直通西翼一楼偏门</text>
      `),
    },

    m4: {
      kindTag: '📊 门厅鞋架尺码核查表',
      caption: '叶向导 23:05 门厅鞋架逐一核验记录',
      table: {
        headers: ['留宿人员', '靴型与鞋底纹', '尺码', '鞋底干湿状态'],
        rows: [
          ['陆表哥', '宽底雪地靴', '44 码', '完全干燥'],
          ['叶向导', '重装登山雪靴', '44 码', '门房烘干'],
          ['江秘书', '平底保暖短靴', '37 码', '完全干燥'],
          ['吴教授', '锯齿防滑皮靴', '41 码', '缝隙残留未化新雪'],
        ],
      },
    },

    m5: {
      kindTag: '📐 东翼对视平面图',
      caption: '温室与台球室落地窗视野互证（22:20–23:00）',
      table: {
        headers: ['人员', '所在位置', '互证时间窗', '共同听觉'],
        rows: [
          ['江秘书', '温室（灯下整理记录）', '22:20 - 23:00 互见', '22:40 书房金属撞击声'],
          ['陆表哥', '台球室（落地窗正对温室）', '22:20 - 23:00 互见', '22:40 书房金属撞击声'],
        ],
      },
    },

    m6: {
      kindTag: '📄 壁炉焦边残页 + 墨水表',
      caption: '火堆余烬抢救出的半烧匿名信鉴定',
      table: {
        headers: ['检测维度', '残页样本结果', '签名簿对照'],
        rows: [
          ['墨水色谱', '罕见墨绿色钢笔墨水', '与吴教授私用墨水完全一致'],
          ['笔迹特征', '末笔上挑连笔习惯', '与吴教授评审签名吻合'],
        ],
      },
    },

    m7: {
      kindTag: '📄 公文包夹层协议',
      caption: '竞争药企秘密顾问合同核心条款',
      table: {
        headers: ['签约方', '交付标的', '约定报酬', '截止期限'],
        rows: [['竞争药企 × 吴教授', '新药配方手稿原稿', '三百万研发顾问费', '暴风雪封山结束前']],
      },
    },

    m8: {
      kindTag: '📊 书房独处与密码记录',
      caption: '白天评审会书房出入与便签压痕核查',
      table: {
        headers: ['时段', '独留书房人员', '异常细节'],
        rows: [['当日下午', '仅吴教授一人', '借口翻阅数据独留桌前，并用墨绿钢笔记录一串数字']],
      },
    },

    /* ======================== 案卷 #05：玻璃花房的毒玫瑰 ======================== */
    g1: {
      kindTag: '📋 自述时间表',
      caption: '齐博士口供 · 19:45–20:30 实验室滞留声明',
      table: {
        headers: ['自述时段', '申报位置', '药剂接触声明'],
        rows: [
          ['19:45 - 20:30', '2F 兰花标本室', '坚称未进毒理试剂间，未碰喷淋药箱'],
        ],
      },
    },
    g2: {
      kindTag: '📈 喷淋液位曲线 SVG',
      caption: '恒温兰花房自动喷淋主药箱液位监控（19:40–20:20）',
      svg: svgWrap('0 0 360 144', `
        <rect x="4" y="4" width="352" height="136" rx="6" fill="#16211e" stroke="#4f8274" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#a8e6cf">GREENHOUSE MIST TANK LEVEL (mL)</text>
        <line x1="36" y1="116" x2="338" y2="116" stroke="#6d9c8e" stroke-width="1"/>
        <line x1="36" y1="30" x2="36" y2="116" stroke="#6d9c8e" stroke-width="1"/>
        <polyline points="40,88 150,88 168,46 245,46 276,104 334,104" fill="none" stroke="#ff8a65" stroke-width="2.4"/>
        <circle cx="168" cy="46" r="4.5" fill="#ff5252"/>
        <text x="176" y="42" font-size="9" font-weight="700" fill="#ffcdd2">19:58 异常突增 +450mL</text>
        <circle cx="245" cy="46" r="4" fill="#ffd54f"/>
        <text x="234" y="64" font-size="8.5" fill="#ffe082">20:10 定时喷淋</text>
        <text x="40" y="130" font-size="8.5" fill="#9bc7b9">19:40</text>
        <text x="152" y="130" font-size="8.5" fill="#ffab91">19:58</text>
        <text x="240" y="130" font-size="8.5" fill="#ffe082">20:10</text>
        <text x="314" y="130" font-size="8.5" fill="#9bc7b9">20:20</text>
      `),
    },
    g3: {
      kindTag: '🧪 毒理光谱仪报告',
      caption: '20:10 花房喷头残液 + 空气采样质谱分析',
      svg: svgWrap('0 0 360 132', `
        <rect x="4" y="4" width="352" height="124" rx="6" fill="#181c28" stroke="#5c6bc0" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#c5cae9">UV-MS SPECTRUM · NOZZLE RESIDUE</text>
        <line x1="26" y1="104" x2="338" y2="104" stroke="#7986cb" stroke-width="1"/>
        <path d="M30 104 L105 104 L120 34 L135 104 L220 104 L236 48 L252 104 L334 104" fill="none" stroke="#64b5f6" stroke-width="2.2"/>
        <text x="120" y="29" text-anchor="middle" font-size="9" font-weight="700" fill="#ff8a80">峰值#1: 乌头碱 (致死量)</text>
        <text x="244" y="43" text-anchor="middle" font-size="9" font-weight="700" fill="#82b1ff">峰值#2: Indigo-7 蓝光示踪</text>
      `),
    },
    g4: {
      kindTag: '📊 毒理试剂柜刷卡日志',
      caption: '剧毒试剂电子柜门禁与领用记录（19:30–20:10）',
      table: {
        headers: ['时间', '工牌编号', '领用人', '领用试剂明细'],
        rows: [
          ['19:52:14', 'ID-02', '齐博士', '乌头碱母液 500mL + Indigo-7 蓝色示踪剂'],
        ],
      },
    },
    g5: {
      kindTag: '📐 玻璃花房密室平面图',
      caption: '正门电子锁闭锁，北侧 40cm 换气百叶窗发现遗落物',
      svg: svgWrap('0 0 360 144', `
        <rect x="4" y="4" width="352" height="136" rx="6" fill="#f7eed9" stroke="#8a714d" stroke-width="1.5"/>
        <rect x="24" y="26" width="206" height="98" fill="#e6efe4" stroke="#425e46" stroke-width="2"/>
        <text x="34" y="44" font-size="10" font-weight="700" fill="#1e3522">恒温兰花玻璃房</text>
        <rect x="96" y="120" width="60" height="8" fill="#5d4037"/>
        <text x="126" y="136" text-anchor="middle" font-size="8.5" fill="#4e342e">正门电子锁（未开启）</text>
        <rect x="108" y="22" width="46" height="8" fill="#c62828"/>
        <text x="240" y="42" font-size="9" font-weight="700" fill="#b71c1c">北侧 40cm 换气百叶窗</text>
        <text x="240" y="56" font-size="8.5" fill="#4e342e">直通喷淋主药箱注液口</text>
        <text x="240" y="72" font-size="8.5" font-weight="700" fill="#8b1b17">滤网勾挂：「Q」字银袖扣</text>
        <circle cx="131" cy="76" r="14" fill="rgba(198,40,40,0.16)" stroke="#c62828" stroke-dasharray="3 2"/>
        <text x="131" y="79" text-anchor="middle" font-size="8.5" font-weight="700" fill="#8b1b17">陆教授</text>
      `),
    },
    g6: {
      kindTag: '📊 其余三人轨迹核验表',
      caption: '锅炉房、门厅基站与出园闸机交叉核验',
      table: {
        headers: ['人员', '19:40–20:25 核验位置', '客观佐证'],
        rows: [
          ['韩园丁', '地下锅炉房', '每 10 分钟手签压力表记录'],
          ['温小姐', '前台门厅', '跨洋通话基站锁定门厅'],
          ['杜教授', '已离园', '19:55 停车场闸机放行照片'],
        ],
      },
    },
    g7: {
      kindTag: '🔍 西装袖口紫外勘验',
      caption: '齐博士左右袖扣对比与紫外蓝光反应',
      table: {
        headers: ['勘验项', '右袖现状', '左袖现状'],
        rows: [
          ['银色袖扣', '完好（刻字「Q」）', '缺失（撕扯线头新鲜）'],
          ['365nm 紫外照检', '无荧光', '袖口边缘显 Indigo-7 亮蓝荧光'],
        ],
      },
    },
    g8: {
      kindTag: '📄 期刊撤稿草稿残页',
      caption: '陆教授抽屉查获的待发国际期刊邮件打印稿',
      table: {
        headers: ['收件方', '涉事作者', '处理决定'],
        rows: [['《国际植物学季刊》编辑部', '齐博士（第一作者）', '实名举证数据造假撤稿，取消副所长提名']],
      },
    },

    /* ======================== 案卷 #06：深海潜艇的失踪黑匣子 ======================== */
    u1: {
      kindTag: '📋 轮机长值班供述',
      caption: '方轮机长关于 02:10–02:35 动力舱值守与门卡去向口供',
      table: {
        headers: ['时段', '自称所在舱室', 'ENG-01 检修卡声明'],
        rows: [['02:10 - 02:35', '42°C 轮机舱修水泵（一步未离）', '声称上潜前已锁抽屉']],
      },
    },
    u2: {
      kindTag: '🌡️ 轮机舱红外热成像日志',
      caption: '动力舱自动安全监控人体热源状态（02:10–02:35）',
      svg: svgWrap('0 0 360 132', `
        <rect x="4" y="4" width="352" height="124" rx="6" fill="#171421" stroke="#7e57c2" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#d1c4e9">ENGINE ROOM THERMAL SENSOR (36.5°C)</text>
        <rect x="24" y="48" width="90" height="30" rx="3" fill="#ff7043"/>
        <text x="69" y="67" text-anchor="middle" font-size="9" font-weight="700" fill="#fff">02:10-02:17 在岗</text>
        <rect x="118" y="48" width="126" height="30" rx="3" fill="#2a223b" stroke="#ef5350" stroke-dasharray="4 3"/>
        <text x="181" y="67" text-anchor="middle" font-size="9" font-weight="700" fill="#ff8a80">02:17-02:29 空岗 12m</text>
        <rect x="248" y="48" width="88" height="30" rx="3" fill="#ff7043"/>
        <text x="292" y="67" text-anchor="middle" font-size="9" font-weight="700" fill="#fff">02:29-02:35 返岗</text>
      `),
    },
    u3: {
      kindTag: '🔐 密码舱门禁与物证单',
      caption: '02:21 静默解锁日志 + 钛合金卡扣化验',
      table: {
        headers: ['项目', '检出读数 / 成分'],
        rows: [
          ['02:21 静默开门刷卡', '万能检修卡 ENG-01'],
          ['黑匣子卡扣残留物', '新鲜白色特氟龙高压密封脂'],
        ],
      },
    },
    u4: {
      kindTag: '📊 全艇工牌与耗材配发簿',
      caption: '万能检修卡与特种密封脂领用归属',
      table: {
        headers: ['物资 / 卡片', '唯一归属舱室', '责任人'],
        rows: [
          ['万能检修卡 ENG-01', '动力与液压部', '方轮机长个人持有'],
          ['白色特氟龙高压密封脂', '仅轮机舱高压泵配发', '方轮机长领用保管'],
        ],
      },
    },
    u5: {
      kindTag: '📐 潜艇剖面 + 压载称重',
      caption: '艇尾 3 号备用压载箱 02:24 称重突变记录',
      svg: svgWrap('0 0 360 138', `
        <rect x="4" y="4" width="352" height="130" rx="6" fill="#13222e" stroke="#4fc3f7" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#b3e5fc">HAIYUAN-7 BALLAST #3 WEIGHT LOG</text>
        <rect x="20" y="34" width="320" height="44" rx="22" fill="#1e3648" stroke="#81d4fa" stroke-width="1.5"/>
        <text x="72" y="60" text-anchor="middle" font-size="9" fill="#e1f5fe">舰桥 / 声呐</text>
        <text x="176" y="60" text-anchor="middle" font-size="9" fill="#ffe082">密码舱 (02:21)</text>
        <rect x="242" y="42" width="84" height="28" rx="4" fill="#4a1e1e" stroke="#ff5252" stroke-width="1.5"/>
        <text x="284" y="60" text-anchor="middle" font-size="8.5" font-weight="700" fill="#ffcdd2">3#压载 +4.8kg</text>
        <text x="24" y="102" font-size="9" fill="#ffab91">02:24 读数骤增 +4.8kg（与黑匣子净重一致）· 18mm 螺栓新拧紧</text>
        <text x="24" y="118" font-size="8.5" fill="#b3e5fc">防拆蓝色铅封碎裂脱落</text>
      `),
    },
    u6: {
      kindTag: '📊 其余三人值班互证表',
      caption: '航行仪通话与宿舍门禁核验',
      table: {
        headers: ['船员', '02:15–02:34 轨迹', '互证记录'],
        rows: [
          ['雷艇长 & 宋声呐员', '舰桥 / 声呐室', '内线语音全程同步校准录音'],
          ['白研究员', '船员宿舍', '02:12 刷进、02:34 刷出（门禁连续）'],
        ],
      },
    },
    u7: {
      kindTag: '🔧 扭矩扳手钳口微观检测',
      caption: '方轮机长腰包 18mm 扳手附着物比对',
      table: {
        headers: ['检材', '附着微粒', '色谱比对结论'],
        rows: [['18mm 扭矩扳手钳口', '碎裂蓝色防拆铅封漆片', '与 3 号压载箱封口漆 100% 同批次']],
      },
    },
    u8: {
      kindTag: '📄 加密卫星短报残页',
      caption: '方轮机长储物柜暗格截获的境外交易暗语',
      table: {
        headers: ['买方', '目标标的', '交货方式', '报酬'],
        rows: [['境外深海采矿财团', '海渊七号矿脉黑匣子', '返港拆洗 3# 压载箱夹带', '五百万美元']],
      },
    },

    /* ======================== 案卷 #07：拍卖行的真假星月夜 ======================== */
    a1: {
      kindTag: '📋 修复师口供表',
      caption: '肖修复师关于准备室除尘与画筒物品声明',
      table: {
        headers: ['时段', '自称操作', '画筒内容申报'],
        rows: [['19:38 - 19:45', '仅擦拭防弹展箱外玻璃，未开箱', '仅装数张空白保护纸']],
      },
    },
    a2: {
      kindTag: '📈 恒湿箱湿度曲线 SVG',
      caption: '防弹展箱内部湿度传感（19:30 封箱 → 20:00 揭幕）',
      svg: svgWrap('0 0 360 138', `
        <rect x="4" y="4" width="352" height="130" rx="6" fill="#1b1c24" stroke="#90a4ae" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#cfd8dc">HUMIDITY BOX SENSOR (%RH · TARGET 50%)</text>
        <line x1="34" y1="112" x2="338" y2="112" stroke="#607d8b"/>
        <polyline points="36,44 136,44 152,96 206,96 226,48 334,48" fill="none" stroke="#4dd0e1" stroke-width="2.4"/>
        <rect x="148" y="34" width="62" height="72" fill="rgba(239,83,80,0.18)" stroke="#ef5350" stroke-dasharray="3 2"/>
        <text x="179" y="64" text-anchor="middle" font-size="9" font-weight="700" fill="#ffcdd2">19:42 开箱</text>
        <text x="179" y="78" text-anchor="middle" font-size="8.5" fill="#ff8a80">50%→34% 90s</text>
        <text x="36" y="125" font-size="8.5" fill="#90a4ae">19:30 封箱</text>
        <text x="300" y="125" font-size="8.5" fill="#90a4ae">20:00</text>
      `),
    },
    a3: {
      kindTag: '🧪 赝品紫外光谱单',
      caption: '台上假《雾港星月》颜料与干燥度鉴定',
      table: {
        headers: ['检测部位', '检出成分', '干燥时长'],
        rows: [
          ['右下角星辉笔触', 'TW-9 钛白荧光剂 + 快干亚麻油', '不足 12 小时（新鲜赶制）'],
        ],
      },
    },
    a4: {
      kindTag: '📊 修复工具包查获清单',
      caption: '肖修复师工具包与准备室门框暗盒核查',
      table: {
        headers: ['查获位置', '物证名称', '特征比对'],
        rows: [
          ['肖修复师工具包', 'TW-9 钛白荧光剂 + 快干亚麻油', '与赝品颜料光谱完全一致'],
          ['准备室门框磁铁盒', '私配黄铜展箱备用钥匙', '齿痕吻合恒湿箱铜锁'],
        ],
      },
    },
    a5: {
      kindTag: '🩻 画筒 X 光透视图 SVG',
      caption: '碳纤维手提画筒双层夹壁安检透视影像',
      svg: svgWrap('0 0 360 132', `
        <rect x="4" y="4" width="352" height="124" rx="6" fill="#0f1b24" stroke="#4dd0e1" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#80deea">X-RAY SCAN · CARBON ART TUBE</text>
        <rect x="28" y="38" width="304" height="58" rx="8" fill="#173042" stroke="#4dd0e1" stroke-width="2"/>
        <rect x="42" y="48" width="276" height="16" rx="3" fill="#21465e" stroke="#80deea" stroke-dasharray="3 2"/>
        <text x="180" y="59" text-anchor="middle" font-size="8.5" fill="#b2ebf2">表层：空白保护纸（伪装层）</text>
        <rect x="42" y="68" width="276" height="20" rx="3" fill="#4a1c1c" stroke="#ffab40" stroke-width="1.6"/>
        <text x="180" y="81" text-anchor="middle" font-size="9" font-weight="700" fill="#ffe082">双层暗格：卷藏 19 世纪铅白油画真迹！</text>
        <text x="28" y="114" font-size="8.5" fill="#80deea">高密度铅白底层吸收 X 光呈显著亮带，与真迹画幅尺寸一致</text>
      `),
    },
    a6: {
      kindTag: '📊 走廊监控与前台核验',
      caption: '19:30–19:58 全员在场位置交叉确认',
      table: {
        headers: ['人员', '19:30–19:58 核验状态'],
        rows: [
          ['程拍卖师', '前台聚光灯下连续主拍，全程有录像'],
          ['孟收藏家', '二楼 VIP 包厢内未离开'],
          ['准备室走廊监控', '19:38–19:45 仅肖修复师一人独自在室内'],
        ],
      },
    },
    a7: {
      kindTag: '🔍 展箱铜锁与纤维鉴定',
      caption: '恒湿箱锁芯刮痕及箱底掉落纤维比对',
      table: {
        headers: ['痕迹部位', '检验结论'],
        rows: [
          ['铜锁芯内壁', '新配黄铜钥匙新鲜划痕'],
          ['展箱绒布底部', '掉落白色蚕丝手套纤维（与肖修复师手套同源）'],
        ],
      },
    },
    a8: {
      kindTag: '📄 地下画廊催债函',
      caption: '从肖修复师手机备份恢复的加密债务通牒',
      table: {
        headers: ['债务人', '欠款金额', '到期要求'],
        rows: [['肖修复师', '八百万元（期货爆仓）', '今晚交出《雾港星月》真迹抵债']],
      },
    },

    /* ======================== 案卷 #08：孤岛灯塔的第七次雾笛 ======================== */
    l1: {
      kindTag: '📋 赵船长口供表',
      caption: '关于 21:15 外出路线与 22:00 餐厅在场自述',
      table: {
        headers: ['时段', '自称地点', '行动声明'],
        rows: [
          ['21:15 - 21:35', '北侧防波堤（白砂区）', '声称仅紧固缆绳，未去南码头货仓'],
          ['22:00 雾笛响', '灯塔餐厅', '与众人同坐喝茶（不在场证明）'],
        ],
      },
    },
    l2: {
      kindTag: '🌊 孤岛潮汐水位曲线 SVG',
      caption: '海事局实测 21:00–22:30 潮位高度（南码头基准）',
      svg: svgWrap('0 0 360 140', `
        <rect x="4" y="4" width="352" height="132" rx="6" fill="#10202e" stroke="#4fc3f7" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#b3e5fc">ISLAND TIDE LEVEL CURVE (METERS)</text>
        <line x1="32" y1="112" x2="338" y2="112" stroke="#546e7a"/>
        <line x1="32" y1="42" x2="338" y2="42" stroke="#ef5350" stroke-dasharray="4 3"/>
        <text x="228" y="37" font-size="8.5" fill="#ff8a80">货仓石阶水线 +3.1m</text>
        <path d="M36 68 Q106 24 148 40 T268 88 L334 102" fill="none" stroke="#29b6f6" stroke-width="2.5"/>
        <circle cx="116" cy="37" r="4.5" fill="#ff5252"/>
        <text x="116" y="60" text-anchor="middle" font-size="8.5" font-weight="700" fill="#ffcdd2">21:20 满潮 +3.2m</text>
        <circle cx="258" cy="85" r="4.5" fill="#ffd54f"/>
        <text x="258" y="75" text-anchor="middle" font-size="8.5" font-weight="700" fill="#ffe082">22:00 退潮 +2.1m</text>
      `),
    },
    l3: {
      kindTag: '📐 南码头货仓水线勘验',
      caption: '石阶脚印海水冲刷高度 + 凶器铁钩残漆记录',
      table: {
        headers: ['勘验位置', '关键物理特征'],
        rows: [
          ['货仓门口石阶', '撤离脚印被海水冲融，清晰潮湿水线高达 +3.1m'],
          ['凶器船用铁钩', '木柄蹭落鲜红色防锈船漆'],
        ],
      },
    },
    l4: {
      kindTag: '⚡ 雾笛控制箱电路图 SVG',
      caption: '灯塔雾笛开关箱非法并联的船用延时继电器',
      svg: svgWrap('0 0 360 132', `
        <rect x="4" y="4" width="352" height="124" rx="6" fill="#182026" stroke="#ffca28" stroke-width="1.5"/>
        <text x="14" y="20" font-size="10" font-weight="700" fill="#ffe082">FOGHORN RELAY TAMPER SCHEMATIC</text>
        <rect x="20" y="44" width="84" height="44" rx="4" fill="#263238" stroke="#90a4ae"/>
        <text x="62" y="64" text-anchor="middle" font-size="9" fill="#eceff1">21:20 手动</text>
        <text x="62" y="78" text-anchor="middle" font-size="8.5" fill="#b0bec5">拨动启动</text>
        <line x1="104" y1="66" x2="136" y2="66" stroke="#ffca28" stroke-width="2"/>
        <rect x="136" y="40" width="110" height="52" rx="4" fill="#4a1e1e" stroke="#ff5252" stroke-width="1.8"/>
        <text x="191" y="61" text-anchor="middle" font-size="9" font-weight="700" fill="#ffcdd2">船用机械延时继电器</text>
        <text x="191" y="78" text-anchor="middle" font-size="8.5" fill="#ff8a80">延时 +40 分钟</text>
        <line x1="246" y1="66" x2="274" y2="66" stroke="#ffca28" stroke-width="2"/>
        <rect x="274" y="44" width="66" height="44" rx="4" fill="#1e3a2f" stroke="#66bb6a"/>
        <text x="307" y="64" text-anchor="middle" font-size="9" fill="#c8e6c9">22:00</text>
        <text x="307" y="78" text-anchor="middle" font-size="8.5" fill="#a5d6a7">准时鸣笛</text>
      `),
    },
    l5: {
      kindTag: '📊 补给船备件与船漆核查',
      caption: '赵船长补给船工具间缺件及漆料批号比对',
      table: {
        headers: ['核查项', '补给船现状', '现场物证比对'],
        rows: [
          ['船用机械延时继电器', '备件箱缺损 1 块', '与雾笛箱非法并联件同型号'],
          ['船舷防锈红漆', '同批号鲜红防锈漆', '与凶器铁钩残漆 100% 吻合'],
        ],
      },
    },
    l6: {
      kindTag: '📊 餐厅互证与北堤勘验',
      caption: '21:10–21:40 其余三人互证 + 北防波堤缆绳状态',
      table: {
        headers: ['核验对象', '客观结论'],
        rows: [
          ['严少爷 / 宁医生 / 梅厨娘', '21:10–21:40 在餐厅及医务室互相印证'],
          ['北防波堤缆绳结', '表面积满干盐霜，当晚彻底无人触碰'],
        ],
      },
    },
    l7: {
      kindTag: '🔍 防滑胶靴砂粒检验',
      caption: '赵船长 21:35 脱于门口胶靴齿缝采样',
      table: {
        headers: ['采样部位', '检出成分', '岛内产地分布'],
        rows: [['赵船长胶靴齿缝', '黑玄武岩碎砂 + 湿铁锈末', '仅南码头货仓滩涂独有（北堤为白砂）']],
      },
    },
    l8: {
      kindTag: '📄 走私账册与实名举报稿',
      caption: '老严锁在货仓铁盒内的海运审计档案',
      table: {
        headers: ['被举报人', '涉嫌罪行', '举报计划'],
        rows: [['赵船长（补给船）', '长期走私珍贵海洋文物并虚报海运保险', '明早雾散后向海事警方实名提交']],
      },
    },
  };
})();
