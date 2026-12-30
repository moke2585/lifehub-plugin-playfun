package com.lifehub.plugins.playfun

import com.lifehub.pluginapi.PluginDataTone
import com.lifehub.pluginapi.PluginMetric
import com.lifehub.pluginapi.PluginMotionBoardData
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 铁甲海战（Battleship）核心引擎。
 *
 * 规则：
 * - 10×10 海图，5 艘经典战舰：航母(5)、战列舰(4)、巡洋舰(3)、潜艇(3)、驱逐舰(2)，共 17 个舰体格。
 * - 阶段一（DEPLOY）：双方各自在己方海图秘密布阵（支持点选放置、旋转、随机布阵），点击「准备开火」锁定舰队。
 *   双人热点模式下通过 `deploy:...` 同步己方加密布局，双方均就绪后自动进入交战；WebStage 绝不向玩家暴露对手未击沉舰船坐标。
 * - 阶段二（BATTLE）：轮流向敌方雷达海图开炮（`fire:r,c`）。命中舰体获得连击机会继续开火，落水则换对方回合。
 *   全歼敌方 5 艘战舰获胜。
 * - 单人模式配备 Hunt/Target 概率热力图 AI：未发现目标时按棋盘奇偶与剩余舰船长度密度索敌，命中后沿轴线精准追击。
 */
class BattleshipEngine(override val definition: GameDefinition) : PlayFunGameEngine {

    @Serializable
    data class Ship(
        val id: String,
        val name: String,
        val length: Int,
        val row: Int,
        val col: Int,
        val horizontal: Boolean,
    ) {
        fun cells(): List<Pair<Int, Int>> = (0 until length).map { i ->
            if (horizontal) row to (col + i) else (row + i) to col
        }
    }

    @Serializable
    data class Shot(
        val row: Int,
        val col: Int,
        val hit: Boolean,
    )

    @Serializable
    data class Board(
        val phase: String = PHASE_DEPLOY,
        val p0Ships: List<Ship> = emptyList(),
        val p1Ships: List<Ship> = emptyList(),
        val p0Ready: Boolean = false,
        val p1Ready: Boolean = false,
        /** p0 向 p1 海图发射的炮弹 */
        val p0Shots: List<Shot> = emptyList(),
        /** p1 向 p0 海图发射的炮弹 */
        val p1Shots: List<Shot> = emptyList(),
        val turn: Int = 0,
        /** -1 未结束 / 0 先手胜 / 1 后手胜 */
        val outcome: Int = -1,
        val revision: Int = 0,
        val lastToken: String = "",
        val lastEvent: String = "请部署己方 5 艘战舰后点击「准备开火」",
    )

    @Serializable
    data class WebSnapshot(
        val phase: String,
        val localSide: Int,
        val mode: String,
        val turn: Int,
        val ownReady: Boolean,
        val enemyReady: Boolean,
        val ownShips: List<Ship>,
        val ownShotsReceived: List<Shot>,
        val enemyShotsFired: List<Shot>,
        /** 仅展示已被完全击沉的敌舰（或对局结束后展示全部敌舰），绝不泄露未击沉坐标！ */
        val revealedEnemyShips: List<Ship>,
        val ownSunkIds: List<String>,
        val enemySunkIds: List<String>,
        val outcome: Int,
        val revision: Int,
        val lastEvent: String,
    )

    data class ShipSpec(val id: String, val name: String, val length: Int)

    override val lanSyncMode: LanSyncMode = LanSyncMode.TURN_BASED

    override fun sanitizeBoardSize(value: Int): Int = BOARD_SIZE

    override fun boardLabel(boardSize: Int): String = "${BOARD_SIZE}×${BOARD_SIZE}"

    override fun detailStatsKey(boardSize: Int): String = STATS_KEY

