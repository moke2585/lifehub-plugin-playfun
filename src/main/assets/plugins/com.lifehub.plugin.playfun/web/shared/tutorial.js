/* PlayFun 统一新手指引引擎：聚光灯控件分步引导 + 首回合轻提示 + 随时「?」回看 */
(function () {
  'use strict';
  if (window.PlayFunTutorial) return;

  var scriptEl = document.currentScript ||
    document.querySelector('script[data-game]') ||
    document.querySelector('script[src*="tutorial.js"]');
  var gameId = (scriptEl && scriptEl.getAttribute('data-game')) || '';
  if (!gameId) {
    var m = location.pathname.match(/\/web\/([^/]+)\//);
    if (m) gameId = m[1];
  }

  var registry = window.PLAYFUN_TUTORIALS || {};
  var cfg = registry[gameId];
  if (!cfg || !Array.isArray(cfg.steps) || cfg.steps.length === 0) return;

  var SEEN_KEY = 'playfun_tut_seen_v1_' + gameId;
  var HINT_KEY = 'playfun_hint_done_v1_' + gameId;

  function safeGet(k) {
    try { return window.localStorage.getItem(k); } catch (_) { return null; }
  }
  function safeSet(k, v) {
    try { window.localStorage.setItem(k, v); } catch (_) {}
  }

  // 精绘单色矢量小图标（零 Emoji，实体手账风格）
  var ICONS = {
    goal: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1.5" fill="currentColor"/></svg>',
    tap: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 11V5a2 2 0 1 1 4 0v4"/><path d="M13 9a2 2 0 0 1 4 0v2"/><path d="M17 11a2 2 0 0 1 3 1.7V15a6 6 0 0 1-6 6h-2a6 6 0 0 1-5-2.7L4.8 15a1.8 1.8 0 0 1 2.7-2.3L9 14v-3z"/></svg>',
    rule: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v16H6.5A2.5 2.5 0 0 0 4 21.5z"/><path d="M4 5.5v16"/><path d="M9 8h7M9 12h6"/></svg>',
    win: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 4h12v4a6 6 0 0 1-12 0V4z"/><path d="M6 6H3v2a3 3 0 0 0 3 3"/><path d="M18 6h3v2a3 3 0 0 1-3 3"/><path d="M12 14v5M8 21h8"/></svg>',
    tip: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 18h6M10 21h4"/><path d="M12 3a6 6 0 0 0-3.5 10.9c.7.5 1 1.2 1 2.1h5c0-.9.3-1.6 1-2.1A6 6 0 0 0 12 3z"/></svg>'
  };

  // 注入作用域样式（高对比度羊皮纸 + 胡桃木 + 暖黄铜，严守 design.md，零 backdrop-filter / 霓虹）
  var style = document.createElement('style');
  style.id = 'pfTutStyle';
  style.textContent = [
    '#pfTutFab{position:fixed;right:0;top:' + (cfg.fabTop || '64px') + ';z-index:9940;width:36px;height:36px;border-radius:18px 0 0 18px;border:1.5px solid #d4a853;border-right:none;background:#382214;color:#fff8eb;font-family:-apple-system,BlinkMacSystemFont,"Noto Sans SC",sans-serif;font-size:15px;font-weight:900;line-height:1;display:flex;align-items:center;justify-content:center;cursor:pointer;box-shadow:-2px 3px 10px rgba(0,0,0,.38);padding:0 0 0 4px;-webkit-tap-highlight-color:transparent;transition:transform .14s ease,background .15s ease;}',
    '#pfTutFab:active{transform:scale(.94);background:#52321d;}',
    '#pfTutRoot{position:fixed;inset:0;z-index:9980;display:none;font-family:-apple-system,BlinkMacSystemFont,"Noto Sans SC","PingFang SC",sans-serif;}',
    '#pfTutRoot.open{display:block;}',
    '#pfTutSvg{position:fixed;inset:0;width:100%;height:100%;pointer-events:auto;}',
    '#pfTutCard{position:fixed;width:min(344px,calc(100vw - 24px));background:#f7efe0;color:#24170d;border:2px solid #b58938;border-radius:16px;padding:14px 15px 13px;box-shadow:0 16px 38px rgba(0,0,0,.55);z-index:9985;display:flex;flex-direction:column;gap:9px;}',
    '.pf-tut-head{display:flex;align-items:center;justify-content:space-between;gap:8px;}',
    '.pf-tut-badge{display:inline-flex;align-items:center;gap:6px;background:#3a2314;color:#fff6e5;font-size:11.5px;font-weight:800;line-height:1.35;padding:3px 10px;border-radius:999px;border:1px solid #d4a853;}',
    '.pf-tut-step{font-size:11.5px;font-weight:800;color:#5a412a;line-height:1.4;padding:2px 4px;}',
    '.pf-tut-title{font-size:16px;font-weight:900;color:#23160c;line-height:1.35;display:flex;align-items:center;gap:7px;}',
    '.pf-tut-icon{width:28px;height:28px;border-radius:8px;background:#eadbc2;color:#5c3818;border:1px solid rgba(133,94,48,.38);display:inline-flex;align-items:center;justify-content:center;flex-shrink:0;}',
    '.pf-tut-body{font-size:13px;font-weight:600;color:#382617;line-height:1.58;margin:0;}',
    '.pf-tut-tip{font-size:12px;font-weight:700;color:#4a2f15;background:#ece0ca;border:1px solid rgba(133,94,48,.34);border-radius:10px;padding:7px 10px;line-height:1.48;}',
    '.pf-tut-dots{display:flex;align-items:center;justify-content:center;gap:6px;padding:2px 0;}',
    '.pf-tut-dot{width:7px;height:7px;border-radius:50%;background:#cab89c;transition:width .16s ease,background .16s ease;}',
    '.pf-tut-dot.on{width:18px;border-radius:999px;background:#7d261b;}',
    '.pf-tut-foot{display:flex;align-items:center;justify-content:space-between;gap:7px;margin-top:2px;}',
    '.pf-tut-btn{appearance:none;border:1.5px solid rgba(105,71,35,.42);background:#fff9ef;color:#24170d;font-size:12.5px;font-weight:800;line-height:1.35;padding:7px 12px;min-height:36px;border-radius:10px;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;}',
    '.pf-tut-btn:active{transform:scale(.96);}',
    '.pf-tut-btn.skip{background:#ece0ca;color:#3d2b1a;border-color:rgba(105,71,35,.32);}',
    '.pf-tut-btn.primary{background:linear-gradient(180deg,#9b2c22,#761d15);color:#fff8ef;border-color:#5c140d;flex:1;}',
    '.pf-tut-btn:disabled{background:#e5d8c2;color:#3d2e1f;opacity:1;cursor:default;}',
    /* 首回合实时轻提示条 */
    '#pfHintBar{position:fixed;left:50%;top:max(58px,calc(env(safe-area-inset-top) + 52px));transform:translateX(-50%);width:min(440px,calc(100vw - 24px));z-index:9950;display:none;align-items:center;gap:8px;background:#f7efe0;color:#24170d;border:1.5px solid #b58938;border-radius:13px;padding:7px 10px;box-shadow:0 8px 22px rgba(0,0,0,.42);font-family:-apple-system,BlinkMacSystemFont,"Noto Sans SC",sans-serif;}',
    '#pfHintBar.show{display:flex;}',
    '.pf-hint-tag{background:#7d261b;color:#fff8ef;font-size:11px;font-weight:800;line-height:1.35;padding:3px 8px;border-radius:999px;flex-shrink:0;white-space:nowrap;}',
    '.pf-hint-txt{font-size:12px;font-weight:700;color:#24170d;line-height:1.45;flex:1;min-width:0;}',
    '.pf-hint-close{appearance:none;border:1px solid rgba(105,71,35,.38);background:#ece0ca;color:#24170d;font-size:12px;font-weight:900;line-height:1;width:28px;height:28px;border-radius:8px;cursor:pointer;flex-shrink:0;display:inline-flex;align-items:center;justify-content:center;}'
  ].join('');
  document.head.appendChild(style);

  // 浮动「?」回看书签钮
  var fab = document.createElement('button');
  fab.id = 'pfTutFab';
  fab.type = 'button';
  fab.setAttribute('aria-label', '新手指引');
  fab.setAttribute('title', '玩法指引');
  fab.textContent = '?';
  document.body.appendChild(fab);

  // 聚光灯遮罩与卡片
  var root = document.createElement('div');
  root.id = 'pfTutRoot';
  root.setAttribute('role', 'dialog');
  root.setAttribute('aria-modal', 'true');
  root.innerHTML =
    '<svg id="pfTutSvg" xmlns="http://www.w3.org/2000/svg">' +
      '<defs><mask id="pfTutMask">' +
        '<rect x="0" y="0" width="100%" height="100%" fill="#ffffff"/>' +
        '<rect id="pfTutCut" x="0" y="0" width="0" height="0" rx="12" ry="12" fill="#000000"/>' +
      '</mask></defs>' +
      '<rect x="0" y="0" width="100%" height="100%" fill="rgba(16,10,6,0.72)" mask="url(#pfTutMask)"/>' +
      '<rect id="pfTutRing" x="0" y="0" width="0" height="0" rx="12" ry="12" fill="none" stroke="#e0b254" stroke-width="2.5" style="display:none"/>' +
    '</svg>' +
    '<div id="pfTutCard">' +
      '<div class="pf-tut-head">' +
        '<span class="pf-tut-badge" id="pfTutGame"></span>' +
        '<span class="pf-tut-step" id="pfTutStep"></span>' +
      '</div>' +
      '<div class="pf-tut-title">' +
        '<span class="pf-tut-icon" id="pfTutIcon"></span>' +
        '<span id="pfTutTitle"></span>' +
      '</div>' +
      '<p class="pf-tut-body" id="pfTutBody"></p>' +
      '<div class="pf-tut-tip" id="pfTutTip" style="display:none"></div>' +
      '<div class="pf-tut-dots" id="pfTutDots"></div>' +
      '<div class="pf-tut-foot">' +
        '<button type="button" class="pf-tut-btn skip" id="pfTutSkip">跳过</button>' +
        '<button type="button" class="pf-tut-btn" id="pfTutPrev">上一步</button>' +
        '<button type="button" class="pf-tut-btn primary" id="pfTutNext">下一步</button>' +
      '</div>' +
    '</div>';
  document.body.appendChild(root);

  // 首回合轻提示条
  var hintBar = document.createElement('div');
  hintBar.id = 'pfHintBar';
  hintBar.innerHTML =
    '<span class="pf-hint-tag" id="pfHintTag">首步指引</span>' +
    '<span class="pf-hint-txt" id="pfHintTxt"></span>' +
    '<button type="button" class="pf-hint-close" id="pfHintClose" aria-label="关闭提示">×</button>';
  document.body.appendChild(hintBar);

  var cutRect = document.getElementById('pfTutCut');
  var ringRect = document.getElementById('pfTutRing');
  var cardEl = document.getElementById('pfTutCard');
  var gameBadge = document.getElementById('pfTutGame');
  var stepBadge = document.getElementById('pfTutStep');
  var iconEl = document.getElementById('pfTutIcon');
  var titleEl = document.getElementById('pfTutTitle');
  var bodyEl = document.getElementById('pfTutBody');
  var tipEl = document.getElementById('pfTutTip');
  var dotsEl = document.getElementById('pfTutDots');
  var btnSkip = document.getElementById('pfTutSkip');
  var btnPrev = document.getElementById('pfTutPrev');
  var btnNext = document.getElementById('pfTutNext');
  var hintTag = document.getElementById('pfHintTag');
  var hintTxt = document.getElementById('pfHintTxt');
  var hintClose = document.getElementById('pfHintClose');

  var currentIdx = 0;
  var isOpen = false;
  var hintIdx = 0;
  var hintActive = false;
  var actionHooked = false;

  function findVisibleTarget(selectorSpec) {
    if (!selectorSpec) return null;
    var list = Array.isArray(selectorSpec) ? selectorSpec : String(selectorSpec).split(',');
    var vw = window.innerWidth;
    var vh = window.innerHeight;
    for (var i = 0; i < list.length; i++) {
      var sel = list[i].trim();
      if (!sel) continue;
      var el = null;
      try { el = document.querySelector(sel); } catch (_) { el = null; }
      if (!el) continue;
      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || Number(cs.opacity) === 0) continue;
      var r = el.getBoundingClientRect();
      if (r.width >= 10 && r.height >= 10 && r.right > 0 && r.bottom > 0 && r.left < vw && r.top < vh) {
        return { el: el, rect: r };
      }
    }
    return null;
  }

  function layoutSpotlight() {
    if (!isOpen) return;
    var step = cfg.steps[currentIdx];
    var vw = window.innerWidth;
    var vh = window.innerHeight;
    var hit = findVisibleTarget(step.selector);

    if (hit) {
      var pad = 6;
      var x = Math.max(4, hit.rect.left - pad);
      var y = Math.max(4, hit.rect.top - pad);
      var w = Math.min(vw - x - 4, hit.rect.width + pad * 2);
      var h = Math.min(vh - y - 4, hit.rect.height + pad * 2);
      cutRect.setAttribute('x', x);
      cutRect.setAttribute('y', y);
      cutRect.setAttribute('width', w);
      cutRect.setAttribute('height', h);
      ringRect.setAttribute('x', x);
      ringRect.setAttribute('y', y);
      ringRect.setAttribute('width', w);
      ringRect.setAttribute('height', h);
      ringRect.style.display = 'block';

      // 先让卡片可测量高度
      var cardW = Math.min(344, vw - 24);
      var cardH = cardEl.offsetHeight || 220;
      var left = Math.max(12, Math.min(vw - cardW - 12, x + w / 2 - cardW / 2));
      var spaceBelow = vh - (y + h);
      var spaceAbove = y;
      var top;
      if (spaceBelow >= cardH + 16) {
        top = y + h + 12;
      } else if (spaceAbove >= cardH + 16) {
        top = y - cardH - 12;
      } else {
        // 目标占满大半屏幕（例如大棋盘）：贴底部留出主视野
        top = vh - cardH - 16;
      }
      top = Math.max(12, Math.min(vh - cardH - 12, top));
      cardEl.style.left = Math.round(left) + 'px';
      cardEl.style.top = Math.round(top) + 'px';
    } else {
      cutRect.setAttribute('width', 0);
      cutRect.setAttribute('height', 0);
      ringRect.style.display = 'none';
      var cw = Math.min(344, vw - 24);
      var ch = cardEl.offsetHeight || 220;
      cardEl.style.left = Math.round((vw - cw) / 2) + 'px';
      cardEl.style.top = Math.round(Math.max(12, Math.min(vh - ch - 12, (vh - ch) / 2))) + 'px';
    }
  }

  function renderStep() {
    var step = cfg.steps[currentIdx];
    var total = cfg.steps.length;
    gameBadge.textContent = cfg.name + ' · 新手指引';
    stepBadge.textContent = '步骤 ' + (currentIdx + 1) + ' / ' + total;
    iconEl.innerHTML = ICONS[step.icon] || ICONS.rule;
    titleEl.textContent = step.title;
    bodyEl.textContent = step.body;
    if (step.tip) {
      tipEl.textContent = step.tip;
      tipEl.style.display = 'block';
    } else {
      tipEl.style.display = 'none';
    }

    dotsEl.innerHTML = '';
    for (var i = 0; i < total; i++) {
      var d = document.createElement('span');
      d.className = 'pf-tut-dot' + (i === currentIdx ? ' on' : '');
      dotsEl.appendChild(d);
    }

    btnPrev.disabled = currentIdx === 0;
    btnNext.textContent = currentIdx === total - 1 ? '开始游玩' : '下一步';

    layoutSpotlight();
    // 再延迟一帧校正卡片高度变化后的定位
    requestAnimationFrame(layoutSpotlight);
  }

  function open(startAt) {
    currentIdx = Math.max(0, Math.min(cfg.steps.length - 1, Number(startAt) || 0));
    isOpen = true;
    hintBar.classList.remove('show');
    root.classList.add('open');
    renderStep();
  }

  function close(triggerFirstTurn) {
    isOpen = false;
    root.classList.remove('open');
    safeSet(SEEN_KEY, '1');
    if (triggerFirstTurn && Array.isArray(cfg.firstTurn) && cfg.firstTurn.length > 0 && !safeGet(HINT_KEY)) {
      startFirstTurnHint(0);
    }
  }

  function startFirstTurnHint(idx) {
    if (!Array.isArray(cfg.firstTurn) || idx >= cfg.firstTurn.length) {
      finishFirstTurnHint();
      return;
    }
    hintIdx = idx;
    hintActive = true;
    hintTag.textContent = cfg.firstTurn.length > 1
      ? ('首步指引 ' + (idx + 1) + '/' + cfg.firstTurn.length)
      : '首步指引';
    hintTxt.textContent = cfg.firstTurn[idx];
    hintBar.classList.add('show');
    hookFirstTurnProgress();
  }

  function finishFirstTurnHint() {
    hintActive = false;
    hintBar.classList.remove('show');
    safeSet(HINT_KEY, '1');
  }

  function advanceFirstTurnHint() {
    if (!hintActive) return;
    if (hintIdx + 1 < cfg.firstTurn.length) {
      startFirstTurnHint(hintIdx + 1);
    } else {
      finishFirstTurnHint();
    }
  }

  function hookFirstTurnProgress() {
    if (actionHooked) return;
    actionHooked = true;
    // 1. 监听真实宿主动作（走子/翻牌/掷骰/射击等）
    if (window.LifeHub && typeof window.LifeHub.callAction === 'function') {
      var orig = window.LifeHub.callAction.bind(window.LifeHub);
      window.LifeHub.callAction = function (actionId, params) {
        if (hintActive && actionId && String(actionId).indexOf('restart') === -1 && String(actionId).indexOf('undo') === -1) {
          setTimeout(advanceFirstTurnHint, 260);
        }
        return orig(actionId, params);
      };
    }
    // 2. 纯前端实时街机/无宿主预览：监听核心舞台区域点击
    document.addEventListener('pointerdown', function (e) {
      if (!hintActive) return;
      if (e.target && (hintBar.contains(e.target) || fab.contains(e.target) || root.contains(e.target))) return;
      if (e.target && e.target.closest && e.target.closest('canvas, svg, button, [role="grid"]')) {
        setTimeout(advanceFirstTurnHint, 650);
      }
    }, true);
  }

  // 事件绑定
  fab.addEventListener('click', function () {
    open(0);
  });
  btnSkip.addEventListener('click', function () {
    close(true);
  });
  btnPrev.addEventListener('click', function () {
    if (currentIdx > 0) {
      currentIdx--;
      renderStep();
    }
  });
  btnNext.addEventListener('click', function () {
    if (currentIdx < cfg.steps.length - 1) {
      currentIdx++;
      renderStep();
    } else {
      close(true);
    }
  });
  document.getElementById('pfTutSvg').addEventListener('click', function () {
    // 点击遮罩空白处推进下一步，最后一步关闭
    if (currentIdx < cfg.steps.length - 1) {
      currentIdx++;
      renderStep();
    } else {
      close(true);
    }
  });
  hintClose.addEventListener('click', finishFirstTurnHint);

  window.addEventListener('resize', layoutSpotlight);
  window.addEventListener('orientationchange', function () {
    setTimeout(layoutSpotlight, 120);
  });

  // 暴露 API（供调试与全量自动化巡检使用）
  window.PlayFunTutorial = {
    gameId: gameId,
    open: open,
    close: function () { close(false); },
    stepCount: function () { return cfg.steps.length; },
    currentStep: function () { return currentIdx; },
    goTo: function (idx) {
      currentIdx = Math.max(0, Math.min(cfg.steps.length - 1, Number(idx) || 0));
      if (!isOpen) { isOpen = true; root.classList.add('open'); }
      renderStep();
      var hit = findVisibleTarget(cfg.steps[currentIdx].selector);
      return {
        index: currentIdx,
        hasSelector: !!cfg.steps[currentIdx].selector,
        matched: !!hit
      };
    },
    showFirstTurnHint: function () {
      if (Array.isArray(cfg.firstTurn) && cfg.firstTurn.length > 0) startFirstTurnHint(0);
    },
    reset: function () {
      try {
        window.localStorage.removeItem(SEEN_KEY);
        window.localStorage.removeItem(HINT_KEY);
      } catch (_) {}
    }
  };

  // 自动首次弹出（自动化巡检环境 navigator.webdriver 或 ?notut=1 不自动遮挡）
  var isAutomated = !!(navigator.webdriver || /[?&]notut=1/.test(location.search));
  if (!isAutomated && !safeGet(SEEN_KEY)) {
    setTimeout(function () {
      if (!isOpen) open(0);
    }, 450);
  }
})();
