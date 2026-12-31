(() => {
  const TRACKS = [
    {
      title: "晴天 · 臻品母带",
      artist: "7.1.2 离散全景声 · bus3 独占总线",
      time: "01:42",
      pct: 38,
    },
    {
      title: "江南 · 空间音频",
      artist: "iAP2-over-Wi-Fi · CarPlay 封面实时同步",
      time: "02:15",
      pct: 54,
    },
    {
      title: "夜曲 · Hi-Res 96kHz",
      artist: "64-bit PEQ · 智能曲风 Auto-EQ",
      time: "01:08",
      pct: 29,
    },
  ];

  const MODE_LABELS = {
    map: "方案 B1 · 原车真地图融合",
    carplay: "无线 CarPlay · 60fps 硬件圆角",
    spatial: "座舱全景声 · 7.1.2 离散点测",
  };

  // 1. 三栏座舱主舞台切换
  const railBtns = document.querySelectorAll(".ck-rail-btn[data-stage]");
  const panels = document.querySelectorAll(".stage-panel[data-panel]");
  const modePill = document.getElementById("cockpit-mode-pill");

  railBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      const stage = btn.getAttribute("data-stage");
      railBtns.forEach((b) => {
        const on = b === btn;
        b.classList.toggle("active", on);
        b.setAttribute("aria-pressed", String(on));
      });
      panels.forEach((p) => {
        p.classList.toggle("active", p.getAttribute("data-panel") === stage);
      });
      if (modePill && stage && MODE_LABELS[stage]) {
        modePill.textContent = MODE_LABELS[stage];
      }
    });
  });

  // 2. 左侧音乐卡片切歌与播放/暂停互动
  let trackIdx = 0;
  let playing = true;
  const titleEl = document.getElementById("ck-track-title");
  const artistEl = document.getElementById("ck-track-artist");
  const timeEl = document.getElementById("ck-time-cur");
  const fillEl = document.getElementById("ck-progress-fill");
  const barsEl = document.getElementById("ck-eq-bars");
  const playIco = document.getElementById("ck-play-ico");

  function renderTrack() {
    const t = TRACKS[trackIdx];
    if (titleEl) titleEl.textContent = t.title;
    if (artistEl) artistEl.textContent = t.artist;
    if (timeEl) timeEl.textContent = t.time;
    if (fillEl) fillEl.style.width = `${t.pct}%`;
  }

  document.getElementById("ck-prev")?.addEventListener("click", () => {
    trackIdx = (trackIdx - 1 + TRACKS.length) % TRACKS.length;
    renderTrack();
  });

  document.getElementById("ck-next")?.addEventListener("click", () => {
    trackIdx = (trackIdx + 1) % TRACKS.length;
    renderTrack();
  });

  document.getElementById("ck-play")?.addEventListener("click", () => {
    playing = !playing;
    barsEl?.classList.toggle("paused", !playing);
    if (playIco) {
      playIco.innerHTML = playing
        ? '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>'
        : '<path d="M8 5v14l11-7z"/>';
    }
  });

  // 3. 7.1.2 扬声器俯视点测交互
  const spkBtns = document.querySelectorAll(".spk[data-spk]");
  const readoutEl = document.getElementById("spatial-readout");
  spkBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      spkBtns.forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      if (readoutEl) {
        readoutEl.textContent = `当前已选：${btn.getAttribute("data-spk")}`;
      }
    });
  });

  // 4. 格式化字节
  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n <= 0) return "";
    if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(2)} MB`;
    if (n >= 1024) return `${Math.round(n / 1024)} KB`;
    return `${n} B`;
  }

  // 5. 动态拉取同源 /api/latest.json（由 Worker 直读 R2，零跨域、零私人域名硬编码）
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
      if (heroDlLabel) {
        heroDlLabel.textContent = sizeText ? `下载 ${ver} (${sizeText})` : `下载 ${ver}`;
      }
      if (relDlText) {
        relDlText.textContent = sizeText ? `下载 ${ver} APK (${sizeText})` : `下载 ${ver} APK`;
      }

      const relVer = document.getElementById("rel-version");
      if (relVer) relVer.textContent = `${ver} · code ${data.versionCode || ""}`.trim();
      const relDate = document.getElementById("rel-date");
      if (relDate && pubDate) relDate.textContent = pubDate;
      const relTitle = document.getElementById("rel-title");
      if (relTitle) relTitle.textContent = `七天 ${ver} 正式版`;

      const changelogEl = document.getElementById("rel-changelog");
      if (changelogEl) {
        changelogEl.textContent = (data.changelog || "").trim() || "常规体验优化与稳定性修复。";
      }

      const sha = String(data.sha256 || "").trim();
      const shaRow = document.getElementById("rel-sha-row");
      const shaEl = document.getElementById("rel-sha");
      if (sha && shaRow && shaEl) {
        shaEl.textContent = sha;
        shaRow.hidden = false;
        const copyBtn = document.getElementById("btn-copy-sha");
        copyBtn?.addEventListener("click", async () => {
          try {
            await navigator.clipboard.writeText(sha);
            copyBtn.textContent = "已复制";
            setTimeout(() => {
              copyBtn.textContent = "复制";
            }, 1800);
          } catch {
            copyBtn.textContent = "复制失败";
          }
        });
      }

      const patchesEl = document.getElementById("rel-patches");
      if (patchesEl) {
        patchesEl.innerHTML = "";
        const patches = Array.isArray(data.patches) ? data.patches : [];
        if (patches.length === 0) {
          patchesEl.innerHTML = '<li class="patch-empty">当前版本暂无历史差分补丁，客户端将自动走全量高速下载。</li>';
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
      if (relVer) relVer.textContent = "开源发布版";
      const changelogEl = document.getElementById("rel-changelog");
      if (changelogEl) {
        changelogEl.textContent = "请前往 GitHub 仓库查看最新版本与发布说明。";
      }
      const patchesEl = document.getElementById("rel-patches");
      if (patchesEl) {
        patchesEl.innerHTML = '<li class="patch-empty">客户端内置 QQPATCH1 自动差分升级支持。</li>';
      }
    }
  }

  loadLatestRelease();
})();
