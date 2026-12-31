(() => {
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const SPRING_CURVE =
    "linear(0, 0.0213, 0.0739, 0.1443, 0.2235, 0.305, 0.3849, 0.4606, 0.5305, 0.594, 0.6508, 0.7011, 0.7452, 0.7836, 0.8168, 0.8454, 0.8699, 0.8907, 0.9084, 0.9234, 0.9361, 0.9467, 0.9557, 0.9632, 0.9694, 0.9747, 0.979, 0.9826, 0.9857, 0.9882, 0.9902, 0.992, 0.9934, 0.9946, 0.9955, 0.9963, 1)";
  const EASE_STANDARD = "cubic-bezier(0.22, 1, 0.36, 1)";

  /* ===== 1. Arc UI 物理按压弹簧按钮引擎（尺寸自适应深度 + 可中断回弹） ===== */
  function attachArcButtons() {
    document.querySelectorAll(".arc-btn").forEach((btn) => {
      if (btn.dataset.arcBound) return;
      btn.dataset.arcBound = "1";
      let anim = null;

      const pressScaleFor = () => {
        const w = btn.offsetWidth || 100;
        if (w <= 48) return 0.945;
        if (w > 220) return 0.986;
        return 0.97;
      };

      const animateScale = (target, duration, easing) => {
        if (reducedMotion || typeof btn.animate !== "function") return;
        const current = getComputedStyle(btn).transform;
        if (anim) anim.cancel();
        anim = btn.animate(
          [
            { transform: current === "none" ? "scale(1)" : current },
            { transform: `scale(${target})` },
          ],
          { duration, easing, fill: "forwards" }
        );
      };

      btn.addEventListener("pointerdown", (e) => {
        if (e.button !== 0 && e.pointerType === "mouse") return;
        animateScale(pressScaleFor(), 90, EASE_STANDARD);
      });

      const release = () => animateScale(1, 260, SPRING_CURVE);
      btn.addEventListener("pointerup", release);
      btn.addEventListener("pointerleave", release);
      btn.addEventListener("pointercancel", release);
    });
  }

  /* ===== 2. Arc UI Morphing 按钮宽度弹簧变形 ===== */
  function morphButtonText(buttonEl, textEl, nextText) {
    if (!buttonEl || !textEl || textEl.textContent === nextText) return;
    const slot = buttonEl.querySelector(".arc-morph-slot");
    if (reducedMotion || !slot || typeof slot.animate !== "function") {
      textEl.textContent = nextText;
      return;
    }
    const prevWidth = slot.getBoundingClientRect().width;
    textEl.textContent = nextText;
    const nextWidth = slot.getBoundingClientRect().width;

    if (Math.abs(nextWidth - prevWidth) > 0.5) {
      slot.animate(
        [{ width: `${prevWidth}px` }, { width: `${nextWidth}px` }],
        { duration: 280, easing: SPRING_CURVE }
      );
    }
    textEl.animate(
      [
        { opacity: 0, transform: "translateY(4px) scale(0.96)", filter: "blur(1.5px)" },
        { opacity: 1, transform: "translateY(0) scale(1)", filter: "blur(0px)" },
      ],
      { duration: 200, easing: EASE_STANDARD }
    );
  }

  /* ===== 3. Arc UI 弹簧滑行分段器 (Segmented Control) ===== */
  const segControllers = new Map();

  function initSegmentedControls() {
    document.querySelectorAll(".arc-segmented[data-segmented]").forEach((root) => {
      const key = root.getAttribute("data-segmented");
      const indicator = root.querySelector(".arc-seg-indicator");
      const buttons = Array.from(root.querySelectorAll(".arc-seg-btn"));
      if (!indicator || buttons.length === 0) return;

      const moveIndicator = (btn, instant = false) => {
        const left = btn.offsetLeft;
        const width = btn.offsetWidth;
        if (instant || reducedMotion) {
          const prev = indicator.style.transition;
          indicator.style.transition = "none";
          indicator.style.transform = `translateX(${left}px)`;
          indicator.style.width = `${width}px`;
          void indicator.offsetWidth;
          indicator.style.transition = prev;
        } else {
          indicator.style.transform = `translateX(${left}px)`;
          indicator.style.width = `${width}px`;
        }
      };

      const setActive = (targetBtn, instant = false) => {
        buttons.forEach((b) => {
          const on = b === targetBtn;
          b.classList.toggle("active", on);
          b.setAttribute("aria-selected", String(on));
        });
        moveIndicator(targetBtn, instant);
      };

      const initial = buttons.find((b) => b.classList.contains("active")) || buttons[0];
      requestAnimationFrame(() => moveIndicator(initial, true));

      if (typeof ResizeObserver !== "undefined") {
        new ResizeObserver(() => {
          const active = buttons.find((b) => b.classList.contains("active")) || buttons[0];
          moveIndicator(active, true);
        }).observe(root);
      }

      segControllers.set(key, { root, buttons, setActive, moveIndicator });
    });
  }

  /* ===== 4. 滚屏入场编排 ===== */
  function initReveals() {
    const els = document.querySelectorAll(".reveal");
    if (reducedMotion || typeof IntersectionObserver === "undefined") {
      els.forEach((el) => el.classList.add("in-view"));
      return;
    }
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("in-view");
            io.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.08, rootMargin: "0px 0px -30px 0px" }
    );
    els.forEach((el) => io.observe(el));
  }

  /* ===== 5. 真实 Web Audio 示范音频引擎（零外链，支持实时 EQ / SAF 7.1.2 听感与头枕提示音） ===== */
  class CockpitDemoAudio {
    constructor() {
      this.ctx = null;
      this.isPlaying = false;
      this.mode = "saf712"; // raw | eq | saf712
      this.step = 0;
      this.timer = null;
      this.analyser = null;
      this.lowShelf = null;
      this.midPeak = null;
      this.highShelf = null;
      this.dryGain = null;
      this.wetGain = null;
      this.master = null;
    }

    ensureContext() {
      if (this.ctx) return;
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      const ctx = new AC();
      this.ctx = ctx;

      // 真实三段参量 EQ
      this.lowShelf = ctx.createBiquadFilter();
      this.lowShelf.type = "lowshelf";
      this.lowShelf.frequency.value = 85;

      this.midPeak = ctx.createBiquadFilter();
      this.midPeak.type = "peaking";
      this.midPeak.frequency.value = 2200;
      this.midPeak.Q.value = 1.1;

      this.highShelf = ctx.createBiquadFilter();
      this.highShelf.type = "highshelf";
      this.highShelf.frequency.value = 7800;

      // 空间宽场模拟（立体声微延时 + 柔顺反射）
      this.dryGain = ctx.createGain();
      this.wetGain = ctx.createGain();
      const delayL = ctx.createDelay(0.1);
      const delayR = ctx.createDelay(0.1);
      delayL.delayTime.value = 0.017;
      delayR.delayTime.value = 0.027;
      const panL = ctx.createStereoPanner ? ctx.createStereoPanner() : null;
      const panR = ctx.createStereoPanner ? ctx.createStereoPanner() : null;
      if (panL) panL.pan.value = -0.78;
      if (panR) panR.pan.value = 0.78;

      this.master = ctx.createGain();
      this.master.gain.value = 0.22;

      this.analyser = ctx.createAnalyser();
      this.analyser.fftSize = 64;

      this.lowShelf.connect(this.midPeak);
      this.midPeak.connect(this.highShelf);
      this.highShelf.connect(this.dryGain);
      this.dryGain.connect(this.master);

      this.highShelf.connect(delayL);
      this.highShelf.connect(delayR);
      if (panL && panR) {
        delayL.connect(panL);
        delayR.connect(panR);
        panL.connect(this.wetGain);
        panR.connect(this.wetGain);
      } else {
        delayL.connect(this.wetGain);
        delayR.connect(this.wetGain);
      }
      this.wetGain.connect(this.master);

      this.master.connect(this.analyser);
      this.analyser.connect(ctx.destination);
      this.applyMode(this.mode);
    }

    applyMode(mode) {
      this.mode = mode;
      if (!this.ctx) return;
      const t = this.ctx.currentTime;
      if (mode === "raw") {
        this.lowShelf.gain.setTargetAtTime(-2.0, t, 0.08);
        this.midPeak.gain.setTargetAtTime(-1.5, t, 0.08);
        this.highShelf.gain.setTargetAtTime(-2.5, t, 0.08);
        this.dryGain.gain.setTargetAtTime(0.95, t, 0.08);
        this.wetGain.gain.setTargetAtTime(0.0, t, 0.08);
      } else if (mode === "eq") {
        this.lowShelf.gain.setTargetAtTime(4.2, t, 0.08);
        this.midPeak.gain.setTargetAtTime(2.6, t, 0.08);
        this.highShelf.gain.setTargetAtTime(3.0, t, 0.08);
        this.dryGain.gain.setTargetAtTime(0.95, t, 0.08);
        this.wetGain.gain.setTargetAtTime(0.14, t, 0.08);
      } else {
        this.lowShelf.gain.setTargetAtTime(5.2, t, 0.08);
        this.midPeak.gain.setTargetAtTime(2.8, t, 0.08);
        this.highShelf.gain.setTargetAtTime(3.6, t, 0.08);
        this.dryGain.gain.setTargetAtTime(0.86, t, 0.08);
        this.wetGain.gain.setTargetAtTime(0.42, t, 0.08);
      }
    }

    playChord(trackIndex) {
      if (!this.ctx || !this.isPlaying) return;
      const palettes = [
        [
          [261.63, 329.63, 392.0, 493.88],
          [196.0, 293.66, 392.0, 493.88],
          [220.0, 261.63, 329.63, 392.0],
          [174.61, 261.63, 329.63, 392.0],
        ],
        [
          [293.66, 349.23, 440.0, 523.25],
          [220.0, 329.63, 392.0, 493.88],
          [246.94, 293.66, 369.99, 440.0],
          [196.0, 246.94, 293.66, 392.0],
        ],
        [
          [246.94, 311.13, 369.99, 493.88],
          [220.0, 277.18, 329.63, 440.0],
          [185.0, 246.94, 329.63, 369.99],
          [164.81, 246.94, 311.13, 369.99],
        ],
      ];
      const chords = palettes[trackIndex % palettes.length];
      const notes = chords[this.step % chords.length];
      const now = this.ctx.currentTime;

      notes.forEach((freq, idx) => {
        const osc = this.ctx.createOscillator();
        const env = this.ctx.createGain();
        osc.type = idx === 0 ? "triangle" : "sine";
        osc.frequency.setValueAtTime(freq, now);
        env.gain.setValueAtTime(0.0001, now);
        env.gain.linearRampToValueAtTime(idx === 0 ? 0.24 : 0.14, now + 0.08 + idx * 0.03);
        env.gain.exponentialRampToValueAtTime(0.0008, now + 1.9);
        osc.connect(env);
        env.connect(this.lowShelf);
        osc.start(now + idx * 0.03);
        osc.stop(now + 1.95);
      });
      this.step += 1;
    }

    start(getTrackIdx) {
      this.ensureContext();
      if (!this.ctx) return;
      if (this.ctx.state === "suspended") this.ctx.resume();
      if (this.isPlaying) return;
      this.isPlaying = true;
      this.playChord(getTrackIdx());
      this.timer = setInterval(() => this.playChord(getTrackIdx()), 1850);
    }

    stop() {
      this.isPlaying = false;
      if (this.timer) {
        clearInterval(this.timer);
        this.timer = null;
      }
    }

    /** 模拟主驾头枕独立导航双音提示（偏左主驾声像，不降低主音乐增益） */
    playHeadrestChime() {
      this.ensureContext();
      if (!this.ctx) return;
      if (this.ctx.state === "suspended") this.ctx.resume();
      const now = this.ctx.currentTime;
      const panner = this.ctx.createStereoPanner ? this.ctx.createStereoPanner() : null;
      if (panner) {
        panner.pan.value = -0.82; // 主驾左侧头枕方位
        panner.connect(this.ctx.destination);
      }
      const target = panner || this.ctx.destination;
      [659.25, 880.0].forEach((freq, i) => {
        const osc = this.ctx.createOscillator();
        const g = this.ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, now + i * 0.14);
        g.gain.setValueAtTime(0.0001, now + i * 0.14);
        g.gain.linearRampToValueAtTime(0.14, now + i * 0.14 + 0.02);
        g.gain.exponentialRampToValueAtTime(0.0008, now + i * 0.14 + 0.32);
        osc.connect(g);
        g.connect(target);
        osc.start(now + i * 0.14);
        osc.stop(now + i * 0.14 + 0.35);
      });
    }
  }

  /* ===== 6. 实景车机状态与交互编排 ===== */
  const TRACKS = [
    {
      title: "晴天 (Live 空间版)",
      artist: "Apple Music · 无线 CarPlay",
      durationSec: 269,
      grad: "linear-gradient(135deg, #0284c7 0%, #1d4ed8 52%, #0f172a 100%)",
      lyrics: [
        "故事的小黄花 从出生那年就飘着",
        "童年的荡秋千 随记忆一直晃到现在",
        "刮风这天 我试过握着你手",
        "但偏偏 雨渐渐 大到我看你不见",
        "还要多久 我才能在你身边",
      ],
    },
    {
      title: "江南 · 臻品全景声",
      artist: "QQ 音乐 · 12ch Vorbis → 7.1.2",
      durationSec: 267,
      grad: "linear-gradient(135deg, #0d9488 0%, #1d4ed8 56%, #0f172a 100%)",
      lyrics: [
        "风到这里就是粘 粘住过客的思念",
        "雨到了这里缠成线 缠着我们留恋人世间",
        "圈圈圆圆圈圈 天天年年天天的我",
        "深深看你的脸 生气的温柔 埋怨的温柔的脸",
        "不懂爱恨情仇煎熬的我们 都以为相爱就像风云的善变",
      ],
    },
    {
      title: "夜曲 · Hi-Res 192kHz",
      artist: "无线 CarPlay · 64-bit EQ 增强",
      durationSec: 226,
      grad: "linear-gradient(135deg, #4f46e5 0%, #1e3a8a 52%, #090d17 100%)",
      lyrics: [
        "一群嗜血的蚂蚁 被腐肉所吸引",
        "我面无表情 看孤独的风景",
        "为你弹奏肖邦的夜曲 纪念我死去的爱情",
        "跟夜风一样的声音 心碎的很好听",
        "手在键盘敲很轻 我给的思念很小心",
      ],
    },
  ];

  const demoAudio = new CockpitDemoAudio();
  let currentTrack = 0;
  let progressPct = 36;
  let playing = false;
  let progressTimer = null;
  let headrestTimer = null;

  const huScreen = document.getElementById("hu-screen");
  const cpCoverArt = document.getElementById("cp-cover-art");
  const cpMiniArt = document.getElementById("cp-mini-art");
  const fullAlbumCard = document.getElementById("full-album-card");
  const cpLyricLine = document.getElementById("cp-lyric-line");
  const cpSeek = document.getElementById("cp-seek");
  const mfSeek = document.getElementById("mf-seek");
  const mfLyrics = document.getElementById("mf-lyrics");
  const heroAudioBtn = document.getElementById("hero-audio-btn");
  const heroAudioText = document.getElementById("hero-audio-text");
  const heroAudioIco = document.getElementById("hero-audio-ico");

  function fmtTime(sec) {
    const s = Math.max(0, Math.floor(sec));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
  }

  function renderPlayback() {
    const t = TRACKS[currentTrack];
    const curSec = (t.durationSec * progressPct) / 100;

    document.querySelectorAll(".js-track-title").forEach((el) => (el.textContent = t.title));
    document.querySelectorAll(".js-track-artist").forEach((el) => (el.textContent = t.artist));
    const cpT = document.getElementById("cp-track-title");
    const cpA = document.getElementById("cp-track-artist");
    if (cpT) cpT.textContent = t.title;
    if (cpA) cpA.textContent = t.artist;

    if (cpCoverArt) cpCoverArt.style.background = t.grad;
    if (cpMiniArt) cpMiniArt.style.background = t.grad;
    if (fullAlbumCard) fullAlbumCard.style.background = t.grad;

    document.querySelectorAll(".js-time-cur").forEach((el) => (el.textContent = fmtTime(curSec)));
    document.querySelectorAll(".js-time-tot").forEach((el) => (el.textContent = fmtTime(t.durationSec)));
    document.querySelectorAll(".js-bar-fill").forEach((el) => (el.style.width = `${progressPct}%`));
    if (cpSeek) cpSeek.value = String(Math.round(progressPct));
    if (mfSeek) mfSeek.value = String(Math.round(progressPct));

    // 同步逐行歌词高亮
    const activeLineIdx = Math.min(t.lyrics.length - 1, Math.floor((progressPct / 100) * t.lyrics.length));
    if (cpLyricLine) cpLyricLine.textContent = t.lyrics[activeLineIdx];
    if (mfLyrics) {
      const lineBtns = mfLyrics.querySelectorAll(".lrc-line");
      lineBtns.forEach((btn, i) => {
        if (t.lyrics[i]) btn.textContent = t.lyrics[i];
        btn.classList.toggle("active", i === activeLineIdx);
      });
    }

    huScreen?.classList.toggle("is-playing", playing);
    const svgPath = playing
      ? '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>'
      : '<path d="M8 5v14l11-7z"/>';
    document.querySelectorAll(".js-play-svg").forEach((svg) => (svg.innerHTML = svgPath));

    if (heroAudioBtn && heroAudioText) {
      heroAudioBtn.setAttribute("data-sound", playing ? "on" : "off");
      morphButtonText(heroAudioBtn, heroAudioText, playing ? "正在试听示范音效" : "开启示范音效试听");
      if (heroAudioIco) {
        heroAudioIco.innerHTML = playing
          ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/>'
          : '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/>';
      }
    }
  }

  function setPlaying(nextPlaying) {
    playing = nextPlaying;
    if (playing) {
      demoAudio.start(() => currentTrack);
      if (!progressTimer) {
        progressTimer = setInterval(() => {
          progressPct = progressPct >= 99 ? 0 : progressPct + 0.38;
          renderPlayback();
        }, 400);
      }
    } else {
      demoAudio.stop();
      if (progressTimer) {
        clearInterval(progressTimer);
        progressTimer = null;
      }
    }
    renderPlayback();
  }

  // 实时频谱 Canvas
  function startWaveLoop() {
    const canvas = document.getElementById("cp-wave-canvas");
    if (!canvas) return;
    const ctx2d = canvas.getContext("2d");
    const bins = new Uint8Array(32);

    function draw() {
      ctx2d.clearRect(0, 0, canvas.width, canvas.height);
      const count = 20;
      const gap = canvas.width / count;
      if (playing && demoAudio.analyser) {
        demoAudio.analyser.getByteFrequencyData(bins);
      }
      for (let i = 0; i < count; i++) {
        const val = playing && demoAudio.analyser ? bins[i % bins.length] / 255 : 0.12;
        const h = Math.max(4, val * (canvas.height - 6));
        const x = i * gap + 3;
        const y = canvas.height - h;
        ctx2d.fillStyle = "rgba(186, 230, 253, 0.72)";
        ctx2d.beginPath();
        ctx2d.roundRect(x, y, gap - 6, h, 3);
        ctx2d.fill();
      }
      if (!reducedMotion) requestAnimationFrame(draw);
    }
    draw();
  }

  /* ===== 7. 视图切换 / 皮肤切换 / 增强模式切换 ===== */
  function switchHeadUnitView(viewName) {
    document.querySelectorAll(".hu-view[data-hu-view]").forEach((el) => {
      el.classList.toggle("active", el.getAttribute("data-hu-view") === viewName);
    });
    const ctrl = segControllers.get("main-view");
    if (ctrl) {
      const target = ctrl.buttons.find((b) => b.getAttribute("data-view") === viewName);
      if (target) ctrl.setActive(target);
    }
    // 切换进入全屏音乐页时重算皮肤分段器指示条宽度
    const skinCtrl = segControllers.get("player-skin");
    if (viewName === "music-full" && skinCtrl) {
      requestAnimationFrame(() => {
        const active = skinCtrl.buttons.find((b) => b.classList.contains("active")) || skinCtrl.buttons[0];
        skinCtrl.moveIndicator(active, true);
      });
    }
  }

  function initViewBindings() {
    const mainSeg = segControllers.get("main-view");
    mainSeg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => switchHeadUnitView(btn.getAttribute("data-view")));
    });

    document.querySelectorAll("[data-jump-view]").forEach((btn) => {
      btn.addEventListener("click", () => switchHeadUnitView(btn.getAttribute("data-jump-view")));
    });

    // 全屏音乐页皮肤切换
    const skinSeg = segControllers.get("player-skin");
    const fullShell = document.getElementById("music-full-shell");
    skinSeg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        skinSeg.setActive(btn);
        if (fullShell) fullShell.setAttribute("data-skin", btn.getAttribute("data-skin") || "vinyl");
      });
    });

    // 播放 / 切歌 / 拖动进度 / 点击歌词跳转
    document.querySelectorAll('[data-action="toggle-play"]').forEach((b) =>
      b.addEventListener("click", () => setPlaying(!playing))
    );
    document.querySelectorAll('[data-action="prev"]').forEach((b) =>
      b.addEventListener("click", () => {
        currentTrack = (currentTrack - 1 + TRACKS.length) % TRACKS.length;
        progressPct = 15;
        renderPlayback();
      })
    );
    document.querySelectorAll('[data-action="next"]').forEach((b) =>
      b.addEventListener("click", () => {
        currentTrack = (currentTrack + 1) % TRACKS.length;
        progressPct = 15;
        renderPlayback();
      })
    );

    heroAudioBtn?.addEventListener("click", () => setPlaying(!playing));

    [cpSeek, mfSeek].forEach((slider) => {
      slider?.addEventListener("input", () => {
        progressPct = Number(slider.value) || 0;
        renderPlayback();
      });
    });

    mfLyrics?.querySelectorAll(".lrc-line").forEach((btn) => {
      btn.addEventListener("click", () => {
        progressPct = Number(btn.getAttribute("data-pct")) || 0;
        renderPlayback();
      });
    });
  }

  /* ===== 8. 主驾头枕导航独立播报演示 ===== */
  function triggerHeadrestDemo() {
    const toast = document.getElementById("headrest-toast");
    const cpBusTag = document.getElementById("cp-nav-bus-tag");
    const diagram = document.getElementById("headrest-diagram");
    const spkHeadrest = document.getElementById("spk-headrest");
    const topBtn = document.getElementById("btn-sim-navi");
    const topText = document.getElementById("btn-sim-navi-text");
    const labBtn = document.getElementById("lab-headrest-btn");
    const labText = document.getElementById("lab-headrest-text");

    demoAudio.playHeadrestChime();

    toast?.classList.add("visible");
    cpBusTag?.classList.add("speaking");
    if (cpBusTag) cpBusTag.textContent = "头枕 bus1 播报中…";
    diagram?.classList.add("active");
    spkHeadrest?.classList.add("speaking");
    morphButtonText(topBtn, topText, "主驾头枕播报中（音乐零中断）");
    morphButtonText(labBtn, labText, "主驾头枕 bus1 独立播报中…");

    if (headrestTimer) clearTimeout(headrestTimer);
    headrestTimer = setTimeout(() => {
      toast?.classList.remove("visible");
      cpBusTag?.classList.remove("speaking");
      if (cpBusTag) cpBusTag.textContent = "头枕 bus1 待命";
      diagram?.classList.remove("active");
      spkHeadrest?.classList.remove("speaking");
      morphButtonText(topBtn, topText, "模拟头枕导航播报");
      morphButtonText(labBtn, labText, "演示头枕独立播报");
    }, 3400);
  }

  document.getElementById("btn-sim-navi")?.addEventListener("click", triggerHeadrestDemo);
  document.getElementById("lab-headrest-btn")?.addEventListener("click", triggerHeadrestDemo);

  /* ===== 9. CarPlay 音乐增强模式切换（EQ 频响曲线 + 声场俯视图 + Web Audio 实时同步） ===== */
  const ENHANCE_PRESETS = {
    raw: {
      line: "M0 55 C60 55 120 55 180 55 C240 55 300 55 360 55",
      area: "M0 110 L0 55 C60 55 120 55 180 55 C240 55 300 55 360 55 L360 110 Z",
      label: "平直未校准 · 仅前排 2.0 立体声直出",
      cabin: "仅激活前排 FL / FR（原生 2.0 立体声）",
      badge: "bus3 · 原生 2.0 直出",
      eqChip: "64-bit EQ · 旁路",
      safChip: "原生 2.0 立体声",
      widget: "原生 2.0 立体声直出",
    },
    eq: {
      line: "M0 39 C55 33 105 61 160 52 C215 44 265 40 310 45 C335 48 350 43 360 41",
      area: "M0 110 L0 39 C55 33 105 61 160 52 C215 44 265 40 310 45 C335 48 350 43 360 41 L360 110 Z",
      label: "64-bit PEQ · 低频补偿 +3dB · 人声清晰度增强",
      cabin: "前排 FL / FC / FR 频响精准校准",
      badge: "bus3 · 64-bit EQ 增强",
      eqChip: "64-bit EQ · 开启",
      safChip: "立体声精准校准",
      widget: "64-bit PEQ 增强",
    },
    saf712: {
      line: "M0 33 C50 24 98 60 155 50 C215 41 258 34 304 41 C332 45 348 38 360 36",
      area: "M0 110 L0 33 C50 24 98 60 155 50 C215 41 258 34 304 41 C332 45 348 38 360 36 L360 110 Z",
      label: "低频下潜 +3.5dB · 人声通透 +2.0dB · SAF 7.1.2 全景声上混",
      cabin: "10 声道 7.1.2 全激活（含天空 + 95Hz LFE）",
      badge: "bus3 · SAF 7.1.2 + EQ",
      eqChip: "64-bit EQ · 开启",
      safChip: "SAF 7.1.2 · bus3",
      widget: "EQ + SAF 7.1.2 (bus3)",
    },
  };

  function initEnhanceControls() {
    const seg = segControllers.get("enhance-mode");
    const linePath = document.getElementById("eq-line-path");
    const areaPath = document.getElementById("eq-area-path");
    const curveLabel = document.getElementById("eq-curve-label");
    const cabinMini = document.getElementById("cabin-mini");
    const cabinCaption = document.getElementById("cabin-caption");
    const huDspBadge = document.getElementById("hu-dsp-badge");
    const cpEqChip = document.getElementById("cp-eq-chip");
    const cpSafChip = document.getElementById("cp-saf-chip");
    const cpWidgetTxt = document.getElementById("cp-widget-enhance-txt");

    seg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        const mode = btn.getAttribute("data-enhance") || "saf712";
        seg.setActive(btn);
        const preset = ENHANCE_PRESETS[mode];
        if (!preset) return;
        linePath?.setAttribute("d", preset.line);
        areaPath?.setAttribute("d", preset.area);
        if (curveLabel) curveLabel.textContent = preset.label;
        cabinMini?.setAttribute("data-mode", mode);
        if (cabinCaption) cabinCaption.textContent = preset.cabin;
        if (huDspBadge) huDspBadge.textContent = preset.badge;
        if (cpEqChip) cpEqChip.textContent = preset.eqChip;
        if (cpSafChip) cpSafChip.textContent = preset.safChip;
        if (cpWidgetTxt) cpWidgetTxt.textContent = preset.widget;
        demoAudio.applyMode(mode);
      });
    });
  }

  /* ===== 10. 实时读取 /api/latest.json ===== */
  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n <= 0) return "";
    if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(2)} MB`;
    if (n >= 1024) return `${Math.round(n / 1024)} KB`;
    return `${n} B`;
  }

  async function loadLatestRelease() {
    try {
      const resp = await fetch("/api/latest.json", { cache: "no-store" });
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const data = await resp.json();
      if (!data || !data.versionName) throw new Error("empty manifest");

      const ver = `v${String(data.versionName).replace(/^v/i, "")}`;
      const sizeBytes = Number(data.size || data.sizeBytes || 0);
      const sizeText = formatBytes(sizeBytes);
      const pubDate = data.publishedAt || "";
      const dlUrl = data.downloadUrl || "";

      const navVer = document.getElementById("nav-version");
      if (navVer) navVer.textContent = ver;
      const metaVer = document.getElementById("meta-ver");
      if (metaVer) metaVer.textContent = `最新版本 ${ver}`;
      const metaSize = document.getElementById("meta-size");
      if (metaSize && sizeText) metaSize.textContent = `全量 ${sizeText}`;
      const metaDate = document.getElementById("meta-date");
      if (metaDate && pubDate) metaDate.textContent = `发布于 ${pubDate}`;

      const heroDl = document.getElementById("hero-download");
      const heroDlLabel = document.getElementById("hero-download-label");
      const navDl = document.getElementById("nav-download");
      const relDl = document.getElementById("rel-download-btn");
      const relDlText = document.getElementById("rel-download-text");

      if (dlUrl) {
        if (heroDl) heroDl.setAttribute("href", dlUrl);
        if (navDl) navDl.setAttribute("href", dlUrl);
        if (relDl) relDl.setAttribute("href", dlUrl);
      }
      if (heroDlLabel) heroDlLabel.textContent = sizeText ? `下载 ${ver} (${sizeText})` : `下载 ${ver}`;
      if (relDlText) relDlText.textContent = sizeText ? `下载 ${ver} APK (${sizeText})` : `下载 ${ver} APK`;

      const relVer = document.getElementById("rel-version");
      if (relVer) relVer.textContent = `${ver} · code ${data.versionCode || ""}`.trim();
      const relDate = document.getElementById("rel-date");
      if (relDate && pubDate) relDate.textContent = pubDate;
      const relTitle = document.getElementById("rel-title");
      if (relTitle) relTitle.textContent = `七天 ${ver} 正式版`;

      const changelogEl = document.getElementById("rel-changelog");
      if (changelogEl) changelogEl.textContent = (data.changelog || "").trim() || "常规优化与稳定性修复。";

      const sha = String(data.sha256 || "").trim();
      const shaRow = document.getElementById("rel-sha-row");
      const shaEl = document.getElementById("rel-sha");
      if (sha && shaRow && shaEl) {
        shaEl.textContent = sha;
        shaRow.hidden = false;
        const copyBtn = document.getElementById("btn-copy-sha");
        const copyText = document.getElementById("btn-copy-sha-text");
        copyBtn?.addEventListener("click", async () => {
          try {
            await navigator.clipboard.writeText(sha);
            morphButtonText(copyBtn, copyText, "✓ 已复制");
            setTimeout(() => morphButtonText(copyBtn, copyText, "复制"), 1800);
          } catch {
            morphButtonText(copyBtn, copyText, "复制失败");
          }
        });
      }

      const patchesEl = document.getElementById("rel-patches");
      if (patchesEl) {
        patchesEl.innerHTML = "";
        const patches = Array.isArray(data.patches) ? data.patches : [];
        if (patches.length === 0) {
          patchesEl.innerHTML = '<li class="patch-empty">当前版本暂无历史差分补丁，客户端将自动走全量下载。</li>';
        } else {
          patches.forEach((p) => {
            const pSize = Number(p.patchSize || p.patchSizeBytes || 0);
            const pText = formatBytes(pSize);
            const savedPct =
              sizeBytes > 0 && pSize > 0
                ? Math.max(1, Math.min(99, Math.round((1 - pSize / sizeBytes) * 100)))
                : 0;
            const fromVer = p.fromVersionName
              ? `v${String(p.fromVersionName).replace(/^v/i, "")}`
              : `code ${p.fromVersionCode}`;
            const li = document.createElement("li");
            li.className = "patch-item";
            li.innerHTML = `<span class="patch-route">${fromVer} → ${ver}</span><span class="patch-meta">${pText}${savedPct ? ` · 省流 ${savedPct}%` : ""}</span>`;
            patchesEl.appendChild(li);
          });
        }
      }
    } catch {
      const relVer = document.getElementById("rel-version");
      if (relVer) relVer.textContent = "开源构建版";
      const changelogEl = document.getElementById("rel-changelog");
      if (changelogEl) changelogEl.textContent = "请前往 GitHub 仓库查看最新版本与发布说明。";
      const patchesEl = document.getElementById("rel-patches");
      if (patchesEl) patchesEl.innerHTML = '<li class="patch-empty">客户端内置 QQPATCH1 自动差分升级支持。</li>';
    }
  }

  /* ===== 启动 ===== */
  attachArcButtons();
  initSegmentedControls();
  initReveals();
  initViewBindings();
  initEnhanceControls();
  renderPlayback();
  startWaveLoop();
  loadLatestRelease();
})();