    override fun startNew(
        seed: Long,
        nowMillis: Long,
        options: Map<String, String>,
    ): GameStateEnvelope {
        val mode = options.playFunMode(GameMode.SINGLE)
        val localSide = if (mode == GameMode.LAN_2P) options.playFunLocalSide() else 0
        val rng = Random(seed xor (localSide.toLong() * 31337L))
        val initialOwnShips = generateRandomFleet(rng)
        val board = if (localSide == 0) {
            Board(p0Ships = initialOwnShips)
        } else {
            Board(p1Ships = initialOwnShips)
        }
        return GameStateEnvelope(
            gameId = definition.id,
            mode = mode,
            seed = seed,
            startedAt = nowMillis,
            boardSize = BOARD_SIZE,
            localSide = localSide,
            lastActiveAt = nowMillis,
            boardJson = playFunJson.encodeToString(board),
        )
    }

    override fun handleAction(
        state: GameStateEnvelope,
        action: String,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (action != PLAYFUN_ACTION_TAP) return GameStepResult(state, changed = false)
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)
        val kind = params["kind"].orEmpty()

        return when (kind) {
            "randomize" -> handleRandomize(state, board, nowMillis)
            "place_ship" -> handlePlaceShip(state, board, params, nowMillis)
            "ready" -> handleReady(state, board, nowMillis)
            "fire" -> handleFire(state, board, params, nowMillis)
            else -> GameStepResult(state, changed = false)
        }
    }

    private fun handleRandomize(
        state: GameStateEnvelope,
        board: Board,
        nowMillis: Long,
    ): GameStepResult {
        if (board.phase != PHASE_DEPLOY) return GameStepResult(state, changed = false)
        val ownReady = if (state.localSide == 0) board.p0Ready else board.p1Ready
        if (ownReady) return GameStepResult(state, changed = false, message = "舰队已锁定")
        val fleet = generateRandomFleet(Random(nowMillis xor (board.revision.toLong() * 997L)))
        val next = if (state.localSide == 0) {
            board.copy(p0Ships = fleet, revision = board.revision + 1, lastToken = "", lastEvent = "已重新随机布阵")
        } else {
            board.copy(p1Ships = fleet, revision = board.revision + 1, lastToken = "", lastEvent = "已重新随机布阵")
        }
        return GameStepResult(
            state = state.copy(boardJson = playFunJson.encodeToString(next), lastActiveAt = nowMillis),
            changed = true,
        )
    }

    private fun handlePlaceShip(
        state: GameStateEnvelope,
        board: Board,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (board.phase != PHASE_DEPLOY) return GameStepResult(state, changed = false)
        val ownReady = if (state.localSide == 0) board.p0Ready else board.p1Ready
        if (ownReady) return GameStepResult(state, changed = false, message = "舰队已锁定")
        val shipId = params["shipId"].orEmpty()
        val row = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val col = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val horizontal = params["horizontal"]?.toBooleanStrictOrNull() ?: true
        val spec = FLEET_SPECS.firstOrNull { it.id == shipId } ?: return GameStepResult(state, changed = false)
        val ownShips = if (state.localSide == 0) board.p0Ships else board.p1Ships
        val candidate = Ship(spec.id, spec.name, spec.length, row, col, horizontal)
        val others = ownShips.filterNot { it.id == shipId }
        if (!isShipPlacementValid(candidate, others)) {
            return GameStepResult(state, changed = false, message = "${spec.name} 超出海域或与其他舰船重叠")
        }
        val updatedFleet = others + candidate
        val next = if (state.localSide == 0) {
            board.copy(p0Ships = updatedFleet, revision = board.revision + 1, lastToken = "", lastEvent = "已调整 ${spec.name} 位置")
        } else {
            board.copy(p1Ships = updatedFleet, revision = board.revision + 1, lastToken = "", lastEvent = "已调整 ${spec.name} 位置")
        }
        return GameStepResult(
            state = state.copy(boardJson = playFunJson.encodeToString(next), lastActiveAt = nowMillis),
            changed = true,
        )
    }

    private fun handleReady(
        state: GameStateEnvelope,
        board: Board,
        nowMillis: Long,
    ): GameStepResult {
        if (board.phase != PHASE_DEPLOY) return GameStepResult(state, changed = false)
        val ownShips = if (state.localSide == 0) board.p0Ships else board.p1Ships
        if (!isFleetComplete(ownShips)) {
            return GameStepResult(state, changed = false, message = "请先完整部署 5 艘战舰")
        }
        val deployToken = encodeDeployToken(state.localSide, ownShips)
        var next = if (state.localSide == 0) {
            board.copy(p0Ready = true, lastToken = deployToken, revision = board.revision + 1)
        } else {
            board.copy(p1Ready = true, lastToken = deployToken, revision = board.revision + 1)
        }

        if (state.mode == GameMode.SINGLE) {
            val aiFleet = generateRandomFleet(Random(state.seed xor 0x5A5A5AL xor nowMillis))
            next = next.copy(
                p1Ships = aiFleet,
                p1Ready = true,
                phase = PHASE_BATTLE,
                turn = 0,
                lastEvent = "双方舰队部署完毕，请点击敌方雷达格开火！",
            )
        } else if (next.p0Ready && next.p1Ready) {
            next = next.copy(
                phase = PHASE_BATTLE,
                turn = 0,
                lastEvent = if (state.localSide == 0) "双方均已就绪，由你先手开火！" else "双方均已就绪，等待房主先手开火…",
            )
        } else {
            next = next.copy(lastEvent = "己方舰队已锁定，等待对手完成部署…")
        }

        return GameStepResult(
            state = state.copy(
                steps = state.steps + 1,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
        )
    }

    private fun handleFire(
        state: GameStateEnvelope,
        board: Board,
        params: Map<String, String>,
        nowMillis: Long,
    ): GameStepResult {
        if (board.phase != PHASE_BATTLE || board.outcome >= 0) return GameStepResult(state, changed = false)
        if (board.turn != state.localSide) {
            return GameStepResult(state, changed = false, message = "请等待对手开火")
        }
        val r = params["row"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        val c = params["col"]?.toIntOrNull() ?: return GameStepResult(state, changed = false)
        var next = applyFire(board, state.localSide, r, c)
            ?: return GameStepResult(state, changed = false, message = "该坐标已经炮击过了")
        var nextSteps = state.steps + 1

        // 单人模式：若玩家落水换 AI 回合，AI 持续开火直到落水或获胜（连击规则）
        if (state.mode == GameMode.SINGLE && next.outcome < 0 && next.turn == 1) {
            val rng = Random(state.seed xor (nextSteps.toLong() * 1315423911L))
            var guard = 0
            while (next.outcome < 0 && next.turn == 1 && guard++ < 25) {
                val (ar, ac) = chooseAiShot(next, rng) ?: break
                next = applyFire(next, 1, ar, ac) ?: break
                nextSteps += 1
            }
        }

        val finished = next.outcome >= 0
        val result = outcomeResult(next.outcome, state.localSide)
        return GameStepResult(
            state = state.copy(
                finished = finished,
                result = result,
                steps = nextSteps,
                elapsedMs = accumulateElapsedMs(state, nowMillis),
                lastActiveAt = nowMillis,
                boardJson = playFunJson.encodeToString(next),
            ),
            changed = true,
            message = when {
                finished && result == HistoryResult.WIN -> "敌方舰队全灭，海战大捷！"
                finished && result == HistoryResult.LOSE -> "我方舰队已被全歼"
                else -> null
            },
        )
    }

    override fun lastMoveToken(state: GameStateEnvelope): String? =
        decodeBoard(state).lastToken.takeIf { it.isNotBlank() }

    override fun applyRemoteMove(
        state: GameStateEnvelope,
        token: String,
        nowMillis: Long,
    ): GameStepResult {
        if (state.finished) return GameStepResult(state, changed = false)
        val board = decodeBoard(state)

        if (token.startsWith("deploy:")) {
            val (side, ships) = decodeDeployToken(token) ?: return GameStepResult(state, changed = false)
            if (side == state.localSide || !isFleetComplete(ships)) return GameStepResult(state, changed = false)
            var next = if (side == 0) {
                board.copy(p0Ships = ships, p0Ready = true, revision = board.revision + 1)
            } else {
                board.copy(p1Ships = ships, p1Ready = true, revision = board.revision + 1)
            }
            next = if (next.p0Ready && next.p1Ready) {
                next.copy(
                    phase = PHASE_BATTLE,
                    turn = 0,
                    lastEvent = if (state.localSide == 0) "对手已就绪，由你先手开火！" else "双方均已就绪，等待房主先手开火…",
                )
            } else {
                next.copy(lastEvent = "对手已完成部署，请尽快锁定己方舰队！")
            }
            return GameStepResult(
                state = state.copy(
                    steps = state.steps + 1,
                    elapsedMs = accumulateElapsedMs(state, nowMillis),
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(next),
                ),
                changed = true,
            )
        }

        if (token.startsWith("fire:")) {
            if (board.phase != PHASE_BATTLE || board.outcome >= 0) return GameStepResult(state, changed = false)
            val remoteSide = 1 - state.localSide
            if (board.turn != remoteSide) return GameStepResult(state, changed = false)
            val coords = token.removePrefix("fire:").split(",")
            if (coords.size != 2) return GameStepResult(state, changed = false)
            val r = coords[0].toIntOrNull() ?: return GameStepResult(state, changed = false)
            val c = coords[1].toIntOrNull() ?: return GameStepResult(state, changed = false)
            val next = applyFire(board, remoteSide, r, c) ?: return GameStepResult(state, changed = false)
            val finished = next.outcome >= 0
            val result = outcomeResult(next.outcome, state.localSide)
            return GameStepResult(
                state = state.copy(
                    finished = finished,
                    result = result,
                    steps = state.steps + 1,
                    elapsedMs = accumulateElapsedMs(state, nowMillis),
                    lastActiveAt = nowMillis,
                    boardJson = playFunJson.encodeToString(next),
                ),
                changed = true,
            )
        }
        return GameStepResult(state, changed = false)
    }

    private fun applyFire(board: Board, attacker: Int, r: Int, c: Int): Board? {
        if (r !in 0 until BOARD_SIZE || c !in 0 until BOARD_SIZE) return null
        val shots = if (attacker == 0) board.p0Shots else board.p1Shots
        if (shots.any { it.row == r && it.col == c }) return null
        val targetShips = if (attacker == 0) board.p1Ships else board.p0Ships
        val hitShip = targetShips.firstOrNull { ship -> ship.cells().any { it.first == r && it.second == c } }
        val isHit = hitShip != null
        val updatedShots = shots + Shot(r, c, isHit)
        val hitSet = updatedShots.filter { it.hit }.map { it.row to it.col }.toSet()
        val sunkNow = hitShip != null && hitShip.cells().all { it in hitSet }
        val allSunk = targetShips.isNotEmpty() && targetShips.all { ship -> ship.cells().all { it in hitSet } }
        val outcome = if (allSunk) attacker else -1
        val nextTurn = if (allSunk || isHit) attacker else 1 - attacker
        val coordLabel = "${'A' + c}${r + 1}"
        val eventText = when {
            allSunk -> "击沉 ${hitShip?.name.orEmpty()}！全歼敌方舰队！"
            sunkNow -> "命中 $coordLabel，击沉 ${hitShip?.name.orEmpty()}！获得连击"
            isHit -> "命中 $coordLabel！火光冲天，继续开火"
            else -> "炮击 $coordLabel 落水，换手"
        }
        return board.copy(
            p0Shots = if (attacker == 0) updatedShots else board.p0Shots,
            p1Shots = if (attacker == 1) updatedShots else board.p1Shots,
            turn = nextTurn,
            outcome = outcome,
            revision = board.revision + 1,
            lastToken = "fire:$r,$c",
            lastEvent = eventText,
        )
    }

    // -------------------------------------------------------------------------
    // Hunt / Target 概率热力图 AI
    // -------------------------------------------------------------------------

    private fun chooseAiShot(board: Board, random: Random): Pair<Int, Int>? {
        val shots = board.p1Shots
        val shotMap = shots.associateBy { it.row to it.col }
        val sunkCells = board.p0Ships
            .filter { ship -> ship.cells().all { shotMap[it]?.hit == true } }
            .flatMap { it.cells() }
            .toSet()
        val activeHits = shots.filter { it.hit && (it.row to it.col) !in sunkCells }

        // Target 模式：围绕未击沉命中点沿轴线优先追击
        if (activeHits.isNotEmpty()) {
            val priority = ArrayList<Pair<Int, Int>>()
            val secondary = ArrayList<Pair<Int, Int>>()
            val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
            for (h in activeHits) {
                val hasHoriz = activeHits.any { it.row == h.row && kotlin.math.abs(it.col - h.col) == 1 }
                val hasVert = activeHits.any { it.col == h.col && kotlin.math.abs(it.row - h.row) == 1 }
                for ((dr, dc) in dirs) {
                    val nr = h.row + dr
                    val nc = h.col + dc
                    if (nr !in 0 until BOARD_SIZE || nc !in 0 until BOARD_SIZE) continue
                    if ((nr to nc) in shotMap) continue
                    if ((hasHoriz && dr == 0) || (hasVert && dc == 0)) {
                        priority.add(nr to nc)
                    } else {
                        secondary.add(nr to nc)
                    }
                }
            }
            if (priority.isNotEmpty()) return priority[random.nextInt(priority.size)]
            if (secondary.isNotEmpty()) return secondary[random.nextInt(secondary.size)]
        }

        // Hunt 模式：统计剩余舰船所有合法摆法的重叠概率密度
        val remainingLengths = board.p0Ships
            .filter { ship -> !ship.cells().all { shotMap[it]?.hit == true } }
            .map { it.length }
            .ifEmpty { listOf(2) }
        val heat = Array(BOARD_SIZE) { IntArray(BOARD_SIZE) }
        for (len in remainingLengths) {
            for (r in 0 until BOARD_SIZE) {
                for (c in 0..BOARD_SIZE - len) {
                    if ((0 until len).all { i -> (r to (c + i)) !in shotMap }) {
                        for (i in 0 until len) heat[r][c + i]++
                    }
                }
            }
            for (r in 0..BOARD_SIZE - len) {
                for (c in 0 until BOARD_SIZE) {
                    if ((0 until len).all { i -> ((r + i) to c) !in shotMap }) {
                        for (i in 0 until len) heat[r + i][c]++
                    }
                }
            }
        }
        var bestVal = -1
        val bestCells = ArrayList<Pair<Int, Int>>()
        for (r in 0 until BOARD_SIZE) {
            for (c in 0 until BOARD_SIZE) {
                if ((r to c) in shotMap) continue
                val score = heat[r][c] * 2 + if ((r + c) % 2 == 0) 1 else 0
                if (score > bestVal) {
                    bestVal = score
                    bestCells.clear()
                    bestCells.add(r to c)
                } else if (score == bestVal) {
                    bestCells.add(r to c)
                }
            }
        }
        return bestCells.takeIf { it.isNotEmpty() }?.let { it[random.nextInt(it.size)] }
    }

    // -------------------------------------------------------------------------
    // 舰队布阵校验与序列化
    // -------------------------------------------------------------------------

    fun generateRandomFleet(random: Random): List<Ship> {
        val placed = ArrayList<Ship>()
        for (spec in FLEET_SPECS) {
            var ok = false
            for (attempt in 0 until 200) {
                val horiz = random.nextBoolean()
                val maxR = if (horiz) BOARD_SIZE else BOARD_SIZE - spec.length + 1
                val maxC = if (horiz) BOARD_SIZE - spec.length + 1 else BOARD_SIZE
                val candidate = Ship(
                    id = spec.id,
                    name = spec.name,
                    length = spec.length,
                    row = random.nextInt(maxR),
                    col = random.nextInt(maxC),
                    horizontal = horiz,
                )
                if (isShipPlacementValid(candidate, placed)) {
                    placed.add(candidate)
                    ok = true
                    break
                }
            }
            if (!ok) {
                // 确定性兜底排布（绝不失败）
                val row = placed.size * 2
                placed.add(Ship(spec.id, spec.name, spec.length, row.coerceAtMost(BOARD_SIZE - 1), 0, true))
            }
        }
        return placed
    }

    fun isShipPlacementValid(candidate: Ship, others: List<Ship>): Boolean {
        val cells = candidate.cells()
        if (cells.any { (r, c) -> r !in 0 until BOARD_SIZE || c !in 0 until BOARD_SIZE }) return false
        val occupied = others.flatMap { it.cells() }.toSet()
        return cells.none { it in occupied }
    }

    fun isFleetComplete(ships: List<Ship>): Boolean {
        if (ships.size != FLEET_SPECS.size) return false
        val expectedIds = FLEET_SPECS.map { it.id }.toSet()
        if (ships.map { it.id }.toSet() != expectedIds) return false
        val occupied = HashSet<Pair<Int, Int>>()
        for (ship in ships) {
            val spec = FLEET_SPECS.firstOrNull { it.id == ship.id } ?: return false
            if (ship.length != spec.length) return false
            for (cell in ship.cells()) {
                if (cell.first !in 0 until BOARD_SIZE || cell.second !in 0 until BOARD_SIZE) return false
                if (!occupied.add(cell)) return false
            }
        }
        return true
    }

    private fun encodeDeployToken(side: Int, ships: List<Ship>): String {
        val body = FLEET_SPECS.joinToString(";") { spec ->
            val s = ships.first { it.id == spec.id }
            "${s.id},${s.row},${s.col},${if (s.horizontal) "H" else "V"}"
        }
        return "deploy:$side:$body"
    }

    private fun decodeDeployToken(token: String): Pair<Int, List<Ship>>? {
        val rest = token.removePrefix("deploy:")
        val sep = rest.indexOf(':')
        if (sep <= 0) return null
        val side = rest.substring(0, sep).toIntOrNull() ?: return null
        val parts = rest.substring(sep + 1).split(";")
        val ships = parts.mapNotNull { entry ->
            val f = entry.split(",")
            if (f.size != 4) return@mapNotNull null
            val spec = FLEET_SPECS.firstOrNull { it.id == f[0] } ?: return@mapNotNull null
            val r = f[1].toIntOrNull() ?: return@mapNotNull null
            val c = f[2].toIntOrNull() ?: return@mapNotNull null
            val h = f[3] == "H"
            Ship(spec.id, spec.name, spec.length, r, c, h)
        }
        return side to ships
    }

    override fun renderBoard(state: GameStateEnvelope, viewerId: String): PluginMotionBoardData {
        val board = decodeBoard(state)
        return PluginMotionBoardData(
            rows = BOARD_SIZE,
            cols = BOARD_SIZE,
            revision = board.revision,
            locked = state.finished || (board.phase == PHASE_BATTLE && board.turn != state.localSide),
            subtitle = board.lastEvent,
            items = emptyList(),
        )
    }

    override fun renderMetrics(state: GameStateEnvelope, viewerId: String): List<PluginMetric> {
        val board = decodeBoard(state)
        val status = when {
            board.outcome >= 0 -> if (board.outcome == state.localSide) "胜利" else "落败"
            board.phase == PHASE_DEPLOY -> "布阵中"
            board.turn == state.localSide -> "我方开火"
            else -> "敌方回合"
        }
        val ownFired = if (state.localSide == 0) board.p0Shots else board.p1Shots
        val hits = ownFired.count { it.hit }
        val tone = when (state.result) {
            HistoryResult.WIN -> PluginDataTone.POSITIVE
            HistoryResult.LOSE -> PluginDataTone.NEGATIVE
            else -> PluginDataTone.NEUTRAL
        }
        return listOf(
            PluginMetric(label = "战况", value = status, tone = tone),
            PluginMetric(label = "命中", value = "$hits/$TOTAL_SHIP_CELLS"),
        )
    }

    override fun extraFieldValues(state: GameStateEnvelope, mode: GameMode): Map<String, String> {
        val board = decodeBoard(state)
        val ownShips = if (state.localSide == 0) board.p0Ships else board.p1Ships
        val enemyShips = if (state.localSide == 0) board.p1Ships else board.p0Ships
        val ownReady = if (state.localSide == 0) board.p0Ready else board.p1Ready
        val enemyReady = if (state.localSide == 0) board.p1Ready else board.p0Ready
        val ownShotsReceived = if (state.localSide == 0) board.p1Shots else board.p0Shots
        val enemyShotsFired = if (state.localSide == 0) board.p0Shots else board.p1Shots

        val ownHitSet = ownShotsReceived.filter { it.hit }.map { it.row to it.col }.toSet()
        val enemyHitSet = enemyShotsFired.filter { it.hit }.map { it.row to it.col }.toSet()
        val ownSunkIds = ownShips.filter { s -> s.cells().all { it in ownHitSet } }.map { it.id }
        val enemySunkShips = enemyShips.filter { s -> s.cells().all { it in enemyHitSet } }
        val revealedEnemyShips = if (state.finished) enemyShips else enemySunkShips

        fun encodeShipsCompact(ships: List<Ship>): String = ships.joinToString(";") { s ->
            "${s.id},${s.row},${s.col},${if (s.horizontal) "H" else "V"}"
        }

        fun encodeShotsGrid(shots: List<Shot>): String {
            val chars = CharArray(BOARD_SIZE * BOARD_SIZE) { '.' }
            for (s in shots) {
                if (s.row in 0 until BOARD_SIZE && s.col in 0 until BOARD_SIZE) {
                    chars[s.row * BOARD_SIZE + s.col] = if (s.hit) '1' else '0'
                }
            }
            return String(chars)
        }

        return mapOf(
            "bs_meta" to "${board.phase}|${state.localSide}|${mode.name}|${board.turn}|" +
                "${if (ownReady) 1 else 0}|${if (enemyReady) 1 else 0}|${board.outcome}|${board.revision}",
            "bs_event" to board.lastEvent,
            "bs_own_ships" to encodeShipsCompact(ownShips),
            "bs_enemy_ships" to encodeShipsCompact(revealedEnemyShips),
            "bs_own_shots" to encodeShotsGrid(ownShotsReceived),
            "bs_enemy_shots" to encodeShotsGrid(enemyShotsFired),
            "bs_own_sunk" to ownSunkIds.joinToString(","),
            "bs_enemy_sunk" to enemySunkShips.joinToString(",") { it.id },
        )
    }

    override fun summarizeForHistory(state: GameStateEnvelope, viewerId: String): HistoryDraft {
        val board = decodeBoard(state)
        val ownFired = if (state.localSide == 0) board.p0Shots else board.p1Shots
        val hits = ownFired.count { it.hit }
        val accuracy = if (ownFired.isNotEmpty()) (hits * 100 / ownFired.size) else 0
        return HistoryDraft(
            gameId = definition.id,
            mode = state.mode,
            category = definition.category,
            result = state.result ?: HistoryResult.FINISHED,
            score = hits,
            maxTile = accuracy,
            steps = ownFired.size,
            durationSec = (state.elapsedMs / 1000L).toInt(),
            note = "开炮 ${ownFired.size} 发 · 命中 $hits（命中率 $accuracy%）",
            boardSize = BOARD_SIZE,
            statsKey = STATS_KEY,
        )
    }

    override fun statsFor(records: List<HistoryRecord>, statsKey: String): List<PlayFunStat> =
        boardStatsFor(records, definition.id, STATS_KEY)

    fun decodeBoard(state: GameStateEnvelope): Board =
        runCatching { playFunJson.decodeFromString<Board>(state.boardJson) }.getOrElse { Board() }

    companion object {
        const val BOARD_SIZE = 10
        const val PHASE_DEPLOY = "DEPLOY"
        const val PHASE_BATTLE = "BATTLE"
        const val STATS_KEY = "battleship_10x10"
        const val TOTAL_SHIP_CELLS = 17

        val FLEET_SPECS = listOf(
            ShipSpec("carrier", "航母", 5),
            ShipSpec("battleship", "战列舰", 4),
            ShipSpec("cruiser", "巡洋舰", 3),
            ShipSpec("submarine", "潜艇", 3),
            ShipSpec("destroyer", "驱逐舰", 2),
        )
    }
}
