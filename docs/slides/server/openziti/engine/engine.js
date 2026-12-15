/* deck engine. Plain script, no modules, so it runs from file:// on a stage laptop with no network.

   Keys:  Right / Space / PageDown / n   next step        Left / PageUp / Backspace / p   previous step
          Home / End   first / last      digits + Enter   jump to slide       o / Esc   overview grid
          s   presenter window (live slide preview, notes, clock, budget; its keys, clicks and wheel drive the deck)
          t   restart clock    b / .   black screen    w   second deck window that steps with this one
          f   fullscreen                 c   hide the progress bar and counter
          v   notes panel in this page (works where the presenter popup cannot, such as a sandboxed host)
   Mouse: click or wheel down   next step                 wheel up   previous step
   URL:   #12 or #12.3 opens slide 12 at step 3.  ?static drops motion (screenshots).  ?print stacks every slide
          at its last step for Ctrl+P to PDF.  ?bare shows only the diagram, for exporting it as an image.
          ?thumb is the presenter window's preview: chrome hidden, no history guard.
          ?mobile (or <html data-mobile>) is a scrolling phone preview: each slide at its last step, notes below.

   Slides are <section> children of .deck. Notes go in <aside class="notes">. A slide's planned clock time goes in
   data-time="m:ss" and its module in data-module. Elements with class "frag" appear one step at a time, or at
   data-at="k". A <div class="dgm" data-dgm="name"> mounts a diagram from Deck.diagram(); the slide's step count is
   the larger of its fragments and its diagrams' steps, and each step calls the diagram's go(step). */

