package com.lifehub.plugins.playfun

import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经典桌游第 2 批（《失落之城》《宝石商途》）单元测试、防泄露校验、LAN 同步与第 5.5 层 AI 难度校准。
 */
class Batch7BoardGamesTest {

    @Test
    fun lostCitiesScoringNoSelfRedrawZeroLeakAndLanSync() {
        // 1. 计分公式精准校验
        assertEquals(0, LostCitiesEngine.expeditionScore(emptyList()))
        assertEquals(-40, LostCitiesEngine.expeditionScore(listOf(0))) // (0-20)*2 = -40
        assertEquals((5 + 8 + 10 - 20) * 2, LostCitiesEngine.expeditionScore(listOf(0, 5, 8, 10)))
        // 8 张满编奖励 +20
        val eight = listOf(0, 2, 3, 4, 5, 6, 7, 8) // sum=35, (35-20)*2 + 20 = 50
        assertEquals(50, LostCitiesEngine.expeditionScore(eight))

        // 2. 禁止刚弃即捡回 & LAN 手牌零泄露
        val engine = GameCatalog.engine(GameCatalog.ID_LOSTCITIES) as LostCitiesEngine
        var host = engine.startNew(77L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = engine.startNew(77L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))
        val hb0 = engine.decodeBoard(host)
        val fvHost = engine.extraFieldValues(host, GameMode.LAN_2P)
        val fvGuest = engine.extraFieldValues(guest, GameMode.LAN_2P)
        assertEquals("房主应只看到自己手牌", hb0.h0.joinToString(","), fvHost["lc_hand"])
        assertEquals("搭档应只看到自己手牌", hb0.h1.joinToString(","), fvGuest["lc_hand"])
        assertTrue("fieldValues 每字段均须 <= 500 字符", fvHost.values.all { it.length <= 500 })

        val card0 = hb0.h0.first()
        val suit0 = LostCitiesEngine.parseCard(card0)!!.first
        val afterDisc = engine.applyToken(hb0, "disc:$card0")!!
        assertNull("不可同回合捡回刚弃出的同色牌", engine.applyToken(afterDisc, "draw:$suit0"))

        // 3. LAN 双机完整对局直到牌堆抽空
        val rng = Random(123L)
        var guard = 0
        while (!host.finished && guard++ < 150) {
            val b = engine.decodeBoard(host)
            val turn = b.turn
            val hand = if (turn == 0) b.h0 else b.h1
            val exps = if (turn == 0) b.e0 else b.e1
            val params = if (b.phase == LostCitiesEngine.PHASE_PLAY) {
                val c = hand[rng.nextInt(hand.size)]
                val (s, v) = LostCitiesEngine.parseCard(c)!!
                if (engine.canPlayToExpedition(exps[s], v) && rng.nextBoolean()) {
                    mapOf("kind" to "play", "card" to c)
                } else {
                    mapOf("kind" to "disc", "card" to c)
                }
            } else {
                mapOf("kind" to "draw", "src" to "deck")
            }
            if (turn == 0) {
                host = engine.handleAction(host, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host), 2_050L + guard * 100L).state
            } else {
                guest = engine.handleAction(guest, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                host = engine.applyRemoteMove(host, engine.lastMoveToken(guest), 2_050L + guard * 100L).state
            }
        }
        assertTrue("LAN 失落之城双方都应完赛", host.finished && guest.finished)
        assertEquals(engine.decodeBoard(host).outcome, engine.decodeBoard(guest).outcome)
        assertEquals(engine.decodeBoard(host).e0, engine.decodeBoard(guest).e0)
    }

    @Test
    fun lostCitiesThreeTierAiDifficultyCalibration() {
        val engine = GameCatalog.engine(GameCatalog.ID_LOSTCITIES) as LostCitiesEngine
        fun runTier(tier: Int, games: Int): Double {
            var aiWins = 0
            for (seed in 1..games) {
                val rng = Random(seed * 419L + tier * 29L)
                var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
                var guard = 0
                while (!state.finished && guard++ < 140) {
                    val b = engine.decodeBoard(state)
                    val params = if (b.phase == LostCitiesEngine.PHASE_DRAW) {
                        mapOf("kind" to "draw", "src" to "deck")
                    } else {
                        pickLostCitiesPlayerMove(engine, b, tier, rng)
                    }
                    state = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 200L).state
                }
                assertTrue("失落之城单人局应完赛", state.finished)
                if (engine.decodeBoard(state).outcome == 1) aiWins++
            }
            return aiWins * 100.0 / games
        }

