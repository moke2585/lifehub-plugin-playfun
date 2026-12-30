/* 冰火双子迷宫 · 2D 重力平台跳跃物理引擎与 10 关多层古神殿
 * 纯确定性固定步长物理（FIXED_DT = 1/60s），同时支持浏览器 WebView 与 Node.js 第 5 层无头通关回放校验。
 */
(function (root) {
  'use strict';

  const COLS = 16;
  const ROWS = 10;
  const TILE = 48;
  const WORLD_W = COLS * TILE; // 768
  const WORLD_H = ROWS * TILE; // 480

  const FIXED_DT = 1 / 60;
  const GRAVITY = 1480;
  const MAX_FALL = 660;
  const MOVE_SPEED = 215;
  const PUSH_SPEED = 122;
  const JUMP_VEL = -582; // 实测跳高约 111px（2.31 格：稳上 2 格高台，跳不上 3 格高台，踩 40px 木箱稳上 3 格）
  const COYOTE_TIME = 0.11;
  const JUMP_BUFFER = 0.11;

  const PLAYER_W = 24;
  const PLAYER_H = 40;
  const CRATE_SIZE = 40;

  // 10 关经典多层重力古神殿（16x10 格，全部经 60Hz 真实物理通关验证）
  // 符号：#石墙  .空气  f火起点  w水起点  r红宝石  b蓝宝石  F火门  A水门
  //      L熔岩池  W深水池  P绿毒沼  B重力木箱  1金压板  2玉压板  s金拉杆  t玉拉杆  d金闸门  e玉闸门
  const LEVELS = [
    {
      name: '初入神殿',
      hint: '火涉红岩浆取红宝石、水涉蓝深水取蓝宝石，避开毒沼沿金字塔石阶跃上祭坛进门',
      map: [
        '################',
        '#..............#',
        '#......FA......#',
        '#.....####.....#',
        '#..............#',
        '#.###......###.#',
        '#..............#',
        '#...r.####.b...#',
        '#f.LL..PP..WW.w#',
        '################',
      ],
      lifts: [],
    },
    {
      name: '升降石台',
      hint: '火踩楼下金压板降左梯，水乘梯上二楼拨拉杆接火登楼，齐收宝石跃上顶层神殿门',
      map: [
        '################',
        '#..............#',
        '#.....F..A.....#',
        '#....######....#',
        '#...r...b..s...#',
        '#..#########...#',
        '#..............#',
        '#..............#',
        '#w...1.f..WW...#',
        '################',
      ],
      lifts: [
        { id: 'lift1', group: 1, x: 1, y: 5, w: 2, tx: 1, ty: 8.4, speed: 130 },
      ],
    },
    {
      name: '推箱登高',
      hint: '右侧三格高台直接跳不上去！把木箱推到石墙脚下当垫脚石跃上二楼，顺势登顶进门',
      map: [
        '################',
        '#..F.A.........#',
        '#.#####........#',
        '#..............#',
        '#......###.....#',
        '#...........r.b#',
        '#.........######',
        '#.........#....#',
        '#f..w..B..#....#',
        '################',
      ],
      lifts: [],
    },
    {
      name: '毒沼浮桥',
      hint: '宽阔毒沼无法直接飞跃！把两只木箱依次推落毒沼铺成浮桥，借桥跃上高台收宝石进门',
      map: [
        '################',
        '#..............#',
        '#...........FA.#',
        '#..........#####',
        '#......r..b....#',
        '#.....######...#',
        '#..B...........#',
        '#.###.......####',
        '#f.w..B..PPP...#',
        '################',
      ],
      lifts: [],
    },
    {
      name: '双梯交响',
      hint: '火踏岩浆踩金板唤左梯送水上楼，水拨拉杆唤梯接火登楼，收齐双宝石跃上顶层祭坛',
      map: [
        '################',
        '#..............#',
        '#......FA......#',
        '#.....####.....#',
        '#..r.s....t.b..#',
        '#..###....###..#',
        '#..............#',
        '#..............#',
        '#f.LL1....2WW.w#',
        '################',
      ],
      lifts: [
        { id: 'l_left', group: 1, x: 6, y: 5, w: 2, tx: 6, ty: 8.4, speed: 130 },
        { id: 'l_right', group: 2, x: 8, y: 5, w: 2, tx: 8, ty: 8.4, speed: 130 },
      ],
    },
    {
      name: '熔岩递箱',
      hint: '木箱在岩浆台尽头！火涉过熔岩把木箱推下平地给水当垫脚石，双双跃上三格高台登顶',
      map: [
        '################',
        '#..............#',
        '#...........FA.#',
        '#..........#####',
        '#......###.....#',
        '#.....B........#',
        '#.rLLL#...######',
        '#.#####...#....#',
        '#f.w....b.#....#',
        '################',
      ],
      lifts: [],
    },
    {
      name: '闸门迷廊',
      hint: '左右石闸门互相锁死！火上左台拨金拉杆开右闸，水上右台拨玉拉杆开左闸，汇合登顶',
      map: [
        '################',
        '#..............#',
        '#......FA......#',
        '#.....####.....#',
        '#..s.re..db.t..#',
        '#..####..####..#',
        '#..............#',
        '#.##........##.#',
        '#f..LL....WW..w#',
        '################',
      ],
      lifts: [],
    },
    {
      name: '竖井投箱',
      hint: '把二楼木箱推下中央竖井精准压住一楼金压板，降下右侧通天石台作为桥梁双双登顶！',
      map: [
        '################',
        '#..............#',
        '#...FA.........#',
        '#..####........#',
        '#...r..B..b....#',
        '#..#####.##....#',
        '#..............#',
        '#.##........####',
        '#f.w....1#.....#',
        '################',
      ],
      lifts: [
        { id: 'l_well', group: 1, x: 11, y: 1.5, w: 2, tx: 11, ty: 5, speed: 125 },
      ],
    },
    {
      name: '冰火换翼',
      hint: '火焰门在右顶、流泉门在左顶，乘中央往复升降天梯踏上各自元素台优雅换边进门！',
      map: [
        '################',
        '#..............#',
        '#..A........F..#',
        '#.####....####.#',
        '#..............#',
        '#..............#',
        '#.bWW#....#LLr.#',
        '#.####....####.#',
        '#f..LL....WW..w#',
        '################',
      ],
      lifts: [
        { id: 'l_mid', group: 1, x: 6, y: 8.3, w: 4, tx: 6, ty: 3.0, speed: 120 },
      ],
      autoToggleGroup1: true,
    },
    {
      name: '终极圣殿',
      hint: '推木箱填平毒沼、踩压板降梯、互拨拉杆接力登楼，收集红蓝双宝石同登终极神殿！',
      map: [
        '################',
        '#..............#',
        '#......FA......#',
        '#.....####.....#',
        '#..r..t..s..b..#',
        '#..####..####..#',
        '#..............#',
        '#..............#',
        '#f.LL1BPP.2WW.w#',
        '################',
      ],
      lifts: [
        { id: 'l_ult1', group: 1, x: 1, y: 5, w: 2, tx: 1, ty: 8.4, speed: 130 },
        { id: 'l_ult2', group: 2, x: 13, y: 5, w: 2, tx: 13, ty: 8.4, speed: 130 },
      ],
    },
  ];

  function createEmptyInput() {
    return { left: false, right: false, jump: false, jumpPressed: false };
  }

  function createWorld(levelIdx) {
    const idx = ((levelIdx % LEVELS.length) + LEVELS.length) % LEVELS.length;
    const lv = LEVELS[idx];
    const grid = [];
    let fireStart = { x: TILE * 1.5, y: TILE * 8 - PLAYER_H };
    let waterStart = { x: TILE * 2.5, y: TILE * 8 - PLAYER_H };
    const crates = [];
    const gems = [];
    const levers = [];

    for (let y = 0; y < ROWS; y++) {
      const row = [];
      for (let x = 0; x < COLS; x++) {
        const ch = lv.map[y][x];
        if (ch === 'f') {
          fireStart = { x: x * TILE + (TILE - PLAYER_W) / 2, y: (y + 1) * TILE - PLAYER_H };
          row.push('.');
        } else if (ch === 'w') {
          waterStart = { x: x * TILE + (TILE - PLAYER_W) / 2, y: (y + 1) * TILE - PLAYER_H };
          row.push('.');
        } else if (ch === 'B') {
          crates.push({
            x: x * TILE + (TILE - CRATE_SIZE) / 2,
            y: (y + 1) * TILE - CRATE_SIZE,
            w: CRATE_SIZE,
            h: CRATE_SIZE,
            vx: 0,
            vy: 0,
            onGround: false,
          });
          row.push('.');
        } else if (ch === 'r' || ch === 'b') {
          gems.push({ x: x * TILE + TILE / 2, y: y * TILE + TILE / 2, type: ch, got: false });
          row.push('.');
        } else if (ch === 's' || ch === 't') {
          levers.push({
            gx: x,
            gy: y,
            group: ch === 's' ? 1 : 2,
            on: false,
            occupied: false,
            cooldown: 0,
          });
          row.push('.');
        } else {
          row.push(ch);
        }
      }
      grid.push(row);
    }

    const lifts = (lv.lifts || []).map((l) => ({
      id: l.id,
      group: l.group,
      x: l.x * TILE,
      y: l.y * TILE,
      w: l.w * TILE,
      h: 16,
      sx: l.x * TILE,
      sy: l.y * TILE,
      tx: l.tx * TILE,
      ty: l.ty * TILE,
      speed: l.speed || 120,
      dx: 0,
      dy: 0,
    }));

    function makePlayer(start, kind) {
      return {
        kind,
        x: start.x,
        y: start.y,
        w: PLAYER_W,
        h: PLAYER_H,
        vx: 0,
        vy: 0,
        dir: 1,
        onGround: false,
        coyote: 0,
        jumpBuf: 0,
        pushing: false,
        walkPhase: 0,
        squashX: 1,
        squashY: 1,
        wasGround: true,
        standingLift: null,
      };
    }

    return {
      levelIdx: idx,
      level: lv,
      grid,
      fire: makePlayer(fireStart, 'fire'),
      water: makePlayer(waterStart, 'water'),
      crates,
      gems,
      levers,
      lifts,
      group1Active: false,
      group2Active: false,
      time: 0,
      jumps: 0,
      status: 'playing', // 'playing' | 'cleared' | 'failed'
      failReason: '',
      events: [],
    };
  }

  function aabbOverlap(a, b) {
    return a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y;
  }

  function isTileSolid(world, gx, gy) {
    if (gx < 0 || gx >= COLS || gy < 0 || gy >= ROWS) return true;
    const ch = world.grid[gy][gx];
    if (ch === '#') return true;
    if (ch === '=') return false; // 浮木桥在底半格作为可踩薄桥，在下面单独给碰撞盒
    if (ch === 'd' && !world.group1Active) return true;
    if (ch === 'e' && !world.group2Active) return true;
    return false;
  }

  function getSolidRects(world, excludeCrateIdx) {
    const rects = [];
    for (let y = 0; y < ROWS; y++) {
      for (let x = 0; x < COLS; x++) {
        if (isTileSolid(world, x, y)) {
          rects.push({ x: x * TILE, y: y * TILE, w: TILE, h: TILE, kind: 'tile' });
        }
        // 浮木桥 '=' 与池底地面齐平，不再抬高阻挡后续木箱或绊脚
      }
    }
    for (const l of world.lifts) {
      rects.push({ x: l.x, y: l.y, w: l.w, h: l.h, kind: 'lift', lift: l });
    }
    for (let i = 0; i < world.crates.length; i++) {
      if (i === excludeCrateIdx) continue;
      const c = world.crates[i];
      rects.push({ x: c.x, y: c.y, w: c.w, h: c.h, kind: 'crate', crateIdx: i });
    }
    return rects;
  }

  function updatePlatesAndGroups(world, dt) {
    let p1 = false;
    let p2 = false;
    const actors = [world.fire, world.water, ...world.crates];

    for (let y = 0; y < ROWS; y++) {
      for (let x = 0; x < COLS; x++) {
        const ch = world.grid[y][x];
        if (ch !== '1' && ch !== '2') continue;
        const zone = { x: x * TILE + 6, y: (y + 1) * TILE - 14, w: TILE - 12, h: 14 };
        for (const a of actors) {
          if (aabbOverlap(a, zone)) {
            if (ch === '1') p1 = true;
            else p2 = true;
          }
        }
      }
    }

    // 拉杆触碰切换（严格边缘触发：离开拉杆后再进入才切换，避免站着不动反复抽搐）
    for (const lv of world.levers) {
      lv.cooldown = Math.max(0, lv.cooldown - dt);
      const zone = { x: lv.gx * TILE + 8, y: lv.gy * TILE + 8, w: TILE - 16, h: TILE - 8 };
      const touching = aabbOverlap(world.fire, zone) || aabbOverlap(world.water, zone);
      if (touching && !lv.occupied && lv.cooldown <= 0) {
        lv.on = !lv.on;
        lv.occupied = true;
        lv.cooldown = 0.28;
        world.events.push({ type: 'lever', group: lv.group, on: lv.on });
      } else if (!touching) {
        lv.occupied = false;
      }
      if (lv.on) {
        if (lv.group === 1) p1 = true;
        else p2 = true;
      }
    }

    if (world.level.autoToggleGroup1) {
      // 周期自动往复石台（如第 9 关中层天梯）
      p1 = Math.sin(world.time * 1.15) > 0;
    }

    world.group1Active = p1;
    world.group2Active = p2;
  }

  function updateLifts(world, dt) {
    for (const l of world.lifts) {
      const active = l.group === 1 ? world.group1Active : world.group2Active;
      const gx = active ? l.tx : l.sx;
      const gy = active ? l.ty : l.sy;
      const ox = l.x;
      const oy = l.y;
      const ddx = gx - l.x;
      const ddy = gy - l.y;
      const dist = Math.hypot(ddx, ddy);
      const step = l.speed * dt;
      if (dist <= step || dist < 0.5) {
        l.x = gx;
        l.y = gy;
      } else {
        l.x += (ddx / dist) * step;
        l.y += (ddy / dist) * step;
      }
      l.dx = l.x - ox;
      l.dy = l.y - oy;
    }
  }

  function moveEntityWithCollisions(world, ent, dt, excludeCrateIdx, allowPushCrate) {
    // 若脚下踩在移动升降台上，先跟随石台移动
    if (ent.standingLift) {
      ent.x += ent.standingLift.dx;
      ent.y += ent.standingLift.dy;
    }

    const solids = getSolidRects(world, excludeCrateIdx);

    // 水平移动
    ent.x += ent.vx * dt;
    ent.pushing = false;
    for (const s of solids) {
      if (!aabbOverlap(ent, s)) continue;
      if (allowPushCrate && s.kind === 'crate') {
        const crate = world.crates[s.crateIdx];
        const pushDir = ent.vx > 0 ? 1 : -1;
        const oldCx = crate.x;
        crate.x += pushDir * PUSH_SPEED * dt;
        const crateSolids = getSolidRects(world, s.crateIdx);
        for (const cs of crateSolids) {
          if (aabbOverlap(crate, cs)) {
            if (pushDir > 0) crate.x = cs.x - crate.w;
            else crate.x = cs.x + cs.w;
          }
        }
        // 同时不允许把箱子推穿另一个玩家
        const otherP = ent.kind === 'fire' ? world.water : world.fire;
        if (aabbOverlap(crate, otherP)) {
          crate.x = oldCx;
        }
        ent.pushing = Math.abs(crate.x - oldCx) > 0.05;
        if (ent.vx > 0) ent.x = crate.x - ent.w;
        else if (ent.vx < 0) ent.x = crate.x + crate.w;
      } else {
        if (ent.vx > 0) ent.x = s.x - ent.w;
        else if (ent.vx < 0) ent.x = s.x + s.w;
        ent.vx = 0;
      }
    }

    // 纵向移动
    ent.y += ent.vy * dt;
    ent.onGround = false;
    ent.standingLift = null;
    const solidsY = getSolidRects(world, excludeCrateIdx);
    for (const s of solidsY) {
      if (!aabbOverlap(ent, s)) continue;
      if (ent.vy >= 0) {
        ent.y = s.y - ent.h;
        ent.vy = 0;
        ent.onGround = true;
        if (s.kind === 'lift') ent.standingLift = s.lift;
      } else if (ent.vy < 0) {
        ent.y = s.y + s.h;
        ent.vy = 0;
      }
    }
  }

  function updateCrates(world, dt) {
    for (let i = world.crates.length - 1; i >= 0; i--) {
      const c = world.crates[i];
      c.vy = Math.min(MAX_FALL, c.vy + GRAVITY * dt);
      c.vx = 0;
      moveEntityWithCollisions(world, c, dt, i, false);

      // 检测是否掉入毒沼 P -> 化为浮木桥 =
      const cx = Math.floor((c.x + c.w / 2) / TILE);
      const cy = Math.floor((c.y + c.h - 4) / TILE);
      if (cy >= 0 && cy < ROWS && cx >= 0 && cx < COLS && world.grid[cy][cx] === 'P') {
        world.grid[cy][cx] = '=';
        world.crates.splice(i, 1);
        world.events.push({ type: 'bridge', gx: cx, gy: cy });
      }
    }
  }

  function updatePlayer(world, p, input, dt) {
    p.wasGround = p.onGround;
    let targetVx = 0;
    if (input.left && !input.right) { targetVx = -MOVE_SPEED; p.dir = -1; }
    else if (input.right && !input.left) { targetVx = MOVE_SPEED; p.dir = 1; }

    const accel = p.onGround ? 18 : 11;
    p.vx += (targetVx - p.vx) * Math.min(1, accel * dt);
    if (Math.abs(p.vx) < 2 && targetVx === 0) p.vx = 0;

    if (p.onGround) p.coyote = COYOTE_TIME;
    else p.coyote = Math.max(0, p.coyote - dt);

    if (input.jumpPressed) p.jumpBuf = JUMP_BUFFER;
    else p.jumpBuf = Math.max(0, p.jumpBuf - dt);

    if (p.jumpBuf > 0 && p.coyote > 0) {
      p.vy = JUMP_VEL;
      p.onGround = false;
      p.coyote = 0;
      p.jumpBuf = 0;
      p.squashX = 0.84;
      p.squashY = 1.18;
      world.jumps++;
      world.events.push({ type: 'jump', who: p.kind });
    }

    // 《森林冰火人》经典触屏手感：轻点跳跃即可跳出饱满完整的 2.28 格高度，无需长按蓄力
    // （仍保持平地跳不上 3 格高台、踩木箱稳上 3 格的解谜约束）

    p.vy = Math.min(MAX_FALL, p.vy + GRAVITY * dt);
    moveEntityWithCollisions(world, p, dt, -1, true);

    // 落地压扁弹性
    if (!p.wasGround && p.onGround) {
      p.squashX = 1.18;
      p.squashY = 0.84;
    }
    p.squashX += (1 - p.squashX) * Math.min(1, 14 * dt);
    p.squashY += (1 - p.squashY) * Math.min(1, 14 * dt);

    if (p.onGround && Math.abs(p.vx) > 15) {
      p.walkPhase += Math.abs(p.vx) * dt * 0.085;
    } else if (!p.onGround) {
      p.walkPhase += dt * 4;
    }
  }

  function checkHazardsGemsAndWin(world) {
    const players = [world.fire, world.water];

    // 1. 收集宝石
    for (const g of world.gems) {
      if (g.got) continue;
      const gBox = { x: g.x - 12, y: g.y - 12, w: 24, h: 24 };
      if (g.type === 'r' && aabbOverlap(world.fire, gBox)) {
        g.got = true;
        world.events.push({ type: 'gem', who: 'fire' });
      } else if (g.type === 'b' && aabbOverlap(world.water, gBox)) {
        g.got = true;
        world.events.push({ type: 'gem', who: 'water' });
      }
    }

    // 2. 元素池危险判定（脚底触及凹槽下半部）
    for (const p of players) {
      const footBox = { x: p.x + 4, y: p.y + p.h - 10, w: p.w - 8, h: 10 };
      const gx0 = Math.max(0, Math.floor(footBox.x / TILE));
      const gx1 = Math.min(COLS - 1, Math.floor((footBox.x + footBox.w) / TILE));
      const gy0 = Math.max(0, Math.floor(footBox.y / TILE));
      const gy1 = Math.min(ROWS - 1, Math.floor((footBox.y + footBox.h) / TILE));
      for (let gy = gy0; gy <= gy1; gy++) {
        for (let gx = gx0; gx <= gx1; gx++) {
          const ch = world.grid[gy][gx];
          if (ch !== 'L' && ch !== 'W' && ch !== 'P') continue;
          const poolBox = { x: gx * TILE + 5, y: (gy + 1) * TILE - 14, w: TILE - 10, h: 14 };
          if (!aabbOverlap(footBox, poolBox)) continue;
          if (ch === 'P' || (p.kind === 'fire' && ch === 'W') || (p.kind === 'water' && ch === 'L')) {
            world.status = 'failed';
            world.failReason = ch === 'P' ? '误入毒沼' : (p.kind === 'fire' ? '火少年落入深水' : '水少女触碰熔岩');
            world.events.push({ type: 'fail', reason: world.failReason });
            return;
          }
        }
      }
    }

    // 3. 通关判定：全宝石收齐且火站 F、水站 A
    const allGems = world.gems.every((g) => g.got);
    if (!allGems) return;
    let fireInDoor = false;
    let waterInDoor = false;
    for (let y = 0; y < ROWS; y++) {
      for (let x = 0; x < COLS; x++) {
        const ch = world.grid[y][x];
        if (ch === 'F') {
          const dBox = { x: x * TILE + 8, y: y * TILE + 6, w: TILE - 16, h: TILE - 6 };
          if (aabbOverlap(world.fire, dBox)) fireInDoor = true;
        } else if (ch === 'A') {
          const dBox = { x: x * TILE + 8, y: y * TILE + 6, w: TILE - 16, h: TILE - 6 };
          if (aabbOverlap(world.water, dBox)) waterInDoor = true;
        }
      }
    }
    if (fireInDoor && waterInDoor) {
      world.status = 'cleared';
      world.events.push({ type: 'win' });
    }
  }

  function stepWorld(world, fireInput, waterInput, dt) {
    if (world.status !== 'playing') return world;
    const stepDt = dt || FIXED_DT;
    world.events.length = 0;
    world.time += stepDt;

    updatePlatesAndGroups(world, stepDt);
    updateLifts(world, stepDt);
    updateCrates(world, stepDt);
    updatePlayer(world, world.fire, fireInput || createEmptyInput(), stepDt);
    updatePlayer(world, world.water, waterInput || createEmptyInput(), stepDt);
    checkHazardsGemsAndWin(world);
    return world;
  }

  const api = {
    COLS,
    ROWS,
    TILE,
    WORLD_W,
    WORLD_H,
    FIXED_DT,
    LEVELS,
    createEmptyInput,
    createWorld,
    stepWorld,
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  } else {
    root.CoopEngine = api;
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
