/**
 * ZapTune Official Website — Interactive UI, Release Sync & QR Generator
 */
(() => {
  "use strict";

  const RELEASE_FALLBACK = {
    version: "v1.6.3",
    filename: "ZapTune-v1.6.3.apk",
    latestReleasePageUrl: "https://github.com/Avishka-55/zaptune/releases/latest",
    sizeLabel: "39.5 MB (41,403,106 B)",
    dateLabel: "Nov 30, 2026",
    sha256: "afd2576e50f6418713b5c3e9474718f5b1ec24898d90043d4a51d67a173a524b",
  };

  const MAIN_SCREENSHOTS_BASE = "https://raw.githubusercontent.com/Avishka-55/zaptune/main/screenshots";

  let SCREENSHOTS = [
    {
      file: "01-home.jpg",
      src: `${MAIN_SCREENSHOTS_BASE}/01-home.jpg`,
      shortLabel: "Quick Grab",
      title: "Quick Grab & Sites",
      desc: "Paste any link, search YouTube, or browse Quick Grab Sites in one tap.",
    },
    {
      file: "02-youtube-feed.jpg",
      src: `${MAIN_SCREENSHOTS_BASE}/02-youtube-feed.jpg`,
      shortLabel: "YouTube",
      title: "Ad-Free YouTube Feed",
      desc: "Native InnerTube For You feed, Saved bookmarks, Watch History & live Queue.",
    },
    {
      file: "03-downloads.jpg",
      src: `${MAIN_SCREENSHOTS_BASE}/03-downloads.jpg`,
      shortLabel: "Downloads",
      title: "Parallel Downloads",
      desc: "Multi-connection downloads with playlist counts, real-time speed, pause & resume.",
    },
    {
      file: "04-music-player.jpg",
      src: `${MAIN_SCREENSHOTS_BASE}/04-music-player.jpg`,
      shortLabel: "Music Player",
      title: "Dynamic Music Player",
      desc: "Album-art color extraction, animated waveform, EQ & Watch on YouTube bridge.",
    },
    {
      file: "05-live-lyrics.jpg",
      src: `${MAIN_SCREENSHOTS_BASE}/05-live-lyrics.jpg`,
      shortLabel: "Live Lyrics",
      title: "Live Synced Lyrics",
      desc: "LRCLIB time-synced lyrics with -½s / +½s offset fine-tuning & tap-to-seek.",
    },
  ];

  // ---------------------------------------------------------------------------
  // Toast Notification
  // ---------------------------------------------------------------------------
  const toastEl = document.getElementById("toast");
  let toastTimer = null;

  function showToast(message) {
    if (!toastEl) return;
    toastEl.textContent = message;
    toastEl.classList.add("is-visible");
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      toastEl.classList.remove("is-visible");
    }, 2400);
  }

  // ---------------------------------------------------------------------------
  // Mobile Drawer Navigation
  // ---------------------------------------------------------------------------
  const navToggle = document.getElementById("navToggle");
  const mobileDrawer = document.getElementById("mobileDrawer");

  function setDrawerOpen(open) {
    if (!navToggle || !mobileDrawer) return;
    mobileDrawer.classList.toggle("is-open", open);
    navToggle.setAttribute("aria-expanded", String(open));
    navToggle.setAttribute("aria-label", open ? "Close menu" : "Open menu");
    mobileDrawer.setAttribute("aria-hidden", String(!open));
  }

  if (navToggle && mobileDrawer) {
    navToggle.addEventListener("click", (e) => {
      e.stopPropagation();
      setDrawerOpen(!mobileDrawer.classList.contains("is-open"));
    });

    mobileDrawer.querySelectorAll("a").forEach((link) => {
      link.addEventListener("click", () => setDrawerOpen(false));
    });

    document.addEventListener("click", (e) => {
      if (
        mobileDrawer.classList.contains("is-open") &&
        !mobileDrawer.contains(e.target) &&
        !navToggle.contains(e.target)
      ) {
        setDrawerOpen(false);
      }
    });
  }

  // ---------------------------------------------------------------------------
  // Hero Interactive Phone Carousel
  // ---------------------------------------------------------------------------
  const phoneScreen = document.getElementById("heroPhoneScreen");
  const phonePillsWrap = document.getElementById("heroPhonePills");
  const galleryGrid = document.getElementById("galleryGrid");
  const phoneCaption = document.getElementById("heroPhoneCaption");
  const heroExpandBtn = document.getElementById("heroExpandBtn");

  let activeSlide = 0;
  let autoCycleTimer = null;
  const prefersReducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function getPhoneImages() {
    return phoneScreen ? Array.from(phoneScreen.querySelectorAll("img[data-screen-index]")) : [];
  }

  function getPhonePills() {
    return phonePillsWrap ? Array.from(phonePillsWrap.querySelectorAll("[data-phone-tab]")) : [];
  }

  function setActiveSlide(index) {
    if (SCREENSHOTS.length === 0) return;
    activeSlide = ((index % SCREENSHOTS.length) + SCREENSHOTS.length) % SCREENSHOTS.length;
    getPhoneImages().forEach((img, idx) => {
      img.classList.toggle("is-active", idx === activeSlide);
    });
    getPhonePills().forEach((pill, idx) => {
      const isSelected = idx === activeSlide;
      pill.classList.toggle("is-active", isSelected);
      pill.setAttribute("aria-selected", String(isSelected));
    });
    if (phoneCaption) {
      phoneCaption.textContent = SCREENSHOTS[activeSlide].desc;
    }
  }

  function startAutoCycle() {
    if (prefersReducedMotion || getPhoneImages().length === 0) return;
    stopAutoCycle();
    autoCycleTimer = setInterval(() => {
      setActiveSlide(activeSlide + 1);
    }, 4500);
  }

  function stopAutoCycle() {
    if (autoCycleTimer) {
      clearInterval(autoCycleTimer);
      autoCycleTimer = null;
    }
  }

  if (phonePillsWrap) {
    phonePillsWrap.addEventListener("click", (e) => {
      const pill = e.target.closest("[data-phone-tab]");
      if (!pill) return;
      setActiveSlide(Number(pill.getAttribute("data-phone-tab")));
      stopAutoCycle();
    });
  }

  if (phoneScreen) {
    phoneScreen.addEventListener("mouseenter", stopAutoCycle);
    phoneScreen.addEventListener("mouseleave", startAutoCycle);
  }

  if (getPhoneImages().length > 0) {
    setActiveSlide(0);
    startAutoCycle();
  }

  // ---------------------------------------------------------------------------
  // Screenshot Lightbox
  // ---------------------------------------------------------------------------
  const lightbox = document.getElementById("lightbox");
  const lightboxImg = document.getElementById("lightboxImg");
  const lightboxTitle = document.getElementById("lightboxTitle");
  const lightboxDesc = document.getElementById("lightboxDesc");
  const lightboxCounter = document.getElementById("lightboxCounter");
  const lightboxClose = document.getElementById("lightboxClose");
  const lightboxPrev = document.getElementById("lightboxPrev");
  const lightboxNext = document.getElementById("lightboxNext");
  let lightboxIndex = 0;
  let lastFocusedEl = null;

  function renderLightbox(index) {
    lightboxIndex = ((index % SCREENSHOTS.length) + SCREENSHOTS.length) % SCREENSHOTS.length;
    const item = SCREENSHOTS[lightboxIndex];
    if (lightboxImg) {
      lightboxImg.src = item.src;
      lightboxImg.alt = `${item.title} — ZapTune screenshot`;
    }
    if (lightboxTitle) lightboxTitle.textContent = item.title;
    if (lightboxDesc) lightboxDesc.textContent = item.desc;
    if (lightboxCounter) lightboxCounter.textContent = `${lightboxIndex + 1} / ${SCREENSHOTS.length}`;
  }

  function openLightbox(index) {
    if (!lightbox) return;
    lastFocusedEl = document.activeElement;
    stopAutoCycle();
    renderLightbox(index);
    lightbox.classList.add("is-open");
    document.body.style.overflow = "hidden";
    if (lightboxClose) lightboxClose.focus();
  }

  function closeLightbox() {
    if (!lightbox || !lightbox.classList.contains("is-open")) return;
    lightbox.classList.remove("is-open");
    document.body.style.overflow = "";
    if (lastFocusedEl && typeof lastFocusedEl.focus === "function") {
      lastFocusedEl.focus();
    }
  }

  if (galleryGrid) {
    galleryGrid.addEventListener("click", (e) => {
      const card = e.target.closest("[data-lightbox-index]");
      if (!card) return;
      openLightbox(Number(card.getAttribute("data-lightbox-index")));
    });
  }

  if (heroExpandBtn) {
    heroExpandBtn.addEventListener("click", () => openLightbox(activeSlide));
  }
  if (lightboxClose) lightboxClose.addEventListener("click", closeLightbox);
  if (lightboxPrev) lightboxPrev.addEventListener("click", () => renderLightbox(lightboxIndex - 1));
  if (lightboxNext) lightboxNext.addEventListener("click", () => renderLightbox(lightboxIndex + 1));

  if (lightbox) {
    lightbox.addEventListener("click", (e) => {
      if (e.target === lightbox) closeLightbox();
    });
  }

  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      closeLightbox();
      setDrawerOpen(false);
    }
    if (lightbox && lightbox.classList.contains("is-open")) {
      if (e.key === "ArrowLeft") renderLightbox(lightboxIndex - 1);
      if (e.key === "ArrowRight") renderLightbox(lightboxIndex + 1);
    }
  });

  // ---------------------------------------------------------------------------
  // Feature Tabs
  // ---------------------------------------------------------------------------
  const featureTabs = Array.from(document.querySelectorAll("[data-feature-tab]"));
  const featurePanels = Array.from(document.querySelectorAll("[data-feature-panel]"));

  featureTabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      const target = tab.getAttribute("data-feature-tab");
      featureTabs.forEach((t) => {
        const active = t === tab;
        t.classList.toggle("is-active", active);
        t.setAttribute("aria-selected", String(active));
      });
      featurePanels.forEach((panel) => {
        panel.classList.toggle("is-active", panel.getAttribute("data-feature-panel") === target);
      });
    });
  });

  // ---------------------------------------------------------------------------
  // Platforms Explorer Search & Filter
  // ---------------------------------------------------------------------------
  const platformSearch = document.getElementById("platformSearch");
  const filterChips = Array.from(document.querySelectorAll("[data-platform-filter]"));
  const platformCards = Array.from(document.querySelectorAll("#platformsGrid .platform-card"));
  const platformsEmpty = document.getElementById("platformsEmpty");
  let activeCategory = "all";

  function applyPlatformFilter() {
    const query = (platformSearch ? platformSearch.value : "").trim().toLowerCase();
    let visibleCount = 0;

    platformCards.forEach((card) => {
      const cats = (card.getAttribute("data-category") || "").split(/\s+/);
      const text = card.textContent.toLowerCase();
      const matchesCat = activeCategory === "all" || cats.includes(activeCategory);
      const matchesQuery = query === "" || text.includes(query);
      const show = matchesCat && matchesQuery;
      card.hidden = !show;
      if (show) visibleCount += 1;
    });

    if (platformsEmpty) {
      platformsEmpty.hidden = visibleCount > 0;
    }
  }

  if (platformSearch) {
    platformSearch.addEventListener("input", applyPlatformFilter);
  }

  filterChips.forEach((chip) => {
    chip.addEventListener("click", () => {
      activeCategory = chip.getAttribute("data-platform-filter") || "all";
      filterChips.forEach((c) => c.classList.toggle("is-active", c === chip));
      applyPlatformFilter();
    });
  });

  // ---------------------------------------------------------------------------
  // FAQ Accordion
  // ---------------------------------------------------------------------------
  const faqItems = Array.from(document.querySelectorAll(".faq-item"));

  faqItems.forEach((item) => {
    const trigger = item.querySelector(".faq-trigger");
    if (!trigger) return;
    trigger.addEventListener("click", () => {
      const willOpen = !item.classList.contains("is-open");
      faqItems.forEach((other) => {
        other.classList.remove("is-open");
        const otherBtn = other.querySelector(".faq-trigger");
        if (otherBtn) otherBtn.setAttribute("aria-expanded", "false");
      });
      if (willOpen) {
        item.classList.add("is-open");
        trigger.setAttribute("aria-expanded", "true");
      }
    });
  });

  // ---------------------------------------------------------------------------
  // Copy Buttons
  // ---------------------------------------------------------------------------
  async function copyText(value) {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(value);
      return;
    }
    const area = document.createElement("textarea");
    area.value = value;
    area.style.position = "fixed";
    area.style.opacity = "0";
    document.body.appendChild(area);
    area.select();
    document.execCommand("copy");
    document.body.removeChild(area);
  }

  document.querySelectorAll("[data-copy]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const value = btn.getAttribute("data-copy");
      const label = btn.getAttribute("data-copy-label") || "Copied to clipboard";
      if (!value) return;
      try {
        await copyText(value);
        showToast(label);
      } catch {
        showToast("Copy failed — select text manually");
      }
    });
  });

  // ---------------------------------------------------------------------------
  // QR Code Generation (Client-side SVG via qrcode-generator)
  // ---------------------------------------------------------------------------
  const apkQrBox = document.getElementById("apkQrBox");
  const qrTargetLabel = document.getElementById("qrTargetLabel");

  function renderApkQr(targetUrl, labelText) {
    if (!apkQrBox || typeof window.qrcode !== "function") return;
    try {
      const qr = window.qrcode(0, "M");
      qr.addData(targetUrl);
      qr.make();
      const svgMarkup = qr.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
      apkQrBox.innerHTML = svgMarkup;
      const svgEl = apkQrBox.querySelector("svg");
      if (svgEl) {
        svgEl.setAttribute("role", "img");
        svgEl.setAttribute("aria-label", `QR code for ${labelText}`);
      }
      if (qrTargetLabel) {
        qrTargetLabel.textContent = `Target: ${labelText}`;
      }
    } catch {
      apkQrBox.textContent = targetUrl;
    }
  }

  renderApkQr(RELEASE_FALLBACK.latestReleasePageUrl, "GitHub Latest Release");

  // ---------------------------------------------------------------------------
  // Scrollspy for Top Navigation
  // ---------------------------------------------------------------------------
  const navAnchors = Array.from(document.querySelectorAll(".nav-links a[href^='#']"));
  const sections = navAnchors
    .map((a) => document.querySelector(a.getAttribute("href")))
    .filter(Boolean);

  if ("IntersectionObserver" in window && sections.length > 0) {
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (!entry.isIntersecting) return;
          const id = `#${entry.target.id}`;
          navAnchors.forEach((a) => {
            a.classList.toggle("is-active", a.getAttribute("href") === id);
          });
        });
      },
      { rootMargin: "-35% 0px -55% 0px" }
    );
    sections.forEach((section) => observer.observe(section));
  }

  // ---------------------------------------------------------------------------
  // Live GitHub Latest Release Resolver (Always points to latest GitHub release)
  // ---------------------------------------------------------------------------
  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return RELEASE_FALLBACK.sizeLabel;
    const mb = (bytes / (1024 * 1024)).toFixed(1);
    return `${mb} MB (${bytes.toLocaleString("en-US")} B)`;
  }

  async function syncLatestRelease() {
    try {
      const res = await fetch("https://api.github.com/repos/Avishka-55/zaptune/releases/latest", {
        headers: { Accept: "application/vnd.github+json" },
      });
      if (!res.ok) return;
      const release = await res.json();
      const tag = release && release.tag_name;
      if (!tag) return;

      const apkAsset = Array.isArray(release.assets)
        ? release.assets.find((a) => typeof a.name === "string" && a.name.toLowerCase().endsWith(".apk"))
        : null;
      if (!apkAsset || !apkAsset.browser_download_url) return;

      const sizeStr = formatBytes(apkAsset.size);
      const dateStr = release.published_at
        ? new Date(release.published_at).toLocaleDateString("en-US", {
            year: "numeric",
            month: "short",
            day: "numeric",
          })
        : "";

      document.querySelectorAll("[data-release-version]").forEach((el) => {
        el.textContent = tag;
      });
      document.querySelectorAll("[data-release-filename]").forEach((el) => {
        el.textContent = apkAsset.name;
      });
      document.querySelectorAll("[data-release-size]").forEach((el) => {
        el.textContent = sizeStr;
      });
      if (dateStr) {
        document.querySelectorAll("[data-release-date]").forEach((el) => {
          el.textContent = dateStr;
        });
      }
      document.querySelectorAll("[data-apk-link]").forEach((link) => {
        link.href = apkAsset.browser_download_url;
      });
      if (release.html_url) {
        document.querySelectorAll("[data-release-page-link]").forEach((link) => {
          link.href = release.html_url;
        });
      }

      const copyUrlBtn = document.getElementById("copyReleaseLinkBtn");
      if (copyUrlBtn) {
        copyUrlBtn.setAttribute("data-copy", apkAsset.browser_download_url);
        copyUrlBtn.setAttribute("data-copy-label", `Direct ${tag} APK URL copied`);
      }

      const shaEl = document.getElementById("apkSha256");
      const copyShaBtn = document.getElementById("copyShaBtn");
      const rawDigest = typeof apkAsset.digest === "string" ? apkAsset.digest : "";
      const resolvedSha = rawDigest.startsWith("sha256:")
        ? rawDigest.slice("sha256:".length)
        : tag === RELEASE_FALLBACK.version
          ? RELEASE_FALLBACK.sha256
          : "";

      if (resolvedSha) {
        if (shaEl) shaEl.textContent = resolvedSha;
        if (copyShaBtn) copyShaBtn.setAttribute("data-copy", resolvedSha);
      } else {
        if (shaEl) shaEl.textContent = `Check GitHub Releases page for ${tag} SHA-256`;
        if (copyShaBtn) copyShaBtn.hidden = true;
      }

      const badge = document.getElementById("releaseStatusBadge");
      if (badge) badge.textContent = `Latest on GitHub · ${tag}`;

      renderApkQr(apkAsset.browser_download_url, `GitHub Release ${tag} APK`);
    } catch {
      // Keep /releases/latest links & fallback metadata when offline or API rate-limited.
    }
  }

  // ---------------------------------------------------------------------------
  // Live Main-Repo Screenshots Sync (Reflects additions/renames in zaptune/screenshots)
  // ---------------------------------------------------------------------------
  function titleFromFilename(filename) {
    return filename
      .replace(/\.[^.]+$/, "")
      .replace(/^\d+[-_]?/, "")
      .split(/[-_]+/)
      .filter(Boolean)
      .map((w) => w.charAt(0).toUpperCase() + w.slice(1))
      .join(" ") || "App Screen";
  }

  function renderScreenshotsUi(items) {
    if (phoneScreen) {
      getPhoneImages().forEach((img) => img.remove());
      items.forEach((item, idx) => {
        const img = document.createElement("img");
        img.src = item.src;
        img.alt = item.title;
        img.setAttribute("data-screen-index", String(idx));
        if (idx === 0) img.classList.add("is-active");
        phoneScreen.insertBefore(img, heroExpandBtn || null);
      });
    }

    if (phonePillsWrap) {
      phonePillsWrap.innerHTML = "";
      items.forEach((item, idx) => {
        const btn = document.createElement("button");
        btn.className = "phone-pill" + (idx === 0 ? " is-active" : "");
        btn.type = "button";
        btn.setAttribute("data-phone-tab", String(idx));
        btn.setAttribute("role", "tab");
        btn.setAttribute("aria-selected", String(idx === 0));
        btn.textContent = item.shortLabel;
        phonePillsWrap.appendChild(btn);
      });
    }

    if (galleryGrid) {
      galleryGrid.innerHTML = "";
      items.forEach((item, idx) => {
        const card = document.createElement("button");
        card.className = "shot-card";
        card.type = "button";
        card.setAttribute("data-lightbox-index", String(idx));

        const media = document.createElement("div");
        media.className = "shot-card__media";
        const img = document.createElement("img");
        img.src = item.src;
        img.alt = item.title;
        img.loading = "lazy";
        const zoom = document.createElement("span");
        zoom.className = "shot-card__zoom";
        zoom.textContent = "Zoom ↗";
        media.append(img, zoom);

        const h3 = document.createElement("h3");
        h3.className = "shot-card__title";
        h3.textContent = item.title;

        const p = document.createElement("p");
        p.className = "shot-card__desc";
        p.textContent = item.desc;

        card.append(media, h3, p);
        galleryGrid.appendChild(card);
      });
    }

    setActiveSlide(0);
  }

  async function syncScreenshotsFromMainRepo() {
    try {
      const res = await fetch("https://api.github.com/repos/Avishka-55/zaptune/contents/screenshots?ref=main", {
        headers: { Accept: "application/vnd.github+json" },
      });
      if (!res.ok) return;
      const entries = await res.json();
      if (!Array.isArray(entries)) return;

      const knownByFile = new Map(SCREENSHOTS.map((s) => [s.file, s]));
      const remoteShots = entries
        .filter((e) => e && e.type === "file" && /\.(jpe?g|png|webp)$/i.test(e.name))
        .sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true }))
        .map((e) => {
          const existing = knownByFile.get(e.name);
          const url = e.download_url || `${MAIN_SCREENSHOTS_BASE}/${encodeURIComponent(e.name)}`;
          if (existing) return { ...existing, src: url };
          const label = titleFromFilename(e.name);
          return {
            file: e.name,
            src: url,
            shortLabel: label,
            title: label,
            desc: `Live screen preview from ZapTune (${e.name}).`,
          };
        });

      if (remoteShots.length === 0) return;
      const changed =
        remoteShots.length !== SCREENSHOTS.length ||
        remoteShots.some((s, i) => s.src !== SCREENSHOTS[i].src);

      if (changed) {
        SCREENSHOTS = remoteShots;
        renderScreenshotsUi(SCREENSHOTS);
      }
    } catch {
      // Keep direct raw.githubusercontent.com screenshot URLs when offline or API rate-limited.
    }
  }

  syncLatestRelease();
  syncScreenshotsFromMainRepo();
})();
