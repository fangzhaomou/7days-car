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
        if (w <= 58) return 0.94;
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

  /* ===== 5. 实车交互界面状态管理（纯视觉联动，无合成音效打扰） ===== */
  const TRACKS = [
    {
      title: "晴天",
      artist: "周杰伦 · Apple Music",
      artistAlbum: "周杰伦 › · 叶惠美 ›",
      durationSec: 269,
      lyrics: [
        "故事的小黄花 从出生那年就飘着",
        "童年的荡秋千 随记忆一直晃到现在",
        "刮风这天 我试过握着你手",
        "但偏偏 雨渐渐 大到我看你不见",
        "还要多久 我才能在你身边",
      ],
    },
    {
      title: "江南",
      artist: "林俊杰 · QQ 音乐",
      artistAlbum: "林俊杰 › · 第二天堂 ›",
      durationSec: 267,
      lyrics: [
        "风到这里就是粘 粘住过客的思念",
        "雨到了这里缠成线 缠着我们留恋人世间",
        "圈圈圆圆圈圈 天天年年天天的我",
        "深深看你的脸 生气的温柔 埋怨的温柔的脸",
        "不懂爱恨情仇煎熬的我们 都以为相爱就像风云的善变",
      ],
    },
    {
      title: "夜曲",
      artist: "周杰伦 · 无线 CarPlay",
      artistAlbum: "周杰伦 › · 十一月的萧邦 ›",
      durationSec: 226,
      lyrics: [
        "一群嗜血的蚂蚁 被腐肉所吸引",
        "我面无表情 看孤独的风景",
        "为你弹奏肖邦的夜曲 纪念我死去的爱情",
        "跟夜风一样的声音 心碎的很好听",
        "手在键盘敲很轻 我给的思念很小心",
      ],
    },
  ];

  let currentTrack = 0;
  let progressPct = 36;
  let playing = true;
  let likedSet = new Set([0]);
  let carPlayAudioSource = true;
  let progressTimer = null;
  let headrestTimer = null;

  const huScreen = document.getElementById("hu-screen");
  const huDisplay = document.getElementById("hu-display");
  const iosCarPlay = document.getElementById("ios-carplay");
  const sliders = [
    document.getElementById("cp-seek"),
    document.getElementById("map-seek"),
    document.getElementById("mf-seek"),
    document.getElementById("vinyl-seek"),
  ].filter(Boolean);

  function fmtTime(sec) {
    const s = Math.max(0, Math.floor(sec));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
  }

  function renderPlayback() {
    const t = TRACKS[currentTrack];
    const prevIdx = (currentTrack - 1 + TRACKS.length) % TRACKS.length;
    const nextIdx = (currentTrack + 1) % TRACKS.length;
    const curSec = (t.durationSec * progressPct) / 100;

    document.querySelectorAll(".js-track-title").forEach((el) => (el.textContent = t.title));
    document.querySelectorAll(".js-track-artist").forEach((el) => (el.textContent = t.artist));
    document.querySelectorAll(".js-track-artist-album").forEach((el) => (el.textContent = t.artistAlbum));

    document.querySelectorAll(".js-art-cover").forEach((el) => el.setAttribute("data-track", String(currentTrack)));
    document.querySelectorAll(".js-art-prev").forEach((el) => el.setAttribute("data-track", String(prevIdx)));
    document.querySelectorAll(".js-art-next").forEach((el) => el.setAttribute("data-track", String(nextIdx)));

    document.querySelectorAll(".js-time-cur").forEach((el) => (el.textContent = fmtTime(curSec)));
    document.querySelectorAll(".js-time-tot").forEach((el) => (el.textContent = fmtTime(t.durationSec)));
    document.querySelectorAll(".js-bar-fill").forEach((el) => (el.style.width = `${progressPct}%`));
    sliders.forEach((s) => (s.value = String(Math.round(progressPct))));

    // 同步全屏与三栏歌词高亮
    const activeLineIdx = Math.min(t.lyrics.length - 1, Math.floor((progressPct / 100) * t.lyrics.length));
    document.querySelectorAll("#mf-lyrics .lrc-line, .js-compact-lyrics .sp-lrc").forEach((btn, idx) => {
      const lineIndex = idx % t.lyrics.length;
      if (t.lyrics[lineIndex]) btn.textContent = t.lyrics[lineIndex];
      btn.classList.toggle("active", lineIndex === activeLineIdx);
    });

    // 播放 / 暂停与黑胶唱臂状态
    huScreen?.classList.toggle("is-playing", playing);
    const svgPath = playing
      ? '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>'
      : '<path d="M8 5v14l11-7z"/>';
    document.querySelectorAll(".js-play-svg").forEach((svg) => (svg.innerHTML = svgPath));

    // 红心喜欢状态
    const isLiked = likedSet.has(currentTrack);
    document.querySelectorAll(".js-like-btn").forEach((btn) => btn.classList.toggle("liked", isLiked));
  }

  function startProgressLoop() {
    if (progressTimer) clearInterval(progressTimer);
    if (!playing || reducedMotion) return;
    progressTimer = setInterval(() => {
      progressPct = progressPct >= 99 ? 0 : progressPct + 0.3;
      renderPlayback();
    }, 600);
  }

  function setPlaying(nextPlaying) {
    playing = nextPlaying;
    if (playing) {
      startProgressLoop();
    } else if (progressTimer) {
      clearInterval(progressTimer);
      progressTimer = null;
    }
    renderPlayback();
  }

  /* ===== 6. 车机视图、昼夜外观、CarPlay 分屏与播放页皮肤切换 ===== */
  function switchHeadUnitView(viewName) {
    document.querySelectorAll(".hu-view[data-hu-view]").forEach((el) => {
      el.classList.toggle("active", el.getAttribute("data-hu-view") === viewName);
    });
    const ctrl = segControllers.get("main-view");
    if (ctrl) {
      const target = ctrl.buttons.find((b) => b.getAttribute("data-view") === viewName);
      if (target) ctrl.setActive(target);
    }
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

    // 真实昼夜外观联动（深色 / 昼间纯白）
    const themeSeg = segControllers.get("hu-theme");
    themeSeg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        themeSeg.setActive(btn);
        huDisplay?.setAttribute("data-appearance", btn.getAttribute("data-appearance") || "dark");
      });
    });

    document.querySelectorAll("[data-jump-view]").forEach((btn) => {
      btn.addEventListener("click", () => switchHeadUnitView(btn.getAttribute("data-jump-view")));
    });

    document.querySelectorAll("[data-scroll-to]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = document.querySelector(btn.getAttribute("data-scroll-to"));
        target?.scrollIntoView({ behavior: reducedMotion ? "auto" : "smooth", block: "start" });
      });
    });

    // 左侧 1/3 融合音乐区「专辑 / 歌词」切换胶囊
    document.querySelectorAll(".soda-pane").forEach((pane) => {
      const capBtns = pane.querySelectorAll(".sp-cap-btn[data-soda-mode]");
      capBtns.forEach((btn) => {
        btn.addEventListener("click", () => {
          const mode = btn.getAttribute("data-soda-mode") || "album";
          pane.setAttribute("data-mode", mode);
          capBtns.forEach((b) => b.classList.toggle("active", b === btn));
        });
      });
    });

    // CarPlay 音源 / 本地 QQ 音乐微标切换演示
    const sourceBtn = document.getElementById("btn-toggle-audio-source");
    const sourcePill = document.getElementById("cp-source-pill");
    sourceBtn?.addEventListener("click", () => {
      carPlayAudioSource = !carPlayAudioSource;
      if (sourcePill) sourcePill.textContent = carPlayAudioSource ? "CarPlay 音乐" : "AI00";
      sourceBtn.textContent = carPlayAudioSource ? "切回 QQ 音乐" : "切回 CarPlay";
    });

    // Apple CarPlay 左侧 Dock 与主屏键：Dashboard 分屏 ↔ 全屏导航切换
    const toggleCarPlayLayout = (forceMode) => {
      if (!iosCarPlay) return;
      const cur = iosCarPlay.getAttribute("data-cp-layout") || "dash";
      const next = forceMode || (cur === "dash" ? "fullmap" : "dash");
      iosCarPlay.setAttribute("data-cp-layout", next);
    };
    document.getElementById("ios-cp-homebtn")?.addEventListener("click", () => toggleCarPlayLayout());
    document.getElementById("btn-cp-dash-toggle")?.addEventListener("click", () => toggleCarPlayLayout());
    document.querySelectorAll("[data-cp-mode]").forEach((btn) => {
      btn.addEventListener("click", () => toggleCarPlayLayout(btn.getAttribute("data-cp-mode")));
    });

    // 全屏音乐页 3 套真实皮肤切换
    const skinSeg = segControllers.get("player-skin");
    const fullShell = document.getElementById("music-full-shell");
    skinSeg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        skinSeg.setActive(btn);
        if (fullShell) fullShell.setAttribute("data-skin", btn.getAttribute("data-skin") || "soda");
      });
    });

    // 播放 / 切歌 / 喜欢 / 拖动进度 / 点击歌词跳转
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
    document.querySelectorAll(".js-like-btn").forEach((b) =>
      b.addEventListener("click", () => {
        if (likedSet.has(currentTrack)) likedSet.delete(currentTrack);
        else likedSet.add(currentTrack);
        renderPlayback();
      })
    );

    sliders.forEach((slider) => {
      slider.addEventListener("input", () => {
        progressPct = Number(slider.value) || 0;
        renderPlayback();
      });
    });

    document.querySelectorAll("#mf-lyrics .lrc-line, .js-compact-lyrics .sp-lrc").forEach((btn) => {
      btn.addEventListener("click", () => {
        progressPct = Number(btn.getAttribute("data-pct")) || 0;
        renderPlayback();
      });
    });
  }

  /* ===== 7. 主驾头枕导航路由视觉演示（纯视觉高亮，无合成提示音） ===== */
  function triggerHeadrestDemo() {
    const toast = document.getElementById("headrest-toast");
    const diagram = document.getElementById("headrest-diagram");
    const spkHeadrest = document.getElementById("spk-headrest");
    const labBtn = document.getElementById("lab-headrest-btn");
    const labText = document.getElementById("lab-headrest-text");

    toast?.classList.add("visible");
    diagram?.classList.add("active");
    spkHeadrest?.classList.add("speaking");
    morphButtonText(labBtn, labText, "主驾头枕 bus1 独立播报中…");

    if (headrestTimer) clearTimeout(headrestTimer);
    headrestTimer = setTimeout(() => {
      toast?.classList.remove("visible");
      diagram?.classList.remove("active");
      spkHeadrest?.classList.remove("speaking");
      morphButtonText(labBtn, labText, "演示头枕路由链路");
    }, 3200);
  }

  document.getElementById("lab-headrest-btn")?.addEventListener("click", triggerHeadrestDemo);

  /* ===== 8. CarPlay 音乐增强模式切换（EQ 曲线 + 声场俯视图 + 实车微标同步） ===== */
  const ENHANCE_PRESETS = {
    raw: {
      line: "M0 55 C60 55 120 55 180 55 C240 55 300 55 360 55",
      area: "M0 110 L0 55 C60 55 120 55 180 55 C240 55 300 55 360 55 L360 110 Z",
      label: "平直未校准 · 仅前排 2.0 立体声直出",
      cabin: "仅激活前排 FL / FR（原生 2.0 立体声）",
      eqChip: "EQ·原声",
      safChip: "原声直通",
    },
    eq: {
      line: "M0 39 C55 33 105 61 160 52 C215 44 265 40 310 45 C335 48 350 43 360 41",
      area: "M0 110 L0 39 C55 33 105 61 160 52 C215 44 265 40 310 45 C335 48 350 43 360 41 L360 110 Z",
      label: "64-bit PEQ · 低频补偿 +3dB · 人声清晰度增强",
      cabin: "前排 FL / FC / FR 频响精准校准",
      eqChip: "EQ·车舱防闷",
      safChip: "立体声校准",
    },
    saf712: {
      line: "M0 33 C50 24 98 60 155 50 C215 41 258 34 304 41 C332 45 348 38 360 36",
      area: "M0 110 L0 33 C50 24 98 60 155 50 C215 41 258 34 304 41 C332 45 348 38 360 36 L360 110 Z",
      label: "低频下潜 +3.5dB · 人声通透 +2.0dB · SAF 7.1.2 全景声上混",
      cabin: "10 声道 7.1.2 全激活（含天空 + 95Hz LFE）",
      eqChip: "EQ·车舱防闷",
      safChip: "SAF·7.1.2",
    },
  };

  function initEnhanceControls() {
    const seg = segControllers.get("enhance-mode");
    const linePath = document.getElementById("eq-line-path");
    const areaPath = document.getElementById("eq-area-path");
    const curveLabel = document.getElementById("eq-curve-label");
    const cabinMini = document.getElementById("cabin-mini");
    const cabinCaption = document.getElementById("cabin-caption");
    const cpEqChip = document.getElementById("cp-eq-chip");
    const cpSafChip = document.getElementById("cp-saf-chip");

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
        if (cpEqChip) cpEqChip.textContent = preset.eqChip;
        if (cpSafChip) cpSafChip.textContent = preset.safChip;
      });
    });
  }

  /* ===== 9. 实时读取 /api/latest.json ===== */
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
  startProgressLoop();
  loadLatestRelease();
})();