        val r = runTier(0, 18)
        val c = runTier(1, 18)
        val t = runTier(2, 18)
        println(String.format(Locale.US, "[Difficulty] 失落之城 AI胜率: vsRandom=%.0f%%, vsCasual=%.0f%%, vsTactical=%.0f%%", r, c, t))
        assertTrue("失落之城 AI 对随机应显著占优 (实际 $r%)", r >= 80.0)
    }

    private fun pickLostCitiesPlayerMove(
        engine: LostCitiesEngine,
        b: LostCitiesEngine.Board,
        tier: Int,
        rng: Random,
    ): Map<String, String> {
        val hand = b.h0
        if (tier == 0 || (tier == 1 && rng.nextBoolean())) {
            val c = hand[rng.nextInt(hand.size)]
            val (s, v) = LostCitiesEngine.parseCard(c)!!
            return if (engine.canPlayToExpedition(b.e0[s], v) && rng.nextBoolean()) {
                mapOf("kind" to "play", "card" to c)
            } else {
                mapOf("kind" to "disc", "card" to c)
            }
        }
        // 启发式：优先往已开路线出最小可出牌，或总潜力 >= 16 开新线，否则弃死牌/低分牌
        val playable = hand.mapNotNull { c ->
            val (s, v) = LostCitiesEngine.parseCard(c) ?: return@mapNotNull null
            if (!engine.canPlayToExpedition(b.e0[s], v)) return@mapNotNull null
            val opened = b.e0[s].isNotEmpty()
            val suitSum = hand.mapNotNull { LostCitiesEngine.parseCard(it) }.filter { it.first == s }.sumOf { it.second }
            if (opened) (20 - v) to c else if (suitSum >= 16 && v <= 5) (10 - v) to c else null
        }
        if (playable.isNotEmpty()) {
            return mapOf("kind" to "play", "card" to playable.maxByOrNull { it.first }!!.second)
        }
        val disc = hand.minByOrNull { c ->
            val (s, v) = LostCitiesEngine.parseCard(c)!!
            if (b.e0[s].isNotEmpty() && !engine.canPlayToExpedition(b.e0[s], v)) -100 else v
        }!!
        return mapOf("kind" to "disc", "card" to disc)
    }

    @Test
    fun splendorTokenConservationNoblesEndgameAndLanSync() {
        val engine = GameCatalog.engine(GameCatalog.ID_SPLENDOR) as SplendorEngine
        var host = engine.startNew(88L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "0"))
        var guest = engine.startNew(88L, 1_000L, mapOf("mode" to "LAN_2P", "localSide" to "1"))

        val fv = engine.extraFieldValues(host, GameMode.LAN_2P)
        assertTrue("fieldValues 每字段均须 <= 500 字符", fv.values.all { it.length <= 500 })

        // 验证黄金百搭购买 + 贵族自动来访
        val testCard = SplendorEngine.CARD_MAP[3]!! // tier 1, bonus=0(白), pts=1, cost=[0,0,4,0,0]
        val richBoard = SplendorEngine.Board(
            bank = listOf(4, 4, 2, 4, 4, 3),
            m1 = listOf(3, 5, 10, 15),
            m2 = listOf(24, 28, 32, 36),
            m3 = listOf(42, 45, 48, 50),
            nobles = listOf(0), // 美第奇公爵: 4白+4蓝
            p0 = SplendorEngine.PlayerState(
                tokens = listOf(0, 0, 2, 0, 0, 2), // 2绿+2金 支付 4绿
                bonuses = listOf(3, 4, 0, 0, 0),   // 买完变 4白+4蓝 -> 触发贵族 +3
                points = 11,
            ),
            turn = 0,
        )
        val bought = engine.applyToken(richBoard, "buy:1,0")!!
        assertEquals("应获得卡分 1 + 贵族 3 = 15 分", 15, bought.p0.points)
        assertEquals("贵族列表应被领走", emptyList<Int>(), bought.nobles)
        assertTrue("达 15 分应触发终局回合", bought.finalRound)
        assertEquals("先手达标后后手仍有最后 1 回合", -1, bought.outcome)
        // 验证宝石守恒
        for (c in 0..5) {
            assertEquals(SplendorEngine.INITIAL_BANK[c], bought.bank[c] + bought.p0.tokens[c] + bought.p1.tokens[c])
        }

        // LAN 双机完整对局直到终局
        val rng = Random(314L)
        var guard = 0
        while (!host.finished && guard++ < 130) {
            val b = engine.decodeBoard(host)
            val turn = b.turn
            val params = pickSplendorMove(engine, b, turn, tier = 2, rng = rng)
            if (turn == 0) {
                host = engine.handleAction(host, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                guest = engine.applyRemoteMove(guest, engine.lastMoveToken(host), 2_050L + guard * 100L).state
            } else {
                guest = engine.handleAction(guest, PLAYFUN_ACTION_TAP, params, 2_000L + guard * 100L).state
                host = engine.applyRemoteMove(host, engine.lastMoveToken(guest), 2_050L + guard * 100L).state
            }
        }
        assertTrue("LAN 宝石商途双方都应完赛", host.finished && guest.finished)
        assertEquals(engine.decodeBoard(host).p0.points, engine.decodeBoard(guest).p0.points)
        assertEquals(engine.decodeBoard(host).p1.points, engine.decodeBoard(guest).p1.points)
    }

    @Test
    fun splendorThreeTierAiDifficultyCalibration() {
        val engine = GameCatalog.engine(GameCatalog.ID_SPLENDOR) as SplendorEngine
        fun runTier(tier: Int, games: Int): Double {
            var aiWins = 0
            for (seed in 1..games) {
                val rng = Random(seed * 739L + tier * 37L)
                var state = engine.startNew(seed.toLong(), 1_000L, mapOf("mode" to "SINGLE"))
                var guard = 0
                while (!state.finished && guard++ < 90) {
                    val b = engine.decodeBoard(state)
                    val params = pickSplendorMove(engine, b, 0, tier, rng)
                    val step = engine.handleAction(state, PLAYFUN_ACTION_TAP, params, 1_000L + guard * 200L)
                    if (!step.changed) break
                    state = step.state
                }
                assertTrue("宝石商途单人局应完赛 (seed=$seed, tier=$tier)", state.finished)
                if (engine.decodeBoard(state).outcome == 1) aiWins++
            }
            return aiWins * 100.0 / games
        }

        val r = runTier(0, 16)
        val c = runTier(1, 16)
        val t = runTier(2, 16)
        println(String.format(Locale.US, "[Difficulty] 宝石商途 AI胜率: vsRandom=%.0f%%, vsCasual=%.0f%%, vsTactical=%.0f%%", r, c, t))
        assertTrue("宝石商途 AI 对随机应显著占优 (实际 $r%)", r >= 70.0)
    }

    private fun pickSplendorMove(
        engine: SplendorEngine,
        b: SplendorEngine.Board,
        side: Int,
        tier: Int,
        rng: Random,
    ): Map<String, String> {
        val p = if (side == 0) b.p0 else b.p1
        val markets = listOf(1 to b.m1, 2 to b.m2, 3 to b.m3)
        // 尝试购买
        val buyable = ArrayList<Pair<Int, Map<String, String>>>()
        p.reserved.forEachIndexed { idx, cid ->
            val card = SplendorEngine.CARD_MAP[cid] ?: return@forEachIndexed
            if (engine.canAfford(p, card)) buyable.add((card.points * 10 + 5) to mapOf("kind" to "buyR", "idx" to idx.toString()))
        }
        for ((t, row) in markets) {
            row.forEachIndexed { slot, cid ->
                val card = SplendorEngine.CARD_MAP[cid] ?: return@forEachIndexed
                if (engine.canAfford(p, card)) buyable.add((card.points * 10 + 3) to mapOf("kind" to "buy", "tier" to t.toString(), "slot" to slot.toString()))
            }
        }
        if (buyable.isNotEmpty() && (tier >= 1 || rng.nextInt(10) < 7)) {
            return if (tier == 2) buyable.maxByOrNull { it.first }!!.second else buyable[rng.nextInt(buyable.size)].second
        }
        // 否则拿宝石（即使满 10 枚引擎也会自动置换多余筹码，绝不死锁）
        val avail = (0 until SplendorEngine.GEM_COLORS).filter { b.bank[it] > 0 }
        if (avail.isNotEmpty()) {
            val chosen = if (tier == 2) {
                val target = markets.flatMap { it.second }.mapNotNull { SplendorEngine.CARD_MAP[it] }.minByOrNull { card ->
                    (0 until 5).sumOf { c -> (card.cost[c] - p.bonuses[c] - p.tokens[c]).coerceAtLeast(0) }
                }
                avail.sortedByDescending { c ->
                    target?.let { (it.cost[c] - p.bonuses[c] - p.tokens[c]).coerceAtLeast(0) } ?: 0
                }.take(minOf(3, avail.size))
            } else {
                avail.shuffled(rng).take(minOf(3, avail.size))
            }
            return mapOf("kind" to "take3", "colors" to chosen.joinToString(","))
        }
        // 筹码满 10 枚且买不起 -> 预订第一张可见卡
        for ((t, row) in markets) {
            val slot = row.indexOfFirst { it >= 0 }
            if (slot >= 0 && p.reserved.size < SplendorEngine.MAX_RESERVED) {
                return mapOf("kind" to "res", "tier" to t.toString(), "slot" to slot.toString())
            }
        }
        return mapOf("kind" to "take3", "colors" to avail.first().toString())
    }
}