(function () {
  'use strict';

  const qs = new URLSearchParams(location.search);
  const BARE = qs.has('bare');  // diagram only: no title, text, or chrome. For exporting diagram images.
  const MOBILE = qs.has('mobile') || document.documentElement.dataset.mobile != null;  // scrolling phone preview
  const STATIC = qs.has('static') || qs.has('print') || BARE || MOBILE;
  const PRINT = qs.has('print') || MOBILE;
  const THUMB = qs.has('thumb');  // the presenter window's live preview of the current slide: no chrome, no input
  const registry = {};

  const Deck = {
    static: STATIC,
    diagram(name, def) { registry[name] = def; },
    svg(tag, attrs, parent) {
      const el = document.createElementNS('http://www.w3.org/2000/svg', tag);
      for (const k in attrs || {}) {
        if (k === 'text') el.textContent = attrs[k];
        else el.setAttribute(k, attrs[k]);
      }
      if (parent) parent.appendChild(el);
      return el;
    },
  };
  window.Deck = Deck;

  function parseClock(s) {
    if (!s) return null;
    const [m, sec] = s.split(':').map(Number);
    return m * 60 + (sec || 0);
  }
  function fmt(sec) {
    const sign = sec < 0 ? '-' : '';
    sec = Math.abs(Math.round(sec));
    return sign + Math.floor(sec / 60) + ':' + String(sec % 60).padStart(2, '0');
  }

  function wordify(h) {
    // split a punch heading into words that animate in, keeping inline elements whole
    const out = [];
    let i = 0;
    h.childNodes.forEach((n) => {
      if (n.nodeType === 3) {
        n.textContent.split(/(\s+)/).forEach((part) => {
          if (!part) return;
          if (/^\s+$/.test(part)) { out.push(document.createTextNode(part)); return; }
          const w = document.createElement('span');
          w.className = 'w'; w.textContent = part; w.style.animationDelay = (0.08 * i++) + 's';
          out.push(w);
        });
      } else if (n.nodeName === 'BR') {
        out.push(n.cloneNode());
      } else {
        const w = document.createElement('span');
        w.className = 'w'; w.style.animationDelay = (0.08 * i++) + 's';
        w.appendChild(n.cloneNode(true));
        out.push(w);
      }
    });
    h.textContent = '';
    out.forEach((n) => h.appendChild(n));
  }

  function boot() {
    const deckEl = document.querySelector('.deck');
    const stage = document.getElementById('stage');
    const slides = Array.from(deckEl.children).filter((n) => n.tagName === 'SECTION');
    if (STATIC) document.body.classList.add('static');
    if (BARE) document.body.classList.add('bare', 'chromeless');
    if (THUMB) document.body.classList.add('chromeless');

    // chrome
    const progress = document.createElement('div'); progress.id = 'progress';
    slides.forEach(() => progress.appendChild(document.createElement('i')));
    const counter = document.createElement('div'); counter.id = 'counter';
    const modlabel = document.createElement('div'); modlabel.id = 'modlabel';
    const blackout = document.createElement('div'); blackout.id = 'blackout';
    stage.append(progress, counter, modlabel, blackout);

    // per-slide model
    let lastTime = null, lastModule = '';
    const model = slides.map((sec, idx) => {
      if (sec.classList.contains('punch')) sec.querySelectorAll('h1').forEach(wordify);
      const frags = Array.from(sec.querySelectorAll('.frag'));
      let seq = 0;
      frags.forEach((f) => { f._at = f.dataset.at ? Number(f.dataset.at) : ++seq; seq = Math.max(seq, f._at); });
      const dgms = Array.from(sec.querySelectorAll('.dgm[data-dgm]')).map((host) => {
        const def = registry[host.dataset.dgm];
        if (!def) { host.textContent = 'missing diagram: ' + host.dataset.dgm; return null; }
        const opts = Object.assign({}, host.dataset);
        const inst = def.build(host, opts, { static: STATIC, svg: Deck.svg }) || {};
        inst.steps = inst.steps != null ? inst.steps : (def.steps || 0);
        return inst;
      }).filter(Boolean);
      const steps = Math.max(0, ...frags.map((f) => f._at), ...dgms.map((d) => d.steps));
      if (sec.dataset.time) lastTime = parseClock(sec.dataset.time);
      if (sec.dataset.module) lastModule = sec.dataset.module;
      const h = sec.querySelector('h1, h2, blockquote');
      const notes = sec.querySelector('aside.notes');
      return {
        sec, frags, dgms, steps, idx,
        time: lastTime, module: lastModule,
        title: (sec.dataset.title || (h ? h.textContent : '') || '(diagram)').replace(/\s+/g, ' ').trim(),
        notes: notes ? notes.innerHTML : '',
      };
    });

    let cur = 0, step = 0, clockStart = null, presenter = null;

    // in-page notes panel. Lives outside the scaled stage so it reads at normal size. Two columns while it is open:
    // the slide shrinks into the left column and the notes fill the right, top to bottom. NOTES_W is the notes width
    // in vw, 60 by default. Drag the splitter between the columns to change it. The width persists per browser.
    let NOTES_W = 60;
    try { NOTES_W = Number(localStorage.getItem('deck.notesW')) || 60; } catch (e) { /* storage blocked */ }
    const viewport = document.getElementById('viewport');
    const notesPanel = document.createElement('div'); notesPanel.id = 'notes-panel';
    notesPanel.style.cssText = `position:fixed;top:0;right:0;bottom:0;width:${NOTES_W}vw;box-sizing:border-box;` +
      'overflow:auto;z-index:50;display:none;padding:24px 32px 220px;background:#070a14;border-left:1px solid #2a3560;' +
      "color:#e8ecf8;font:26px/1.5 'Segoe UI',sans-serif";
    document.body.appendChild(notesPanel);
    const notesOpen = () => notesPanel.style.display !== 'none';
    // Under the current slide, a live preview of what the next click shows: this deck at ?static&thumb in a frame.
    const NOW_H = 55;  // the current slide gets the top 55% of the left column, the preview the rest
    const nextBox = document.createElement('div');
    nextBox.style.cssText = `position:fixed;left:0;bottom:0;width:${100 - NOTES_W}vw;height:${100 - NOW_H}vh;` +
      'box-sizing:border-box;padding:8px 24px 20px;display:none;flex-direction:column;z-index:50;background:#000;' +
      "color:#8b93b0;font:600 18px 'Segoe UI',sans-serif;letter-spacing:2px";
    nextBox.innerHTML = '<div style="margin-bottom:6px">NEXT</div>' +
      '<iframe tabindex="-1" style="flex:1;width:100%;border:1px solid #2a3560;border-radius:6px;' +
      'pointer-events:none;background:#000"></iframe>';
    document.body.appendChild(nextBox);
    const nextFrame = nextBox.querySelector('iframe');
    const splitter = document.createElement('div'); splitter.id = 'notes-split';
    splitter.style.cssText = 'position:fixed;top:0;bottom:0;width:12px;margin-left:-6px;cursor:col-resize;' +
      'z-index:51;display:none';
    document.body.appendChild(splitter);
    // A talk timer at the bottom right of the notes panel, 00:00. It runs only when started: Start/Stop toggles it,
    // Reset zeroes it. The buttons are controls, so clicking them never steps the deck.
    let tAcc = 0, tFrom = null;
    const tNow = () => tAcc + (tFrom != null ? Date.now() - tFrom : 0);
    const timerBox = document.createElement('div'); timerBox.id = 'talk-timer';
    timerBox.style.cssText = 'position:fixed;right:24px;bottom:16px;z-index:52;display:none;align-items:center;' +
      'gap:14px;padding:10px 18px;background:#0d1326;border:1px solid #2a3560;border-radius:12px';
    const BTN = "font:700 22px 'Segoe UI',sans-serif;padding:8px 16px;border-radius:8px;cursor:pointer;" +
      'border:1px solid #2a3560;background:#141b33;color:#e8ecf8';
    timerBox.innerHTML = '<span id="tt-clk" style="font:700 84px Consolas,monospace;' +
      'font-variant-numeric:tabular-nums;color:#e8ecf8;line-height:1">00:00</span>' +
      `<button type="button" id="tt-go" style="${BTN};width:110px;text-align:center">Start</button>` +
      `<button type="button" id="tt-reset" style="${BTN}">Reset</button>` +
      '<span id="tt-cnt" style="font:600 20px Consolas,monospace;color:#8b93b0;line-height:1.4;' +
      'min-width:84px"></span>' +
      `<button type="button" id="tt-log" style="${BTN}">Log</button>`;
    document.body.appendChild(timerBox);
    const ttClk = timerBox.querySelector('#tt-clk'), ttGo = timerBox.querySelector('#tt-go');
    function renderTimer() {
      const s = Math.floor(tNow() / 1000);
      ttClk.textContent = String(Math.floor(s / 60)).padStart(2, '0') + ':' + String(s % 60).padStart(2, '0');
      ttClk.style.color = tFrom != null ? '#39ff88' : '#e8ecf8';
      ttGo.textContent = tFrom != null ? 'Stop' : 'Start';
    }
    ttGo.addEventListener('click', (e) => {
      if (tFrom != null) { tAcc += Date.now() - tFrom; tFrom = null; } else tFrom = Date.now();
      renderTimer(); e.currentTarget.blur();
    });
    timerBox.querySelector('#tt-reset').addEventListener('click', (e) => {
      tAcc = 0; if (tFrom != null) tFrom = Date.now();
      renderTimer(); e.currentTarget.blur();
    });
    setInterval(renderTimer, 250);

    // Navigation log, for lining up a run-through recording with the slides. Every move is one row: wall clock,
    // talk timer, direction (fwd, back, jump), from and to as slide.step. It persists in localStorage across reloads.
    // Log downloads it as a TSV. Reset zeroes the timer and starts a new log.
    const NAV_KEY = 'deck-navlog:' + location.pathname;
    let navLog = [];
    try { navLog = JSON.parse(localStorage.getItem(NAV_KEY)) || []; } catch (e) { navLog = []; }
    let navAt = null;
    const pad2 = (n) => String(n).padStart(2, '0');
    const mmss = (ms) => { const s = Math.floor(ms / 1000); return pad2(Math.floor(s / 60)) + ':' + pad2(s % 60); };
    function renderCounts() {
      const f = navLog.filter((r) => r.dir === 'fwd').length, b = navLog.filter((r) => r.dir === 'back').length;
      timerBox.querySelector('#tt-cnt').innerHTML = '&rarr; ' + f + '<br>&larr; ' + b;
    }
    function logNav(i, s, title) {
      const here = { i, s };
      if (navAt && (navAt.i !== i || navAt.s !== s)) {
        const fwd = i > navAt.i || (i === navAt.i && s > navAt.s);
        const one = (i === navAt.i && Math.abs(s - navAt.s) === 1) || Math.abs(i - navAt.i) === 1;
        const d = new Date();
        navLog.push({
          wall: d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) + ' ' + pad2(d.getHours()) +
            ':' + pad2(d.getMinutes()) + ':' + pad2(d.getSeconds()),
          timer: mmss(tNow()), dir: one ? (fwd ? 'fwd' : 'back') : 'jump',
          from: (navAt.i + 1) + '.' + navAt.s, to: (i + 1) + '.' + s, title,
        });
        if (navLog.length > 5000) navLog.shift();
        try { localStorage.setItem(NAV_KEY, JSON.stringify(navLog)); } catch (e) { /* storage blocked */ }
        renderCounts();
      }
      navAt = here;
    }
    timerBox.querySelector('#tt-reset').addEventListener('click', () => {
      navLog = [];
      try { localStorage.removeItem(NAV_KEY); } catch (e) { /* storage blocked */ }
      renderCounts();
    });
    timerBox.querySelector('#tt-log').addEventListener('click', (e) => {
      const rows = ['wall\ttimer\tdir\tfrom\tto\ttitle'].concat(navLog.map((r) =>
        [r.wall, r.timer, r.dir, r.from, r.to, r.title].join('\t')));
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([rows.join('\n') + '\n'], { type: 'text/tab-separated-values' }));
      a.download = 'navlog-' + new Date().toISOString().slice(0, 16).replace(/[-:T]/g, '') + '.tsv';
      document.body.appendChild(a); a.click(); a.remove();
      e.currentTarget.blur();
    });
    renderCounts();
    function layoutNotes() {
      const open = notesOpen();
      notesPanel.style.width = NOTES_W + 'vw';
      nextBox.style.width = (100 - NOTES_W) + 'vw';
      splitter.style.left = (100 - NOTES_W) + 'vw';
      splitter.style.display = open ? 'block' : 'none';
      if (viewport) viewport.style.right = open ? NOTES_W + 'vw' : '';
      if (viewport) viewport.style.bottom = open ? (100 - NOW_H) + 'vh' : '';
      nextBox.style.display = open && !THUMB ? 'flex' : 'none';
      timerBox.style.display = open && !THUMB ? 'flex' : 'none';
      fit();
    }
    splitter.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      splitter.setPointerCapture(e.pointerId);
      const move = (ev) => {
        NOTES_W = Math.min(85, Math.max(15, 100 - ev.clientX / window.innerWidth * 100));
        layoutNotes();
      };
      splitter.addEventListener('pointermove', move);
      splitter.addEventListener('pointerup', () => {
        splitter.removeEventListener('pointermove', move);
        try { localStorage.setItem('deck.notesW', String(Math.round(NOTES_W))); } catch (e2) { /* storage blocked */ }
      }, { once: true });
    });
    function renderNotesPanel() {
      if (notesPanel.style.display === 'none') return;
      const m = model[cur];
      if (!THUMB) {
        // what the next click shows: the next step of this slide, or the next slide at step 0
        const ni = m.steps > step ? cur : Math.min(cur + 1, slides.length - 1);
        const ns = ni === cur ? step + 1 : 0;
        const u = new URL(location.href);
        u.searchParams.set('static', ''); u.searchParams.set('thumb', '');
        u.hash = (ni + 1) + '.' + ns;
        // Setting src pushes a session-history entry per slide, so browser Back would step the preview, not the deck.
        // After the first load, location.replace moves the frame without adding history.
        if (nextFrame.dataset.u !== u.href) {
          const first = !nextFrame.dataset.u;
          nextFrame.dataset.u = u.href;
          try {
            if (first) nextFrame.src = u.href; else nextFrame.contentWindow.location.replace(u.href);
          } catch (e) { nextFrame.src = u.href; }
        }
      }
      notesPanel.innerHTML = '<div style="color:#8ff3f5;font-weight:700;margin-bottom:6px">' + (cur + 1) + '. ' +
        m.title + (m.steps ? '  ·  step ' + step + ' of ' + m.steps : '') + '</div>' + (m.notes || '<i>no notes</i>');
      markDetail(notesPanel); markStep(notesPanel);
    }
    // A note item with data-at="N" belongs to step N: it is bright on that step and dim on every other step.
    // The first bright item scrolls into view, clear of the timer box at the bottom of the panel.
    function markStep(root) {
      let first = null;
      root.querySelectorAll('[data-at]').forEach((el) => {
        const on = Number(el.dataset.at) === step;
        if (on && !first) first = el;
        el.style.opacity = on ? '1' : '.35';
        el.style.borderLeft = on ? '4px solid #8ff3f5' : '4px solid transparent';
        el.style.paddingLeft = '8px';
      });
      if (first) first.scrollIntoView({ block: 'center' });
    }
    // Tag the list after a "Detail:" label so the notes panel and presenter window can shrink it.
    function markDetail(root) {
      root.querySelectorAll('b').forEach((b) => {
        const ul = b.nextElementSibling;
        if (/^detail/i.test(b.textContent.trim()) && ul && ul.tagName === 'UL') ul.classList.add('notes-detail');
      });
    }
    function toggleNotesPanel() {
      notesPanel.style.display = notesOpen() ? 'none' : 'block';
      layoutNotes();
      renderNotesPanel();
    }

    function apply(instant) {
      model.forEach((m, i) => {
        m.sec.classList.toggle('active', i === cur);
        m.sec.classList.toggle('past', i < cur);
      });
      const m = model[cur];
      m.frags.forEach((f) => f.classList.toggle('on', f._at <= step));
      m.dgms.forEach((d) => d.go && d.go(step, instant));
      Array.from(progress.children).forEach((b, i) => {
        b.className = i < cur ? 'done' : i === cur ? 'here' : '';
      });
      counter.textContent = (cur + 1) + ' / ' + slides.length + (m.steps ? '  ·  ' + step + '/' + m.steps : '');
      modlabel.textContent = m.module || '';
      const hash = '#' + (cur + 1) + (step ? '.' + step : '');
      if (location.hash !== hash) history.replaceState(null, '', hash);
      if (!THUMB && !PRINT) logNav(cur, step, m.title);
      broadcast();
      renderPresenter();
      renderNotesPanel();
    }

    // build-deck.ps1 parks img src in data-src. Load the slide before the current one and the two after it.
    function hydrate(from, to) {
      for (let j = Math.max(0, from); j <= Math.min(slides.length - 1, to); j++) {
        slides[j].querySelectorAll('img[data-src]').forEach((im) => {
          im.src = im.dataset.src;
          im.removeAttribute('data-src');
        });
      }
    }

    function enter(i) {
      model.forEach((m, j) => m.dgms.forEach((d) => {
        if (j === i && d.enter) d.enter();
        if (j !== i && d.leave) d.leave();
      }));
    }

    function go(i, s, instant) {
      i = Math.max(0, Math.min(slides.length - 1, i));
      const changed = i !== cur;
      // Between a slide and the "cont" slide that continues it, swap with no slide transition.
      if (changed && cur >= 0 && Math.abs(i - cur) === 1 && model[Math.max(i, cur)].sec.classList.contains('cont')) {
        document.body.classList.add('no-slide-trans');
        clearTimeout(go.noTrans);
        go.noTrans = setTimeout(() => document.body.classList.remove('no-slide-trans'), 750);
      } else if (changed) {
        clearTimeout(go.noTrans);
        document.body.classList.remove('no-slide-trans');
      }
      cur = i;
      step = Math.max(0, Math.min(model[i].steps, s == null ? 0 : s));
      if (changed || instant) enter(i);
      hydrate(i - 1, i + 2);
      apply(instant);
    }
    function next() {
      if (clockStart == null) clockStart = Date.now();
      if (step < model[cur].steps) { step++; apply(); }
      else if (cur < slides.length - 1) go(cur + 1, 0);
    }
    function prev() {
      if (step > 0) { step--; apply(); }
      else if (cur > 0) go(cur - 1, model[cur - 1].steps);
    }

    // scale the 1920x1080 stage to the window
    function fit() {
      if (MOBILE || document.body.classList.contains('overview')) { stage.style.transform = ''; return; }
      const w = window.innerWidth * (notesOpen() ? (100 - NOTES_W) / 100 : 1);
      const h = window.innerHeight * (notesOpen() ? NOW_H / 100 : 1);
      const s = Math.min(w / 1920, h / 1080);
      stage.style.transform = 'scale(' + s + ')';
    }
    window.addEventListener('resize', fit);
    window.addEventListener('beforeprint', () => { stage.style.transform = ''; });
    window.addEventListener('afterprint', fit);

    function toggleOverview(force) {
      const on = force != null ? force : !document.body.classList.contains('overview');
      document.body.classList.toggle('overview', on);
      if (on) hydrate(0, slides.length - 1);
      fit();
      if (on) model[cur].sec.scrollIntoView({ block: 'center' });
    }
    slides.forEach((sec, i) => sec.addEventListener('click', (e) => {
      if (!document.body.classList.contains('overview')) return;
      e.stopPropagation();  // the pick is this click's whole job, so the click-to-advance listener never sees it
      toggleOverview(false); go(i, 0, true);
    }));

    // each progress chip names its slide on hover and jumps there on click
    Array.from(progress.children).forEach((b, i) => {
      b.title = (i + 1) + ' · ' + model[i].title;
      b.addEventListener('click', (e) => { e.stopPropagation(); go(i, 0, true); });
    });

    let typed = '', altBackAt = 0;
    document.addEventListener('keydown', (e) => {
      if (e.target && /INPUT|TEXTAREA|SELECT/.test(e.target.tagName)) return;
      if (e.altKey && e.key === 'ArrowLeft' && !e.ctrlKey && !e.metaKey) {
        e.preventDefault(); altBackAt = Date.now(); prev(); return;
      }
      if (e.ctrlKey || e.metaKey || e.altKey) return;
      const k = e.key;
      if (/^[0-9]$/.test(k)) { typed += k; return; }
      if (k === 'Enter' && typed) { go(Number(typed) - 1, 0); typed = ''; return; }
      typed = '';
      if (['ArrowRight', 'ArrowDown', ' ', 'PageDown', 'n', 'Enter'].includes(k)) { e.preventDefault(); next(); }
      else if (['ArrowLeft', 'ArrowUp', 'PageUp', 'Backspace', 'p'].includes(k)) { e.preventDefault(); prev(); }
      else if (k === 'Home') go(0, 0);
      else if (k === 'End') go(slides.length - 1, 0);
      else if (k === 'o' || k === 'Escape') toggleOverview(k === 'Escape' ? false : undefined);
      else if (k === 'b' || k === '.') blackout.classList.toggle('on');
      else if (k === 'f') { document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen(); }
      else if (k === 'c') document.body.classList.toggle('chromeless');
      else if (k === 's') openPresenter();
      else if (k === 'v') toggleNotesPanel();
      else if (k === 'w') openMirror();
      else if (k === 't') { clockStart = Date.now(); renderPresenter(); }
    });

    // a left click advances one step, like ArrowRight. Clicks on links, form fields, media and diagram controls
    // (.clickable, data-band, data-tab) keep their own job, and so does a click that ends a text selection.
    // The presenter window is its own document, so its clicks never reach this listener. A click in the notes panel
    // advances too. Only its splitter keeps its own job.
    const CONTROLS = 'a, button, input, select, textarea, video, audio, label, summary, [contenteditable], ' +
      '[role="button"], [onclick], .clickable, [data-band], [data-tab], #notes-split';
    document.addEventListener('click', (e) => {
      if (PRINT || e.button !== 0 || e.defaultPrevented) return;
      if (e.ctrlKey || e.metaKey || e.altKey || e.shiftKey) return;
      if (document.body.classList.contains('overview')) return;
      if (e.target && e.target.closest && e.target.closest(CONTROLS)) return;
      const sel = window.getSelection && window.getSelection();
      if (sel && !sel.isCollapsed && String(sel).trim()) return;
      next();
    });
    // Fast clicks arrive as a double-click and a triple-click, which select a word or line. The click listener above
    // then reads them as ending a selection and drops them. Block the selection so every fast click advances.
    document.addEventListener('mousedown', (e) => {
      if (PRINT || e.button !== 0 || e.detail < 2) return;
      if (document.body.classList.contains('overview')) return;
      if (e.target && e.target.closest && e.target.closest(CONTROLS)) return;
      e.preventDefault();
    });

    // The mouse wheel steps like the arrows: down is next, up is previous. A notched mouse wheel moves one step per
    // notch, so a fast spin moves fast. A trackpad sends a stream of small pixel deltas: one step per gesture, and
    // while events keep coming less than 250ms apart (momentum) the lock extends, so a flick moves one step, not ten.
    let wheelAcc = 0, wheelLock = 0;
    document.addEventListener('wheel', (e) => {
      if (PRINT || e.ctrlKey || document.body.classList.contains('overview')) return;
      if (e.target && e.target.closest && e.target.closest('#notes-panel')) return;
      e.preventDefault();
      // Display scaling makes a mouse notch fractional (100 / 1.25 = 80), so size alone marks a notch.
      const notch = e.deltaMode !== 0 || Math.abs(e.deltaY) >= 50;
      if (notch) {
        if (e.deltaY > 0) next(); else if (e.deltaY < 0) prev();
        wheelAcc = 0;
        return;
      }
      const now = Date.now();
      if (now < wheelLock) { wheelLock = now + 250; return; }
      wheelAcc += e.deltaY;
      if (Math.abs(wheelAcc) < 40) return;
      if (wheelAcc > 0) next(); else prev();
      wheelAcc = 0; wheelLock = now + 250;
    }, { passive: false });

    // Browser back (toolbar button, mouse back button) steps back one, like ArrowLeft, and never leaves the deck.
    // Alt+Left is handled in the keydown listener. A guard entry sits on top of the history. Back pops it, popstate
    // steps back and pushes it again. Chrome skips entries pushed before any user activation, so the guard goes in on
    // the first pointerdown or keydown, which fires before the mouse back button starts its navigation.
    let guarded = false;
    function pushGuard() {
      if (PRINT || THUMB || guarded) return;
      guarded = true;
      history.pushState({ deckGuard: true }, '', location.hash);
    }
    document.addEventListener('pointerdown', pushGuard, true);
    document.addEventListener('keydown', pushGuard, true);
    window.addEventListener('popstate', (e) => {
      if (!guarded || (e.state && e.state.deckGuard)) return;
      guarded = false;
      if (document.body.classList.contains('overview')) toggleOverview(false);
      if (Date.now() - altBackAt > 500) prev();  // Alt+Left already stepped back if the browser navigated anyway
      pushGuard();
    });

    // ---------- tab sync ----------
    // Two tabs or windows that show this deck from the same place follow each other: a step in one is a step in
    // the other. localStorage fires a 'storage' event in every OTHER tab of the same origin, file:// included.
    // A page from disk and a page from a web server are different origins, so they never sync with each other.
    // Some browsers keep file:// storage per file or per tab, so storage alone is not enough. The w key opens a
    // second deck window from this one. The two hold handles to each other and sync by postMessage, which works
    // from file:// in any browser.
    const SYNC_KEY = 'deck-sync:' + location.pathname;
    const mirrors = [];
    let syncing = false;
    function broadcast() {
      if (PRINT || THUMB || syncing) return;
      try { localStorage.setItem(SYNC_KEY, JSON.stringify({ i: cur, s: step, t: Date.now() })); } catch (err) { }
      const msg = { deckSync: true, i: cur, s: step };
      [window.opener, ...mirrors].forEach((w) => {
        try { if (w && !w.closed) w.postMessage(msg, '*'); } catch (err) { }
      });
    }
    function follow(v) {
      if (v.i === cur && v.s === step) return;
      syncing = true;
      try { go(v.i, v.s, true); } finally { syncing = false; }
    }
    window.addEventListener('storage', (e) => {
      if (PRINT || THUMB || e.key !== SYNC_KEY || !e.newValue) return;
      follow(JSON.parse(e.newValue));
    });
    window.addEventListener('message', (e) => {
      if (PRINT || THUMB || !e.data || !e.data.deckSync) return;
      follow(e.data);
    });
    function openMirror() {
      const u = location.href.split('#')[0] + '#' + (cur + 1) + '.' + step;
      const w = window.open(u, '', 'popup,width=1280,height=720');
      if (w) mirrors.push(w);
    }

    // ---------- presenter window ----------
    // The popup is about:blank, so it shares the opener's origin even from file://, and the opener writes into it.
    const budget = [];
    model.forEach((m) => {
      if (!m.module) return;
      let b = budget.find((x) => x.module === m.module);
      if (!b) { b = { module: m.module, start: m.time, first: m.idx }; budget.push(b); }
    });

    function openPresenter() {
      // A sandboxed host (no allow-same-origin) gives this page an opaque origin. It cannot write into a popup, and
      // the browser may not throw when it tries, so skip the popup and use the in-page panel.
      // file:// also reports a null origin, but there the popup works.
      if (window.origin === 'null' && location.protocol !== 'file:') { toggleNotesPanel(); return; }
      if (presenter && !presenter.closed) { presenter.focus(); return; }
      presenter = window.open('', 'deck-presenter', 'width=1200,height=800');
      if (!presenter) { toggleNotesPanel(); return; }
      let d;
      // A sandboxed host gives this page an opaque origin, so it cannot write into the popup. Use the panel.
      try { d = presenter.document; d.body.innerHTML = ''; } catch (err) {
        presenter.close(); presenter = null; toggleNotesPanel(); return;
      }
      d.title = 'Presenter · ' + document.title;
      d.body.innerHTML = '';
      const st = d.createElement('style');
      st.textContent = `
        body{margin:0;background:#070a14;color:#e8ecf8;font:18px 'Segoe UI',sans-serif;display:grid;
             grid-template-columns:1fr 360px;grid-template-rows:auto 1fr;height:100vh}
        header{grid-column:1/3;display:flex;gap:32px;align-items:baseline;padding:16px 24px;background:#0d1326;
               border-bottom:1px solid #1e2748}
        .clock{font:700 54px Consolas,monospace;font-variant-numeric:tabular-nums}
        .plan{font:600 24px Consolas,monospace;color:#8b93b0}
        .delta{font:800 28px Consolas,monospace}
        .ahead{color:#39ff88}.behind{color:#ff3b5c}.close{color:#ffd166}
        main{padding:20px 28px;overflow:auto}
        #thumb{display:block;height:45vh;width:auto;max-width:100%;aspect-ratio:16/9;border:1px solid #2a3560;
               border-radius:6px;margin-bottom:16px;pointer-events:none;background:#000}
        h1{font-size:30px;margin:0 0 6px} .sub{color:#8b93b0;margin-bottom:18px}
        .notes{font-size:24px;line-height:1.5;white-space:pre-wrap} .notes ul.notes-detail{font-size:14px}
        aside{border-left:1px solid #1e2748;padding:16px;overflow:auto;font-size:16px}
        .next{background:#0d1326;border:1px solid #2a3560;border-radius:10px;padding:12px;margin-bottom:16px}
        .next b{color:#8ff3f5} table{width:100%;border-collapse:collapse}
        td{padding:4px 6px;border-bottom:1px solid #141b33} tr.here td{color:#39ff88;font-weight:700}
        .keys{color:#4b536e;margin-top:14px;font-size:13px;line-height:1.6}`;
      d.head.appendChild(st);
      d.body.innerHTML = `<header><span class="clock" id="clk">0:00</span><span class="plan" id="plan"></span>
        <span class="delta" id="delta"></span><span class="plan" id="pos"></span></header>
        <main><iframe id="thumb" tabindex="-1"></iframe><h1 id="ttl"></h1><div class="sub" id="sub"></div>
        <div class="notes" id="nts"></div></main>
        <aside><div class="next">Next: <b id="nxt"></b></div><table id="bud"></table>
        <div class="keys">→/← step · click or wheel steps · t restart clock · s focus · keys, clicks and wheel in
        this window drive the deck</div></aside>`;
      d.addEventListener('keydown', (e) => {
        if ([' ', 'ArrowDown', 'ArrowUp', 'PageDown', 'PageUp', 'Backspace'].includes(e.key)) e.preventDefault();
        document.dispatchEvent(new KeyboardEvent('keydown', { key: e.key }));
      });
      // A click in this window steps the deck, like a click on the slide. Links and the budget table keep theirs.
      d.addEventListener('click', (e) => {
        if (e.button !== 0 || e.target.closest('a, table')) return;
        const sel = presenter.getSelection();
        if (sel && !sel.isCollapsed && String(sel).trim()) return;
        next();
      });
      // The wheel steps the deck too, one step per gesture, except over the notes, which scroll.
      let pWheelLock = 0;
      d.addEventListener('wheel', (e) => {
        if (e.target.closest('.notes, aside')) return;
        e.preventDefault();
        const now = Date.now();
        if (now < pWheelLock) { pWheelLock = now + 250; return; }
        if (Math.abs(e.deltaY) < 4) return;
        if (e.deltaY > 0) next(); else prev();
        pWheelLock = now + 250;
      }, { passive: false });
      renderPresenter();
    }

    function renderPresenter() {
      if (!presenter || presenter.closed) return;
      const d = presenter.document, m = model[cur];
      const $ = (id) => d.getElementById(id);
      if (!$('ttl')) return;
      // The thumbnail is this deck at ?static&thumb. After the first load only the hash changes, so the frame
      // jumps to the slide without a reload.
      const u = new URL(location.href);
      u.searchParams.set('static', ''); u.searchParams.set('thumb', '');
      u.hash = (cur + 1) + '.' + step;
      if ($('thumb').src !== u.href) $('thumb').src = u.href;
      $('ttl').textContent = m.title;
      $('sub').textContent = (m.module || '') + (m.steps ? '  ·  step ' + step + ' of ' + m.steps : '');
      $('nts').innerHTML = m.notes || '<i>no notes</i>';
      markDetail($('nts')); markStep($('nts'));
      const n = model[cur + 1];
      $('nxt').textContent = step < m.steps ? '(step ' + (step + 1) + ' on this slide)' : n ? n.title : 'end';
      $('pos').textContent = (cur + 1) + ' / ' + slides.length;
      $('plan').textContent = m.time != null ? 'plan ' + fmt(m.time) : '';
      $('bud').innerHTML = '<tr><td><b>module</b></td><td><b>starts</b></td></tr>' + budget.map((b) =>
        `<tr class="${b.module === m.module ? 'here' : ''}"><td>${b.module}</td><td>${b.start != null ? fmt(b.start) : ''}</td></tr>`
      ).join('');
    }
    setInterval(() => {
      if (!presenter || presenter.closed) return;
      const d = presenter.document, el = d.getElementById('clk');
      if (!el) return;
      const t = clockStart ? (Date.now() - clockStart) / 1000 : 0;
      el.textContent = fmt(t);
      const plan = model[cur].time;
      const dl = d.getElementById('delta');
      if (plan == null || !clockStart) { dl.textContent = ''; return; }
      const delta = t - plan;
      dl.textContent = (delta > 0 ? '+' : '') + fmt(delta);
      dl.className = 'delta ' + (delta > 30 ? 'behind' : delta < -30 ? 'ahead' : 'close');
    }, 500);

    // ---------- start ----------
    if (PRINT) {
      hydrate(0, slides.length - 1);
      model.forEach((m) => {
        m.frags.forEach((f) => f.classList.add('on'));
        m.dgms.forEach((d) => d.go && d.go(m.steps, true));
        m.sec.classList.add('active');
      });
      document.body.classList.add('chromeless');
      stage.style.transform = '';
      if (MOBILE) mobile();
      return;
    }

    // ?mobile: every slide at its last step, scaled to the phone's width, with its notes underneath
    function mobile() {
      document.body.classList.add('mobile');
      model.forEach((m) => {
        const info = document.createElement('div'); info.className = 'm-notes';
        info.innerHTML = `<div class="m-head">${m.idx + 1} / ${slides.length}` +
          (m.time != null ? ` · ${fmt(m.time)}` : '') + (m.module ? ` · ${m.module}` : '') + '</div>' +
          (m.notes ? `<div class="m-body">${m.notes}</div>` : '');
        m.sec.after(info);
      });
      const scale = () => document.body.style.setProperty('--m', String((deckEl.clientWidth - 20) / 1920));
      window.addEventListener('resize', scale);
      scale();
    }
    const h = /^#(\d+)(?:\.(\d+))?/.exec(location.hash);
    fit();
    cur = -1;
    go(h ? Number(h[1]) - 1 : 0, h && h[2] ? Number(h[2]) : 0, true);
    // ?mode=s opens the presenter window on load, like the s key. A popup blocker turns that into the in-page notes
    // panel. ?mode=v opens the in-page notes panel, like the v key.
    if (!THUMB && !PRINT) {
      if (qs.get('mode') === 's') openPresenter();
      else if (qs.get('mode') === 'v') toggleNotesPanel();
    }
    window.addEventListener('hashchange', () => {
      const x = /^#(\d+)(?:\.(\d+))?/.exec(location.hash);
      if (!x) return;
      const i = Number(x[1]) - 1, s = x[2] ? Number(x[2]) : 0;
      if (i !== cur || s !== step) go(i, s, true);  // the back guard's own hash updates already match
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
