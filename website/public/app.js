(() => {
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const finePointer = window.matchMedia("(hover: hover) and (pointer: fine)").matches;
  const SPRING =
    "linear(0, 0.0213, 0.0739, 0.1443, 0.2235, 0.305, 0.3849, 0.4606, 0.5305, 0.594, 0.6508, 0.7011, 0.7452, 0.7836, 0.8168, 0.8454, 0.8699, 0.8907, 0.9084, 0.9234, 0.9361, 0.9467, 0.9557, 0.9632, 0.9694, 0.9747, 0.979, 0.9826, 0.9857, 0.9882, 0.9902, 0.992, 0.9934, 0.9946, 0.9955, 0.9963, 1)";
  const EASE_OUT = "cubic-bezier(0.23, 1, 0.32, 1)";

  /* ===== 1. Arc UI Morphing 按钮宽度弹簧 ===== */
  function morphButtonText(buttonEl, textEl, nextText) {
    if (!buttonEl || !textEl || textEl.textContent === nextText) return;
    const slot = buttonEl.querySelector(".arc-morph-slot");
    if (reducedMotion || !slot || typeof slot.animate !== "function") {
      textEl.textContent = nextText;
      return;
    }
    const prevW = slot.getBoundingClientRect().width;
    textEl.textContent = nextText;
    const nextW = slot.getBoundingClientRect().width;
    if (Math.abs(nextW - prevW) > 0.5) {
      slot.animate([{ width: `${prevW}px` }, { width: `${nextW}px` }], { duration: 240, easing: SPRING });
    }
    textEl.animate(
      [{ opacity: 0, transform: "translate3d(0,4px,0)" }, { opacity: 1, transform: "translate3d(0,0,0)" }],
      { duration: 180, easing: EASE_OUT }
    );
  }

  /* ===== 2. 顶部极细阅读进度光丝（被动 scroll + rAF 合并 + 纯 GPU scaleX） ===== */
  function initScrollLine() {
    const line = document.getElementById("scroll-line");
    if (!line || reducedMotion) return;
    let ticking = false;
    const update = () => {
      ticking = false;
      const max = document.documentElement.scrollHeight - window.innerHeight;
      const pct = max > 0 ? Math.min(1, Math.max(0, window.scrollY / max)) : 0;
      line.style.transform = `scaleX(${pct.toFixed(4)})`;
    };
    window.addEventListener(
      "scroll",
      () => {
        if (!ticking) {
          ticking = true;
          requestAnimationFrame(update);
        }
      },
      { passive: true }
    );
  }

  /* ===== 3. 卡片局部 GPU 聚光灯（仅细指针，仅写独立子层 transform，零父级 CSS 变量重算） ===== */
  function initSpotlights() {
    if (!finePointer || reducedMotion) return;
    document.querySelectorAll(".spotlight-card").forEach((card) => {
      const spot = card.querySelector(".card-spot");
      if (!spot) return;
      let rect = null;
      card.addEventListener("pointerenter", () => {
        rect = card.getBoundingClientRect();
      });
      card.addEventListener(
        "pointermove",
        (e) => {
          if (!rect) rect = card.getBoundingClientRect();
          const x = e.clientX - rect.left;
          const y = e.clientY - rect.top;
          spot.style.transform = `translate3d(${x}px,${y}px,0)`;
        },
        { passive: true }
      );
      card.addEventListener("pointerleave", () => {
        rect = null;
      });
    });
  }

  /* ===== 4. Arc UI 弹簧滑行分段器 ===== */
  const segControllers = new Map();

  function initSegmentedControls() {
    document.querySelectorAll(".arc-segmented[data-segmented]").forEach((root) => {
      const key = root.getAttribute("data-segmented");
      const indicator = root.querySelector(".arc-seg-indicator");
      const buttons = Array.from(root.querySelectorAll(".arc-seg-btn"));
      if (!indicator || !buttons.length) return;

      const moveIndicator = (btn, instant = false) => {
        const left = btn.offsetLeft;
        const width = btn.offsetWidth;
        if (instant || reducedMotion) {
          const prev = indicator.style.transition;
          indicator.style.transition = "none";
          indicator.style.transform = `translate3d(${left}px,0,0)`;
          indicator.style.width = `${width}px`;
          void indicator.offsetWidth;
          indicator.style.transition = prev;
        } else {
          indicator.style.transform = `translate3d(${left}px,0,0)`;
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

  /* ===== 5. 滚屏入场编排 ===== */
  function initReveals() {
    const els = document.querySelectorAll(".reveal");
    if (reducedMotion || typeof IntersectionObserver === "undefined") {
      els.forEach((el) => el.classList.add("in-view"));
      return;
    }
    const io = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            entry.target.classList.add("in-view");
            io.unobserve(entry.target);
          }
        }
      },
      { threshold: 0.06, rootMargin: "0px 0px -24px 0px" }
    );
    els.forEach((el) => io.observe(el));
  }

  /* ===== 6. 实车交互界面状态（精准局部更新 + 视口/后台自动休眠，0 空转 CPU） ===== */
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
  let cockpitInView = false;
  let progressTimer = null;
  let lastActiveLyricIdx = -1;

  // 缓存 DOM 引用，避免播放期间反复 querySelectorAll
  const huScreen = document.getElementById("hu-screen");
  const huDisplay = document.getElementById("hu-display");
  const iosCarPlay = document.getElementById("ios-carplay");
  const railBtnMap = document.getElementById("rail-btn-map");
  const railBtnCp = document.getElementById("rail-btn-cp");
  const btnCpDashToggle = document.getElementById("btn-cp-dash-toggle");
  const paneCarplay = document.querySelector(".pane-carplay");
  const paneAmap = document.querySelector(".pane-amap");
  const viewTri = document.querySelector('.hu-view[data-hu-view="tri-desktop"]');
  const viewFull = document.querySelector('.hu-view[data-hu-view="music-full"]');
  const sourcePill = document.getElementById("cp-source-pill");
  const sourceBtn = document.getElementById("btn-toggle-audio-source");

  const trackTitles = Array.from(document.querySelectorAll(".js-track-title"));
  const trackArtists = Array.from(document.querySelectorAll(".js-track-artist"));
  const trackArtistAlbums = Array.from(document.querySelectorAll(".js-track-artist-album"));
  const artCovers = Array.from(document.querySelectorAll(".js-art-cover"));
  const artPrevs = Array.from(document.querySelectorAll(".js-art-prev"));
  const artNexts = Array.from(document.querySelectorAll(".js-art-next"));
  const timeCurs = Array.from(document.querySelectorAll(".js-time-cur"));
  const timeTots = Array.from(document.querySelectorAll(".js-time-tot"));
  const barFills = Array.from(document.querySelectorAll(".js-bar-fill"));
  const playSvgs = Array.from(document.querySelectorAll(".js-play-svg"));
  const likeBtns = Array.from(document.querySelectorAll(".js-like-btn"));
  const lyricBtns = Array.from(document.querySelectorAll("#mf-lyrics .lrc-line, .js-compact-lyrics .sp-lrc"));
  const sliders = [
    document.getElementById("cp-seek"),
    document.getElementById("mf-seek"),
    document.getElementById("vinyl-seek"),
  ].filter(Boolean);

  function fmtTime(sec) {
    const s = Math.max(0, Math.floor(sec));
    return `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
  }

  function renderTrackMeta() {
    const t = TRACKS[currentTrack];
    const prevIdx = (currentTrack - 1 + TRACKS.length) % TRACKS.length;
    const nextIdx = (currentTrack + 1) % TRACKS.length;

    trackTitles.forEach((el) => (el.textContent = t.title));
    trackArtists.forEach((el) => (el.textContent = t.artist));
    trackArtistAlbums.forEach((el) => (el.textContent = t.artistAlbum));
    artCovers.forEach((el) => el.setAttribute("data-track", String(currentTrack)));
    artPrevs.forEach((el) => el.setAttribute("data-track", String(prevIdx)));
    artNexts.forEach((el) => el.setAttribute("data-track", String(nextIdx)));
    timeTots.forEach((el) => (el.textContent = fmtTime(t.durationSec)));

    lyricBtns.forEach((btn, idx) => {
      const line = t.lyrics[idx % t.lyrics.length];
      if (line) btn.textContent = line;
    });
    lastActiveLyricIdx = -1;
    renderLikes();
    renderProgress();
  }

  function renderProgress() {
    const t = TRACKS[currentTrack];
    const curText = fmtTime((t.durationSec * progressPct) / 100);
    const rounded = String(Math.round(progressPct));
    const scaleX = (progressPct / 100).toFixed(4);

    timeCurs.forEach((el) => (el.textContent = curText));
    barFills.forEach((el) => (el.style.transform = `scaleX(${scaleX})`));
    sliders.forEach((s) => (s.value = rounded));

    const activeIdx = Math.min(t.lyrics.length - 1, Math.floor((progressPct / 100) * t.lyrics.length));
    if (activeIdx !== lastActiveLyricIdx) {
      lastActiveLyricIdx = activeIdx;
      lyricBtns.forEach((btn, idx) => {
        btn.classList.toggle("active", idx % t.lyrics.length === activeIdx);
      });
    }
  }

  function renderPlayState() {
    huScreen?.classList.toggle("is-playing", playing && cockpitInView);
    const svgPath = playing ? '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>' : '<path d="M8 5v14l11-7z"/>';
    playSvgs.forEach((svg) => (svg.innerHTML = svgPath));
  }

  function renderLikes() {
    const liked = likedSet.has(currentTrack);
    likeBtns.forEach((btn) => btn.classList.toggle("liked", liked));
  }

  function syncAudioSourcePills() {
    if (!sourcePill || !sourceBtn) return;
    if (carPlayAudioSource) {
      sourcePill.textContent = "CarPlay 音乐";
      sourcePill.className = "tiny-pill tiny-pill-source";
      sourceBtn.textContent = "切回 QQ 音乐";
      sourceBtn.hidden = false;
    } else {
      sourcePill.textContent = "AI00";
      sourcePill.className = "tiny-pill tiny-pill-gold";
      sourceBtn.textContent = "切回 CarPlay";
      sourceBtn.hidden = false;
    }
  }

  function syncTimerState() {
    const shouldTick = playing && cockpitInView && !document.hidden && !reducedMotion;
    if (shouldTick && !progressTimer) {
      progressTimer = setInterval(() => {
        progressPct = progressPct >= 99 ? 0 : progressPct + 0.4;
        renderProgress();
      }, 1000);
    } else if (!shouldTick && progressTimer) {
      clearInterval(progressTimer);
      progressTimer = null;
    }
    huScreen?.classList.toggle("is-playing", playing && cockpitInView && !document.hidden);
  }

  function initCockpitVisibility() {
    const target = document.getElementById("live-cockpit");
    if (!target || typeof IntersectionObserver === "undefined") {
      cockpitInView = true;
      syncTimerState();
      return;
    }
    new IntersectionObserver(
      (entries) => {
        cockpitInView = entries[0]?.isIntersecting ?? false;
        syncTimerState();
      },
      { threshold: 0.05 }
    ).observe(target);

    document.addEventListener("visibilitychange", syncTimerState);
  }

  /* ===== 7. 视图与交互绑定（共享三栏局部热切） ===== */
  function switchHeadUnitView(viewName) {
    const isFull = viewName === "music-full";
    viewTri?.classList.toggle("active", !isFull);
    viewFull?.classList.toggle("active", isFull);

    if (!isFull) {
      const isMap = viewName === "map-split";
      paneCarplay?.classList.toggle("active", !isMap);
      paneAmap?.classList.toggle("active", isMap);
      railBtnMap?.classList.toggle("active", isMap);
      railBtnCp?.classList.toggle("active", !isMap);
      if (btnCpDashToggle) btnCpDashToggle.style.display = isMap ? "none" : "";
      carPlayAudioSource = !isMap;
      syncAudioSourcePills();
    }

    const ctrl = segControllers.get("main-view");
    const target = ctrl?.buttons.find((b) => b.getAttribute("data-view") === viewName);
    if (target) ctrl.setActive(target);

    const skinCtrl = segControllers.get("player-skin");
    if (isFull && skinCtrl) {
      requestAnimationFrame(() => {
        const active = skinCtrl.buttons.find((b) => b.classList.contains("active")) || skinCtrl.buttons[0];
        skinCtrl.moveIndicator(active, true);
      });
    }
  }

  function initViewBindings() {
    segControllers.get("main-view")?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => switchHeadUnitView(btn.getAttribute("data-view")));
    });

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
        document.querySelector(btn.getAttribute("data-scroll-to"))?.scrollIntoView({
          behavior: reducedMotion ? "auto" : "smooth",
          block: "start",
        });
      });
    });

    const sodaPane = document.getElementById("soda-pane");
    const capBtns = sodaPane ? Array.from(sodaPane.querySelectorAll(".sp-cap-btn[data-soda-mode]")) : [];
    capBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        sodaPane.setAttribute("data-mode", btn.getAttribute("data-soda-mode") || "album");
        capBtns.forEach((b) => b.classList.toggle("active", b === btn));
      });
    });

    sourceBtn?.addEventListener("click", () => {
      carPlayAudioSource = !carPlayAudioSource;
      syncAudioSourcePills();
    });

    const toggleCarPlayLayout = (forceMode) => {
      if (!iosCarPlay) return;
      const next = forceMode || (iosCarPlay.getAttribute("data-cp-layout") === "dash" ? "fullmap" : "dash");
      iosCarPlay.setAttribute("data-cp-layout", next);
    };
    document.getElementById("ios-cp-homebtn")?.addEventListener("click", () => toggleCarPlayLayout());
    btnCpDashToggle?.addEventListener("click", () => toggleCarPlayLayout());
    document.querySelectorAll("[data-cp-mode]").forEach((btn) => {
      btn.addEventListener("click", () => toggleCarPlayLayout(btn.getAttribute("data-cp-mode")));
    });

    const skinSeg = segControllers.get("player-skin");
    const fullShell = document.getElementById("music-full-shell");
    skinSeg?.buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        skinSeg.setActive(btn);
        fullShell?.setAttribute("data-skin", btn.getAttribute("data-skin") || "soda");
      });
    });

    document.querySelectorAll('[data-action="toggle-play"]').forEach((b) =>
      b.addEventListener("click", () => {
        playing = !playing;
        renderPlayState();
        syncTimerState();
      })
    );
    document.querySelectorAll('[data-action="prev"]').forEach((b) =>
      b.addEventListener("click", () => {
        currentTrack = (currentTrack - 1 + TRACKS.length) % TRACKS.length;
        progressPct = 15;
        renderTrackMeta();
      })
    );
    document.querySelectorAll('[data-action="next"]').forEach((b) =>
      b.addEventListener("click", () => {
        currentTrack = (currentTrack + 1) % TRACKS.length;
        progressPct = 15;
        renderTrackMeta();
      })
    );
    likeBtns.forEach((b) =>
      b.addEventListener("click", () => {
        if (likedSet.has(currentTrack)) likedSet.delete(currentTrack);
        else likedSet.add(currentTrack);
        renderLikes();
      })
    );
    sliders.forEach((slider) => {
      slider.addEventListener("input", () => {
        progressPct = Number(slider.value) || 0;
        renderProgress();
      });
    });
    lyricBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        progressPct = Number(btn.getAttribute("data-pct")) || 0;
        renderProgress();
      });
    });
  }

  /* ===== 8. CarPlay 音乐增强模式切换 ===== */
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

  /* ===== 9. 零瀑布版本水合（优先直读边缘 SSR 内联数据，仅本地兜底 fetch） ===== */
  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n <= 0) return "";
    if (n >= 1048576) return `${(n / 1048576).toFixed(2)} MB`;
    if (n >= 1024) return `${Math.round(n / 1024)} KB`;
    return `${n} B`;
  }

  function bindCopySha(sha) {
    const copyBtn = document.getElementById("btn-copy-sha");
    const copyText = document.getElementById("btn-copy-sha-text");
    if (!sha || !copyBtn || copyBtn.dataset.bound) return;
    copyBtn.dataset.bound = "1";
    copyBtn.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(sha);
        morphButtonText(copyBtn, copyText, "✓ 已复制");
        setTimeout(() => morphButtonText(copyBtn, copyText, "复制"), 1800);
      } catch {
        morphButtonText(copyBtn, copyText, "复制失败");
      }
    });
  }

  function applyReleaseData(data) {
    if (!data || !data.versionName) return;
    const ver = `v${String(data.versionName).replace(/^v/i, "")}`;
    const sizeText = formatBytes(data.size || data.sizeBytes || 0);
    const pubDate = data.publishedAt || "";
    const dlUrl = data.downloadUrl || "";

    const setText = (id, val) => {
      const el = document.getElementById(id);
      if (el && val) el.textContent = val;
    };
    setText("nav-version", ver);
    setText("meta-ver", `最新版本 ${ver}`);
    if (sizeText) setText("meta-size", `全量 ${sizeText}`);
    if (pubDate) setText("meta-date", `发布于 ${pubDate}`);
    setText("hero-download-label", sizeText ? `下载 ${ver} (${sizeText})` : `下载 ${ver}`);
    setText("rel-download-text", sizeText ? `下载 ${ver} APK (${sizeText})` : `下载 ${ver} APK`);
    setText("rel-version", `${ver} · code ${data.versionCode || ""}`.trim());
    if (pubDate) setText("rel-date", pubDate);
    setText("rel-title", `七天 ${ver} 正式版`);
    setText("rel-changelog", (data.changelog || "").trim() || "常规优化与稳定性修复。");

    if (dlUrl) {
      ["hero-download", "nav-download", "rel-download-btn"].forEach((id) => {
        document.getElementById(id)?.setAttribute("href", dlUrl);
      });
    }
    const sha = String(data.sha256 || "").trim();
    const shaRow = document.getElementById("rel-sha-row");
    if (sha && shaRow) {
      setText("rel-sha", sha);
      shaRow.hidden = false;
      bindCopySha(sha);
    }
  }

  async function hydrateRelease() {
    const ssrNode = document.getElementById("__RELEASE__");
    if (ssrNode && ssrNode.textContent) {
      try {
        const ssrData = JSON.parse(ssrNode.textContent);
        bindCopySha(String(ssrData.sha256 || "").trim());
        return;
      } catch {
        /* 兜底客户端拉取 */
      }
    }
    try {
      const resp = await fetch("/api/latest.json", { cache: "no-store" });
      if (!resp.ok) throw new Error(String(resp.status));
      applyReleaseData(await resp.json());
    } catch {
      const relVer = document.getElementById("rel-version");
      if (relVer && relVer.textContent.includes("读取")) relVer.textContent = "开源构建版";
      const changelogEl = document.getElementById("rel-changelog");
      if (changelogEl && changelogEl.textContent.includes("读取")) {
        changelogEl.textContent = "请前往 GitHub 仓库查看最新版本与发布说明。";
      }
    }
  }

  /* ===== 启动 ===== */
  initScrollLine();
  initSpotlights();
  initSegmentedControls();
  initReveals();
  initViewBindings();
  initEnhanceControls();
  renderTrackMeta();
  renderPlayState();
  initCockpitVisibility();
  hydrateRelease();
})();
