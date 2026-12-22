import { WebDriveClient } from "./drive.js";
import { decryptBackupPackage } from "./crypto.js";
import {
  CATEGORY_ICON_EMOJI,
  THEME_PRESETS,
  STRINGS,
  colorLongToCss,
  esc,
  resolveCategoryIconHtml,
  fontCssFromFamily,
  decodeBodyJson,
  toPlainPreview,
  renderRichBlocksHtml,
  richDocToEditorHtml,
  editorElementToRichDoc,
  sanitizeWordHtml,
  buildWordDocHtml,
  buildPrintableNoteHtml
} from "./richNote.js";
import { autoConvertIfBijoy, convertBijoyToUnicode } from "./bijoy.js";

const DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file openid email profile";
const LARGE_FILE_BYTES = 1024 * 1024 * 1024;
const LEGACY_WEB_CLIENT_ID = "1075120061914-2kbb4q249evi3rifjpgeibgk1a2918lt.apps.googleusercontent.com";

const state = {
  accessToken: null,
  profile: { name: "", email: "" },
  route: "home", // home | knowledge | tasks | settings
  selectedCategoryId: null,
  categoryTab: "notes", // notes | files
  selectedTaskId: null,
  taskFilter: "ALL", // ALL | NOT_STARTED | IN_PROGRESS | PENDING | COMPLETED | OVERDUE | UPCOMING
  taskView: localStorage.getItem("ip_task_view") || "cards", // cards | grid | table
  categoryView: localStorage.getItem("ip_cat_view") || "grid", // grid | tiles | list
  headingOnlyContainers: new Set(
    (() => {
      try {
        const raw = JSON.parse(localStorage.getItem("ip_heading_only_containers") || "[]");
        return Array.isArray(raw) ? raw : [];
      } catch (_) {
        return [];
      }
    })()
  ),
  expandedNoteIds: new Set(),
  editorContext: null, // { parentType, parentId, noteId }
  editorFontFamily: "SANS",
  editorFontSizeScale: 1.0,
  editorUndo: [],
  editorRedo: [],
  snapshot: {
    schemaVersion: 1,
    revision: 1,
    deviceId: localStorage.getItem("ip_web_device_id") || (() => {
      const id = "web-" + crypto.randomUUID();
      localStorage.setItem("ip_web_device_id", id);
      return id;
    })(),
    updatedAt: 0,
    categories: [],
    tasks: [],
    notes: [],
    files: [],
    versionHistory: [],
    settings: {
      themePreset: "OCEAN_BLUE",
      customColorHex: 0xFF1565C0,
      appearanceMode: "LIGHT",
      iconStyle: "FILLED",
      language: "BN",
      updatedAt: 0
    }
  },
  manifest: null,
  driveQuota: { usage: 0, limit: 15 * 1024 * 1024 * 1024 },
  unsavedWork: false
};

const drive = new WebDriveClient(() => state.accessToken);
const $ = (id) => document.getElementById(id);

function lang() {
  return state.snapshot.settings?.language === "EN" ? "EN" : "BN";
}
function t(key) {
  return (STRINGS[lang()] && STRINGS[lang()][key]) || STRINGS.BN[key] || key;
}

function setSyncPill(text) {
  const pill = $("sync-indicator");
  if (pill) pill.textContent = text;
}

let toastTimer = null;
function showToast(msg) {
  let el = document.querySelector(".toast-banner");
  if (!el) {
    el = document.createElement("div");
    el.className = "toast-banner";
    document.body.appendChild(el);
  }
  el.textContent = msg;
  el.classList.add("show");
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 3000);
}

function isHeadingOnly(containerKey) {
  return state.headingOnlyContainers.has(containerKey);
}

function setHeadingOnly(containerKey, headingOnly) {
  if (headingOnly) state.headingOnlyContainers.add(containerKey);
  else state.headingOnlyContainers.delete(containerKey);
  state.expandedNoteIds.clear();
  try {
    localStorage.setItem("ip_heading_only_containers", JSON.stringify(Array.from(state.headingOnlyContainers)));
  } catch (_) {}
}

function toggleNoteExpanded(noteId) {
  if (state.expandedNoteIds.has(noteId)) state.expandedNoteIds.delete(noteId);
  else state.expandedNoteIds.add(noteId);
}

function updateOnlineBanner() {
  if (!navigator.onLine) $("offline-banner").classList.remove("hidden");
  else $("offline-banner").classList.add("hidden");
}

window.addEventListener("online", updateOnlineBanner);
window.addEventListener("offline", updateOnlineBanner);
$("retry-online-btn").addEventListener("click", () => {
  updateOnlineBanner();
  if (navigator.onLine && state.accessToken) syncFromDrive();
});

const originHint = $("current-origin-text");
if (originHint) originHint.textContent = window.location.origin;

const savedWebClientId = localStorage.getItem("ip_web_client_id");
if (savedWebClientId && savedWebClientId !== LEGACY_WEB_CLIENT_ID && $("web-client-id-input")) {
  $("web-client-id-input").value = savedWebClientId;
} else if (savedWebClientId === LEGACY_WEB_CLIENT_ID) {
  localStorage.removeItem("ip_web_client_id");
}

function persistSession(accessToken, expiresInSec) {
  state.accessToken = accessToken;
  const ttlMs = Math.max(300, Number(expiresInSec || 3600) - 90) * 1000;
  localStorage.setItem("ip_access_token", accessToken);
  localStorage.setItem("ip_token_expires_at", String(Date.now() + ttlMs));
  localStorage.setItem("ip_signed_in", "1");
}

function clearPersistedSession() {
  state.accessToken = null;
  localStorage.removeItem("ip_access_token");
  localStorage.removeItem("ip_token_expires_at");
  localStorage.removeItem("ip_signed_in");
  localStorage.removeItem("ip_user_profile");
  localStorage.removeItem("ip_cached_snapshot");
}

function saveCachedSnapshot() {
  try {
    localStorage.setItem("ip_cached_snapshot", JSON.stringify(state.snapshot));
  } catch (_) {}
}

function createTokenClient(clientId, onSuccess, onError) {
  return window.google.accounts.oauth2.initTokenClient({
    client_id: clientId,
    scope: DRIVE_SCOPE,
    callback: async (resp) => {
      if (resp.error || !resp.access_token) {
        if (onError) onError(resp.error || "Unknown");
        return;
      }
      persistSession(resp.access_token, resp.expires_in);
      if (onSuccess) await onSuccess(resp);
    }
  });
}

function launchGoogleSignIn(forcePrompt = null) {
  const clientId = $("web-client-id-input").value.trim();
  if (!clientId) {
    alert("Google Web OAuth Client ID দিন।");
    return;
  }
  localStorage.setItem("ip_web_client_id", clientId);
  if (!window.google?.accounts?.oauth2) {
    alert("Google Identity Services লোড হচ্ছে বা অফলাইন।");
    return;
  }
  const alreadySigned = localStorage.getItem("ip_signed_in") === "1";
  const promptMode = forcePrompt !== null ? forcePrompt : (alreadySigned ? "" : "select_account");
  const tokenClient = createTokenClient(
    clientId,
    async () => {
      await fetchUserProfile();
      $("auth-gate").classList.add("hidden");
      $("app-shell").classList.remove("hidden");
      await syncFromDrive();
    },
    (err) => {
      alert("OAuth login ব্যর্থ হয়েছে: " + err);
    }
  );
  tokenClient.requestAccessToken({
    prompt: promptMode,
    hint: state.profile.email || undefined
  });
}

$("google-signin-btn").addEventListener("click", () => launchGoogleSignIn());

async function fetchUserProfile() {
  try {
    const res = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
      headers: { Authorization: `Bearer ${state.accessToken}` }
    });
    if (res.ok) {
      const info = await res.json();
      state.profile = { name: info.name || "Google User", email: info.email || "" };
      localStorage.setItem("ip_user_profile", JSON.stringify(state.profile));
      $("profile-name").textContent = state.profile.name;
      $("profile-email").textContent = state.profile.email;
    }
  } catch (_) {}
}

$("profile-btn").addEventListener("click", (e) => {
  e.stopPropagation();
  $("notif-dropdown").classList.add("hidden");
  $("profile-dropdown").classList.toggle("hidden");
});

$("notif-btn").addEventListener("click", (e) => {
  e.stopPropagation();
  $("profile-dropdown").classList.add("hidden");
  renderNotificationsPopover();
  $("notif-dropdown").classList.toggle("hidden");
});

document.addEventListener("click", () => {
  $("profile-dropdown").classList.add("hidden");
  $("notif-dropdown").classList.add("hidden");
});

$("logout-btn").addEventListener("click", () => {
  if (state.unsavedWork && !confirm("কিছু পরিবর্তন সেভ হয়নি। লগআউট করবেন?")) return;
  clearPersistedSession();
  $("app-shell").classList.add("hidden");
  $("auth-gate").classList.remove("hidden");
});

function setRoute(route, opts = {}) {
  state.route = route;
  state.selectedCategoryId = opts.categoryId ?? null;
  state.selectedTaskId = opts.taskId ?? null;
  state.editorContext = opts.editorContext ?? null;
  if (route === "knowledge" && state.selectedCategoryId) {
    if (opts.categoryTab) {
      state.categoryTab = opts.categoryTab;
    } else {
      const catId = state.selectedCategoryId;
      const hasNotes = (state.snapshot.notes || []).some(
        (n) => !n.deletedAt && n.parentType === "CATEGORY" && n.parentId === catId
      );
      const hasFiles = (state.snapshot.files || []).some(
        (f) => !f.deletedAt && f.parentType === "CATEGORY" && f.parentId === catId
      );
      state.categoryTab = !hasNotes && hasFiles ? "files" : "notes";
    }
  }
  if (opts.taskFilter) state.taskFilter = opts.taskFilter;
  document.querySelectorAll(".nav-btn").forEach((b) => {
    b.classList.toggle("active", b.dataset.route === route);
  });
  render();
}

document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.addEventListener("click", () => setRoute(btn.dataset.route));
});

$("global-search").addEventListener("input", () => render());

document.addEventListener("keydown", (e) => {
  const mod = e.ctrlKey || e.metaKey;
  if (mod && e.key.toLowerCase() === "k") {
    e.preventDefault();
    $("global-search").focus();
  } else if (mod && e.key.toLowerCase() === "s") {
    e.preventDefault();
    if (state.editorContext) {
      saveCurrentEditorNote(true);
    } else if (state.accessToken) {
      pushSnapshotToDrive();
    }
  } else if (e.key === "Escape") {
    closeModal();
  }
});

function softDeleteRecord(item) {
  if (!item) return;
  const now = Date.now();
  item.deletedAt = now;
  item.updatedAt = now;
  item.version = (item.version || 1) + 1;
}

function mergeRecordArrays(localArr = [], remoteArr = []) {
  const map = new Map();
  for (const r of remoteArr) {
    if (r && r.id) map.set(r.id, { ...r });
  }
  for (const l of localArr) {
    if (!l || !l.id) continue;
    const r = map.get(l.id);
    if (!r) {
      map.set(l.id, { ...l });
    } else {
      const lTime = Number(l.updatedAt || 0);
      const rTime = Number(r.updatedAt || 0);
      if (lTime > rTime) {
        map.set(l.id, { ...l });
      } else if (lTime === rTime && l.deletedAt && !r.deletedAt) {
        map.set(l.id, { ...l });
      }
    }
  }
  return Array.from(map.values());
}

function mergeSnapshots(localSnap, remoteSnap) {
  if (!remoteSnap || typeof remoteSnap !== "object") return localSnap;
  const histMap = new Map();
  for (const h of [...(remoteSnap.versionHistory || []), ...(localSnap.versionHistory || [])]) {
    if (h && h.id) histMap.set(h.id, h);
  }
  const lSet = localSnap.settings || {};
  const rSet = remoteSnap.settings || {};
  const settings = Number(rSet.updatedAt || 0) >= Number(lSet.updatedAt || 0)
    ? { ...lSet, ...rSet }
    : { ...rSet, ...lSet };

  return {
    ...localSnap,
    ...remoteSnap,
    deviceId: localSnap.deviceId,
    revision: Math.max(Number(localSnap.revision || 0), Number(remoteSnap.revision || 0)),
    updatedAt: Math.max(Number(localSnap.updatedAt || 0), Number(remoteSnap.updatedAt || 0)),
    categories: mergeRecordArrays(localSnap.categories || [], remoteSnap.categories || []),
    tasks: mergeRecordArrays(localSnap.tasks || [], remoteSnap.tasks || []),
    notes: mergeRecordArrays(localSnap.notes || [], remoteSnap.notes || []),
    files: mergeRecordArrays(localSnap.files || [], remoteSnap.files || []),
    versionHistory: Array.from(histMap.values()),
    settings
  };
}

let syncInFlight = false;

async function syncFromDrive(quiet = false) {
  if (syncInFlight) return;
  if (!navigator.onLine) {
    updateOnlineBanner();
    setSyncPill("Offline");
    return;
  }
  if (!state.accessToken) {
    setSyncPill("Reconnect");
    return;
  }
  syncInFlight = true;
  if (!quiet) setSyncPill("Syncing...");
  try {
    const folders = await drive.ensureFolders();
    const sharedMeta = await drive.findFile("shared_data.json", folders.sharedDataId);
    if (sharedMeta) {
      const remote = await drive.downloadJson(sharedMeta.id);
      if (remote && typeof remote === "object") {
        const merged = mergeSnapshots(state.snapshot, remote);
        state.snapshot = merged;
        // If local had newer deletions/edits not yet in remote, push merged snapshot back
        const localNewer =
          Number(merged.updatedAt || 0) > Number(remote.updatedAt || 0) ||
          JSON.stringify(merged.files) !== JSON.stringify(remote.files || []) ||
          JSON.stringify(merged.notes) !== JSON.stringify(remote.notes || []) ||
          JSON.stringify(merged.tasks) !== JSON.stringify(remote.tasks || []) ||
          JSON.stringify(merged.categories) !== JSON.stringify(remote.categories || []);
        if (localNewer) {
          state.snapshot.updatedAt = Date.now();
          state.snapshot.revision = Number(remote.revision || 0) + 1;
          await drive.uploadJson("shared_data.json", folders.sharedDataId, state.snapshot, sharedMeta.id);
        }
      }
    }

    const manifestMeta = await drive.findFile("drive_manifest.json", folders.manifestsId);
    if (manifestMeta) {
      state.manifest = await drive.downloadJson(manifestMeta.id);
    }

    try {
      const aboutRes = await drive.authFetch("https://www.googleapis.com/drive/v3/about?fields=storageQuota");
      const about = await aboutRes.json();
      if (about.storageQuota) {
        state.driveQuota = {
          usage: Number(about.storageQuota.usage || 0),
          limit: Number(about.storageQuota.limit || 15 * 1024 * 1024 * 1024)
        };
      }
    } catch (_) {}

    saveCachedSnapshot();
    applySyncedTheme();
    updateNavTranslations();
    setSyncPill("Synced ✓");
    if (!state.editorContext) render();
  } catch (err) {
    if (err.message === "AUTH_REQUIRED") {
      state.accessToken = null;
      localStorage.removeItem("ip_access_token");
      localStorage.removeItem("ip_token_expires_at");
      setSyncPill("Reconnect");
    } else {
      setSyncPill("Retry Sync");
      console.warn("Drive sync failed:", err.message);
    }
  } finally {
    syncInFlight = false;
  }
}

async function pushSnapshotToDrive() {
  saveCachedSnapshot();
  if (!navigator.onLine) {
    setSyncPill("Offline");
    return;
  }
  if (!state.accessToken) {
    setSyncPill("Reconnect");
    return;
  }
  setSyncPill("Saving...");
  try {
    const folders = await drive.ensureFolders();
    const sharedMeta = await drive.findFile("shared_data.json", folders.sharedDataId);
    if (sharedMeta) {
      try {
        const remote = await drive.downloadJson(sharedMeta.id);
        if (remote && typeof remote === "object") {
          state.snapshot = mergeSnapshots(state.snapshot, remote);
        }
      } catch (_) {}
    }
    state.snapshot.updatedAt = Date.now();
    state.snapshot.revision = (state.snapshot.revision || 0) + 1;
    await drive.uploadJson("shared_data.json", folders.sharedDataId, state.snapshot, sharedMeta?.id || null);
    saveCachedSnapshot();
    state.unsavedWork = false;
    setSyncPill("Synced ✓");
    if (!state.editorContext) render();
  } catch (err) {
    if (err.message === "AUTH_REQUIRED") {
      state.accessToken = null;
      setSyncPill("Reconnect");
    } else {
      setSyncPill("Save Failed");
    }
    console.warn("Save failed:", err.message);
  }
}

function applySyncedTheme() {
  const s = state.snapshot.settings || {};
  const found = THEME_PRESETS.find((p) => p.key === s.themePreset);
  const color = found ? found.hex : "#1565c0";
  document.documentElement.style.setProperty("--primary", color);
  const dark =
    s.appearanceMode === "DARK" ||
    (s.appearanceMode === "SYSTEM" && window.matchMedia?.("(prefers-color-scheme: dark)").matches);
  document.body.classList.toggle("dark", Boolean(dark));
}

function updateNavTranslations() {
  document.querySelectorAll("[data-i18n]").forEach((el) => {
    el.textContent = t(el.dataset.i18n);
  });
  const search = $("global-search");
  if (search) search.placeholder = t("searchPlaceholder");
}

function formatDate(ts) {
  if (!ts) return "-";
  return new Date(ts).toLocaleDateString(lang() === "BN" ? "bn-BD" : "en-US", {
    day: "numeric",
    month: "short",
    year: "numeric"
  });
}

function formatRelative(ts) {
  if (!ts) return "";
  const diff = Math.max(0, Date.now() - ts);
  const mins = Math.floor(diff / 60000);
  if (mins < 1) return lang() === "BN" ? "এইমাত্র" : "Just now";
  if (mins < 60) return `${mins} min ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs} hr ago`;
  return formatDate(ts);
}

function formatBytes(bytes) {
  const n = Number(bytes || 0);
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function statusLabel(status) {
  switch (status) {
    case "IN_PROGRESS":
      return t("inProgress");
    case "PENDING":
      return t("pending");
    case "COMPLETED":
      return t("completed");
    default:
      return t("notStarted");
  }
}

function getActiveData() {
  return {
    cats: (state.snapshot.categories || []).filter((c) => !c.deletedAt).sort((a, b) => (a.number || 0) - (b.number || 0)),
    tasks: (state.snapshot.tasks || []).filter((x) => !x.deletedAt).sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0)),
    notes: (state.snapshot.notes || []).filter((n) => !n.deletedAt).sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0)),
    files: (state.snapshot.files || []).filter((f) => !f.deletedAt).sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0))
  };
}

function updateNotifCount() {
  const { tasks } = getActiveData();
  const now = Date.now();
  const soon = now + 7 * 24 * 3600 * 1000;
  const alerts = tasks.filter((x) => x.status !== "COMPLETED" && x.deadline && x.deadline <= soon);
  const el = $("notif-count");
  if (el) el.textContent = String(alerts.length);
  return alerts;
}

function renderNotificationsPopover() {
  const alerts = updateNotifCount();
  const box = $("notif-dropdown");
  if (!alerts.length) {
    box.innerHTML = `<div class="muted-text" style="font-size:13px">কোনো আসন্ন বা ওভারডিউ টাস্ক রিমাইন্ডার নেই।</div>`;
    return;
  }
  box.innerHTML = `
    <div style="font-weight:700;margin-bottom:8px">টাস্ক সতর্কতা (${alerts.length})</div>
    <div class="list-stack">
      ${alerts.slice(0, 8).map((x) => {
        const isOver = x.deadline < Date.now();
        return `<div class="card notif-item" data-task="${esc(x.id)}" style="padding:8px 10px;cursor:pointer">
          <div style="font-weight:600;font-size:13px">${isOver ? "⚠️" : "📅"} ${esc(x.title)}</div>
          <div class="muted-text" style="font-size:11px">Deadline: ${formatDate(x.deadline)}</div>
        </div>`;
      }).join("")}
    </div>
  `;
  box.querySelectorAll(".notif-item").forEach((el) => {
    el.onclick = () => {
      box.classList.add("hidden");
      setRoute("tasks", { taskId: el.dataset.task });
    };
  });
}

function openModal(html) {
  const root = $("modal-root");
  root.innerHTML = `<div class="modal-card">${html}</div>`;
  root.classList.remove("hidden");
  root.onclick = (e) => {
    if (e.target === root) closeModal();
  };
}

function closeModal() {
  const root = $("modal-root");
  root.classList.add("hidden");
  root.innerHTML = "";
}

function buildStorageName(parentNum, parentName, base, serial, ext) {
  const p = String(parentNum || 0).padStart(2, "0");
  const cleanP = (parentName || "General").replace(/[\\/:*?"<>|\s]+/g, "_");
  const cleanB = (base || "File").replace(/[\\/:*?"<>|\s]+/g, "_");
  const s = String(serial || 1).padStart(2, "0");
  return ext ? `${p}-${cleanP}-${cleanB}-${s}.${ext}` : `${p}-${cleanP}-${cleanB}-${s}`;
}

async function handlePcUpload(fileList, parentType, parentId, parentNumber, parentName) {
  const files = Array.from(fileList || []);
  if (!files.length) return;
  const large = files.filter((f) => f.size > LARGE_FILE_BYTES);
  if (large.length > 0) {
    const details = large.map((f) => `- ${f.name} (${(f.size / 1e9).toFixed(2)} GB)`).join("\n");
    if (!confirm(`বড় ফাইল আপলোড (> 1 GB):\n${details}\n\nGoogle Drive-এ আপলোড করবেন?`)) return;
  }

  setSyncPill("Uploading...");
  try {
    const folders = await drive.ensureFolders();
    for (const file of files) {
      const ext = file.name.includes(".") ? file.name.split(".").pop() : "";
      const base = file.name.replace(/\.[^/.]+$/, "");
      const serial = (state.snapshot.files || []).filter((x) => x.parentId === parentId && x.userBaseName === base).length + 1;
      const storageName = buildStorageName(parentNumber, parentName, base, serial, ext);
      const uploaded = await drive.resumableUpload(file, storageName, folders.filesId, (p) => {
        setSyncPill(`Uploading ${Math.round(p * 100)}%`);
      });
      if (uploaded) {
        state.snapshot.files = state.snapshot.files || [];
        state.snapshot.files.push({
          id: crypto.randomUUID(),
          parentType,
          parentId,
          parentNumber,
          parentName,
          userBaseName: base,
          serialNumber: serial,
          originalFilename: file.name,
          displayName: file.name,
          storageName,
          description: "",
          extension: ext,
          mimeType: file.type || "application/octet-stream",
          sizeBytes: file.size,
          driveFileId: uploaded.id,
          driveParentId: folders.filesId,
          storageStatus: "CLOUD_ONLY",
          uploadStatus: "SYNCED",
          createdAt: Date.now(),
          updatedAt: Date.now(),
          deletedAt: null,
          version: 1,
          sha256Hash: ""
        });
      }
    }
    await pushSnapshotToDrive();
    render();
  } catch (err) {
    setSyncPill("Upload Failed");
    alert("আপলোড ব্যর্থ: " + err.message);
  }
}

// --- CRUD Modals ---
function showCategoryModal(existing = null) {
  openModal(`
    <h3 style="margin:0">${existing ? "ক্যাটাগরি এডিট" : t("newCategory")}</h3>
    <label class="field-label">নাম *</label>
    <input id="m-cat-name" type="text" value="${esc(existing?.name || "")}" placeholder="যেমন: মামলা / তদন্ত / বই" />
    <label class="field-label">বিবরণ</label>
    <textarea id="m-cat-desc" rows="2" placeholder="সংক্ষিপ্ত বিবরণ...">${esc(existing?.description || "")}</textarea>
    <label class="field-label">আইকন</label>
    <select id="m-cat-icon">
      ${Object.entries(CATEGORY_ICON_EMOJI).map(([k, em]) => `<option value="${k}" ${(existing?.iconName || "Folder") === k ? "selected" : ""}>${em} ${k}</option>`).join("")}
    </select>
    <label class="field-label">রং</label>
    <div style="display:flex;gap:8px;flex-wrap:wrap">
      ${[0xFF1565C0, 0xFFC62828, 0xFF0E7C5B, 0xFFD95B16, 0xFF6B3FA0, 0xFF00796B, 0xFFAD1457, 0xFF455A64].map((hex) => `
        <button type="button" class="chip-btn m-color-opt" data-hex="${hex}" style="background:${colorLongToCss(hex)};color:#fff;border:2px solid ${(existing?.colorHex || 0xFF1565C0) == hex ? "#000" : "transparent"}">●</button>
      `).join("")}
    </div>
    <input id="m-cat-color" type="hidden" value="${existing?.colorHex || 0xFF1565C0}" />
    <div style="display:flex;gap:8px;justify-content:flex-end;margin-top:8px">
      <button id="m-cancel" class="btn-secondary">${t("cancel")}</button>
      <button id="m-save" class="btn-primary">${t("save")}</button>
    </div>
  `);

  document.querySelectorAll(".m-color-opt").forEach((b) => {
    b.onclick = () => {
      $("m-cat-color").value = b.dataset.hex;
      document.querySelectorAll(".m-color-opt").forEach((x) => (x.style.borderColor = "transparent"));
      b.style.borderColor = "#000";
    };
  });
  $("m-cancel").onclick = closeModal;
  $("m-save").onclick = async () => {
    const name = $("m-cat-name").value.trim();
    if (!name) return alert("ক্যাটাগরির নাম লিখুন।");
    const desc = $("m-cat-desc").value.trim();
    const iconName = $("m-cat-icon").value;
    const colorHex = Number($("m-cat-color").value);
    const now = Date.now();
    state.snapshot.categories = state.snapshot.categories || [];
    if (existing) {
      Object.assign(existing, { name, description: desc, iconName, colorHex, updatedAt: now, version: (existing.version || 1) + 1 });
    } else {
      const maxNum = state.snapshot.categories.reduce((m, c) => Math.max(m, c.number || 0), 0);
      state.snapshot.categories.push({
        id: crypto.randomUUID(),
        number: maxNum + 1,
        name,
        description: desc,
        iconName,
        colorHex,
        driveFolderId: null,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
        version: 1,
        syncState: "SYNCED",
        checksum: ""
      });
    }
    closeModal();
    render();
    await pushSnapshotToDrive();
  };
}

function showTaskModal(existing = null, defaultCatId = null) {
  const { cats } = getActiveData();
  const toDateInput = (ts) => (ts ? new Date(ts).toISOString().slice(0, 10) : "");
  const todayStr = new Date().toISOString().slice(0, 10);

  openModal(`
    <h3 style="margin:0">${existing ? "টাস্ক এডিট" : t("newTask")}</h3>
    <label class="field-label">টাস্কের শিরোনাম *</label>
    <input id="m-task-title" type="text" value="${esc(existing?.title || "")}" placeholder="যেমন: আদালতে শুনানি" />
    <label class="field-label">শুরুর তারিখ *</label>
    <input id="m-task-start" type="date" value="${toDateInput(existing?.startDate) || todayStr}" />
    <label class="field-label">বিস্তারিত বিবরণ (ঐচ্ছিক)</label>
    <textarea id="m-task-desc" rows="3" placeholder="কাজের বিবরণ...">${esc(existing?.description || "")}</textarea>
    <label class="field-label">ডেডলাইন (ঐচ্ছিক)</label>
    <input id="m-task-deadline" type="date" value="${toDateInput(existing?.deadline)}" />
    <label class="field-label">নলেজ ভান্ডার ক্যাটাগরি</label>
    <select id="m-task-cat">
      <option value="">কোনো ক্যাটাগরি নেই</option>
      ${cats.map((c) => `<option value="${esc(c.id)}" ${(existing?.categoryId || defaultCatId || "") === c.id ? "selected" : ""}>${esc(c.name)}</option>`).join("")}
    </select>
    <label class="field-label">স্ট্যাটাস</label>
    <select id="m-task-status">
      <option value="NOT_STARTED" ${(existing?.status || "NOT_STARTED") === "NOT_STARTED" ? "selected" : ""}>${t("notStarted")}</option>
      <option value="IN_PROGRESS" ${existing?.status === "IN_PROGRESS" ? "selected" : ""}>${t("inProgress")}</option>
      <option value="PENDING" ${existing?.status === "PENDING" ? "selected" : ""}>${t("pending")}</option>
      <option value="COMPLETED" ${existing?.status === "COMPLETED" ? "selected" : ""}>${t("completed")}</option>
    </select>
    <div style="display:flex;gap:8px;justify-content:flex-end;margin-top:8px">
      <button id="m-cancel" class="btn-secondary">${t("cancel")}</button>
      <button id="m-save" class="btn-primary">${t("save")}</button>
    </div>
  `);

  $("m-cancel").onclick = closeModal;
  $("m-save").onclick = async () => {
    const title = $("m-task-title").value.trim();
    if (!title) return alert("টাস্কের শিরোনাম লিখুন।");
    const startStr = $("m-task-start").value || todayStr;
    const deadlineStr = $("m-task-deadline").value;
    const startDate = new Date(startStr + "T09:00:00").getTime();
    const deadline = deadlineStr ? new Date(deadlineStr + "T18:00:00").getTime() : null;
    const description = $("m-task-desc").value.trim();
    const categoryId = $("m-task-cat").value || null;
    const status = $("m-task-status").value;
    const now = Date.now();

    state.snapshot.tasks = state.snapshot.tasks || [];
    if (existing) {
      Object.assign(existing, {
        title,
        description,
        startDate,
        deadline,
        categoryId,
        status,
        updatedAt: now,
        version: (existing.version || 1) + 1
      });
    } else {
      state.snapshot.tasks.push({
        id: crypto.randomUUID(),
        title,
        description,
        startDate,
        deadline,
        categoryId,
        status,
        reminderEnabled: false,
        reminderAt: null,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
        version: 1,
        syncState: "SYNCED",
        checksum: ""
      });
    }
    closeModal();
    render();
    await pushSnapshotToDrive();
  };
}

// --- Rich Note Editor ---
function openNoteEditor(parentType, parentId, noteId = null) {
  state.editorUndo = [];
  state.editorRedo = [];
  state.editorContext = { parentType, parentId, noteId };
  render();
}

function renderNoteEditorScreen() {
  const ctx = state.editorContext;
  const { notes } = getActiveData();
  const existing = ctx.noteId ? notes.find((n) => n.id === ctx.noteId) : null;
  const decoded = existing ? decodeBodyJson(existing.bodyJson) : { blocks: [], fontFamily: "SANS", fontSizeScale: 1.0 };
  state.editorFontFamily = decoded.fontFamily || "SANS";
  state.editorFontSizeScale = Number(decoded.fontSizeScale || 1.0);
  const initialHtml = existing ? richDocToEditorHtml(decoded) : "<p><br></p>";
  const isBn = lang() === "BN";
  $("page-title").textContent = existing ? (isBn ? "নোট এডিট" : "Edit Note") : (isBn ? "নতুন নোট" : "New Note");

  const container = $("view-container");
  container.innerHTML = `
    <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:12px;flex-wrap:wrap">
      <button id="ed-back" class="btn-secondary">${t("back")}</button>
      <div style="display:flex;gap:6px;align-items:center;flex-wrap:wrap">
        <span id="ed-status" class="muted-text" style="font-size:12px">${isBn ? "প্রস্তুত" : "Ready"}</span>
        <button id="ed-export-pdf" type="button" class="btn-secondary btn-sm" title="${isBn ? "একাধিক পাতা PDF / প্রিন্ট" : "Multi-page PDF / Print"}">🖨️ PDF</button>
        <button id="ed-export-word" type="button" class="btn-secondary btn-sm" title="${isBn ? "Word ডকুমেন্ট ডাউনলোড" : "Export Word (.doc)"}">📝 Word</button>
        <button id="ed-save" class="btn-primary">${t("saveNow")}</button>
      </div>
    </div>

    <div class="editor-card">
      <label class="field-label">${isBn ? "নোটের শিরোনাম" : "Note Title"}</label>
      <input id="ed-title" type="text" value="${esc(existing?.title || "")}" placeholder="${isBn ? "শিরোনাম লিখুন..." : "Enter title..."}" style="font-size:16px;font-weight:700" />

      <div class="editor-toolbar-col" role="toolbar" aria-label="Note Formatting Tools">
        <div class="editor-toolbar-row">
          <button type="button" class="tool-btn" data-act="undo" title="Undo">↩️</button>
          <button type="button" class="tool-btn" data-act="redo" title="Redo">↪️</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="normal" title="Normal">${isBn ? "সাধারণ" : "Normal"}</button>
          <button type="button" class="tool-btn" data-act="h1" title="Heading 1">H1</button>
          <button type="button" class="tool-btn" data-act="h2" title="Heading 2">H2</button>
          <button type="button" class="tool-btn" data-act="h3" title="Heading 3">H3</button>
          <button type="button" class="tool-btn" data-act="quote" title="Quote">❝</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="bold" title="Bold"><b>B</b></button>
          <button type="button" class="tool-btn" data-act="italic" title="Italic"><i>I</i></button>
          <button type="button" class="tool-btn" data-act="underline" title="Underline"><u>U</u></button>
          <button type="button" class="tool-btn" data-act="strike" title="Strikethrough"><s>S</s></button>
          <button type="button" class="tool-btn" data-act="highlight" title="Highlight">🖍️</button>
          <button type="button" class="tool-btn" data-act="color" title="Text Color"><span style="font-weight:800;border-bottom:3px solid var(--primary)">A</span></button>
          <button type="button" class="tool-btn" data-act="sup" title="Superscript">x²</button>
          <button type="button" class="tool-btn" data-act="sub" title="Subscript">x₂</button>
          <button type="button" class="tool-btn" data-act="code" title="Inline Code">&lt;/&gt;</button>
          <button type="button" class="tool-btn" data-act="clear" title="Clear Formatting">Tx</button>
        </div>
        <div class="editor-toolbar-row">
          <button type="button" class="tool-btn" data-act="align-left" title="Align Left">⬅</button>
          <button type="button" class="tool-btn" data-act="align-center" title="Align Center">⬌</button>
          <button type="button" class="tool-btn" data-act="align-right" title="Align Right">➡</button>
          <button type="button" class="tool-btn" data-act="align-justify" title="Justify">☰</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="bullet" title="Bullet List">•</button>
          <button type="button" class="tool-btn" data-act="numbered" title="Numbered List">1.</button>
          <button type="button" class="tool-btn" data-act="checkbox" title="Checklist">☑️</button>
          <button type="button" class="tool-btn" data-act="outdent" title="Outdent">⇤</button>
          <button type="button" class="tool-btn" data-act="indent" title="Indent">⇥</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="font" id="ed-font-btn" title="Font Family">${state.editorFontFamily === "SERIF" ? "Serif" : state.editorFontFamily === "MONO" ? "Mono" : "Sans"}</button>
          <button type="button" class="tool-btn" data-act="size-dec" title="Decrease Font Size">A−</button>
          <span id="ed-size-label" class="muted-text" style="font-size:11px;min-width:34px;text-align:center">${Math.round(state.editorFontSizeScale * 100)}%</span>
          <button type="button" class="tool-btn" data-act="size-inc" title="Increase Font Size">A+</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="table" title="Insert Table">📊</button>
          <button type="button" class="tool-btn" data-act="divider" title="Insert Divider">─</button>
          <button type="button" class="tool-btn" data-act="page-break" title="${isBn ? "পাতা বিরতি (Page Break)" : "Insert Page Break"}">📄+</button>
          <button type="button" class="tool-btn" data-act="link" title="Insert Link">🔗</button>
          <button type="button" class="tool-btn" data-act="timestamp" title="Insert Date & Time">🕒</button>
          <button type="button" class="tool-btn" data-act="find" title="Find & Replace">🔎</button>
          <span class="tool-sep"></span>
          <button type="button" class="tool-btn" data-act="bijoy" style="background:var(--surface-tint);color:var(--primary);font-weight:700" title="Convert Bijoy (SutonnyMJ) to Unicode">${t("convertBijoy")}</button>
        </div>
      </div>

      <div id="ed-find-bar" class="find-replace-bar hidden">
        <input id="ed-find-input" type="text" placeholder="${isBn ? "খুঁজুন..." : "Find..."}" style="max-width:180px" />
        <input id="ed-replace-input" type="text" placeholder="${isBn ? "প্রতিস্থাপন..." : "Replace..."}" style="max-width:180px" />
        <label style="font-size:12px;display:flex;align-items:center;gap:4px"><input id="ed-find-icase" type="checkbox" checked /> ${isBn ? "ছোট/বড় উপেক্ষা" : "Ignore case"}</label>
        <button type="button" id="ed-replace-all-btn" class="btn-primary btn-sm">${isBn ? "সব পরিবর্তন" : "Replace All"}</button>
        <button type="button" id="ed-find-close-btn" class="btn-secondary btn-sm">✕</button>
      </div>

      <div id="ed-body" class="wysiwyg-editor" contenteditable="true" data-placeholder="${isBn ? "এখানে নোট লিখুন... (বিজয়/SutonnyMJ পেস্ট করলে স্বয়ংক্রিয়ভাবে ইউনিকোড হবে)" : "Start writing... (Pasted Bijoy/SutonnyMJ auto-converts to Unicode)"}" style="font-family:${fontCssFromFamily(state.editorFontFamily)};font-size:${(15 * state.editorFontSizeScale).toFixed(1)}px">${initialHtml}</div>

      <div class="editor-stats-strip">
        <span id="ed-stats-text">0 ${isBn ? "শব্দ" : "words"} • 0 ${isBn ? "অক্ষর" : "chars"} • 0 ${isBn ? "লাইন" : "lines"}</span>
        <span id="ed-font-badge">${state.editorFontFamily} • ${Math.round(state.editorFontSizeScale * 100)}%</span>
      </div>
    </div>
  `;

  const bodyEl = $("ed-body");
  const titleEl = $("ed-title");
  try {
    document.execCommand("defaultParagraphSeparator", false, "p");
  } catch (_) {}

  function applyEditorFont() {
    bodyEl.style.fontFamily = fontCssFromFamily(state.editorFontFamily);
    bodyEl.style.fontSize = `${(15 * state.editorFontSizeScale).toFixed(1)}px`;
    const fontBtn = $("ed-font-btn");
    if (fontBtn) fontBtn.textContent = state.editorFontFamily === "SERIF" ? "Serif" : state.editorFontFamily === "MONO" ? "Mono" : "Sans";
    if ($("ed-size-label")) $("ed-size-label").textContent = `${Math.round(state.editorFontSizeScale * 100)}%`;
    if ($("ed-font-badge")) $("ed-font-badge").textContent = `${state.editorFontFamily} • ${Math.round(state.editorFontSizeScale * 100)}%`;
  }

  function updateStats() {
    const raw = (bodyEl.innerText || "").replace(/\u00a0/g, " ");
    const trimmed = raw.trim();
    const words = trimmed ? trimmed.split(/\s+/).length : 0;
    const chars = raw.replace(/\n$/, "").length;
    const lines = trimmed ? raw.split(/\n/).length : 0;
    if ($("ed-stats-text")) {
      $("ed-stats-text").textContent = isBn
        ? `${words} শব্দ • ${chars} অক্ষর • ${lines} লাইন`
        : `${words} words • ${chars} chars • ${lines} lines`;
    }
  }
  updateStats();

  function markDirty() {
    state.unsavedWork = true;
    if ($("ed-status")) $("ed-status").textContent = isBn ? "অসংরক্ষিত পরিবর্তন..." : "Unsaved changes...";
    updateStats();
  }

  function updateToolbarActiveStates() {
    const sel = window.getSelection();
    const inside = sel && bodyEl.contains(sel.anchorNode);
    const setBtn = (act, active) => {
      const btn = container.querySelector(`.tool-btn[data-act="${act}"]`);
      if (btn) btn.classList.toggle("active", Boolean(active));
    };
    if (!inside) return;
    try {
      setBtn("bold", document.queryCommandState("bold"));
      setBtn("italic", document.queryCommandState("italic"));
      setBtn("underline", document.queryCommandState("underline"));
      setBtn("strike", document.queryCommandState("strikeThrough"));
      setBtn("sup", document.queryCommandState("superscript"));
      setBtn("sub", document.queryCommandState("subscript"));
      setBtn("bullet", document.queryCommandState("insertUnorderedList"));
      setBtn("numbered", document.queryCommandState("insertOrderedList"));
      setBtn("align-left", document.queryCommandState("justifyLeft"));
      setBtn("align-center", document.queryCommandState("justifyCenter"));
      setBtn("align-right", document.queryCommandState("justifyRight"));
      setBtn("align-justify", document.queryCommandState("justifyFull"));
      const blk = (document.queryCommandValue("formatBlock") || "").toLowerCase();
      setBtn("h1", blk === "h1");
      setBtn("h2", blk === "h2");
      setBtn("h3", blk === "h3");
      setBtn("quote", blk === "blockquote");
      setBtn("normal", !["h1", "h2", "h3", "blockquote"].includes(blk));
    } catch (_) {}
  }

  function toggleBlockTag(tag) {
    bodyEl.focus();
    const cur = (document.queryCommandValue("formatBlock") || "").toLowerCase();
    document.execCommand("formatBlock", false, cur === tag ? "p" : tag);
    markDirty();
    updateToolbarActiveStates();
  }

  function insertChecklistItem(afterNode = null) {
    bodyEl.focus();
    const row = document.createElement("div");
    row.className = "wysiwyg-check";
    row.innerHTML = `<input type="checkbox" contenteditable="false" /><span class="wysiwyg-check-text"><br></span>`;

    if (afterNode && afterNode.parentNode === bodyEl) {
      afterNode.insertAdjacentElement("afterend", row);
    } else {
      const sel = window.getSelection();
      let anchorBlock = sel?.anchorNode;
      while (anchorBlock && anchorBlock !== bodyEl && anchorBlock.parentNode !== bodyEl) {
        anchorBlock = anchorBlock.parentNode;
      }
      if (anchorBlock && anchorBlock !== bodyEl) {
        anchorBlock.insertAdjacentElement("afterend", row);
      } else {
        bodyEl.appendChild(row);
      }
    }

    const textSpan = row.querySelector(".wysiwyg-check-text");
    const range = document.createRange();
    range.selectNodeContents(textSpan);
    range.collapse(true);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(range);
    markDirty();
  }

  function openColorSwatchModal() {
    const sel = window.getSelection();
    const savedRange = sel && sel.rangeCount ? sel.getRangeAt(0).cloneRange() : null;
    const swatches = [
      "#111827", "#4F46E5", "#2563EB", "#0891B2", "#059669",
      "#65A30D", "#D97706", "#EA580C", "#DC2626", "#DB2777",
      "#7C3AED", "#6B7280"
    ];
    openModal(`
      <h3 style="margin:0">${isBn ? "লেখার রঙ নির্বাচন করুন" : "Text Color"}</h3>
      <div class="color-swatch-row">
        ${swatches.map((hex) => `<button type="button" class="color-swatch-btn" data-hex="${hex}" style="background:${hex}" aria-label="${hex}"></button>`).join("")}
      </div>
      <div style="display:flex;gap:8px;justify-content:flex-end;margin-top:8px">
        <button id="m-col-reset" class="btn-secondary">${isBn ? "ডিফল্ট" : "Default"}</button>
        <button id="m-col-cancel" class="btn-secondary">${t("cancel")}</button>
      </div>
    `);
    const applyHex = (hex) => {
      closeModal();
      bodyEl.focus();
      if (savedRange) {
        const s = window.getSelection();
        s.removeAllRanges();
        s.addRange(savedRange);
      }
      if (hex) document.execCommand("foreColor", false, hex);
      else document.execCommand("removeFormat", false, null);
      markDirty();
    };
    document.querySelectorAll(".color-swatch-btn").forEach((b) => (b.onclick = () => applyHex(b.dataset.hex)));
    $("m-col-reset").onclick = () => applyHex(null);
    $("m-col-cancel").onclick = closeModal;
  }

  function convertBijoyTextInEditor() {
    const sel = window.getSelection();
    if (sel && sel.rangeCount && !sel.isCollapsed && bodyEl.contains(sel.anchorNode)) {
      const text = sel.toString();
      const { text: converted, converted: changed } = autoConvertIfBijoy(text);
      if (changed) {
        document.execCommand("insertText", false, converted);
        markDirty();
        showToast(t("bijoyConverted"));
      } else {
        const forced = convertBijoyToUnicode(text);
        if (forced !== text) {
          document.execCommand("insertText", false, forced);
          markDirty();
          showToast(t("bijoyConverted"));
        } else {
          showToast(isBn ? "বিজয় (SutonnyMJ) লেখা পাওয়া যায়নি।" : "No Bijoy text detected.");
        }
      }
      return;
    }
    const walker = document.createTreeWalker(bodyEl, NodeFilter.SHOW_TEXT, null);
    let node;
    let anyChanged = false;
    while ((node = walker.nextNode())) {
      const orig = node.nodeValue || "";
      const { text: conv, converted: changed } = autoConvertIfBijoy(orig);
      if (changed) {
        node.nodeValue = conv;
        anyChanged = true;
      }
    }
    if (anyChanged) {
      markDirty();
      showToast(t("bijoyConverted"));
    } else {
      showToast(isBn ? "রূপান্তরের জন্য বিজয় (SutonnyMJ) লেখা পাওয়া যায়নি।" : "No Bijoy (SutonnyMJ) text detected.");
    }
  }

  // Automatic Bijoy -> Unicode conversion on paste for both Title and Body
  titleEl.addEventListener("paste", (e) => {
    const text = e.clipboardData?.getData("text/plain") || "";
    const { text: converted, converted: changed } = autoConvertIfBijoy(text);
    if (changed) {
      e.preventDefault();
      const start = titleEl.selectionStart || 0;
      const end = titleEl.selectionEnd || 0;
      const val = titleEl.value;
      titleEl.value = val.slice(0, start) + converted + val.slice(end);
      titleEl.selectionStart = titleEl.selectionEnd = start + converted.length;
      markDirty();
      showToast(t("bijoyConverted"));
    }
  });
  titleEl.addEventListener("input", markDirty);

  bodyEl.addEventListener("paste", (e) => {
    const html = e.clipboardData?.getData("text/html") || "";
    const text = e.clipboardData?.getData("text/plain") || "";
    const isRich = Boolean(
      html && /<(b|strong|i|em|u|s|strike|del|h[1-6]|table|ul|ol|li|blockquote|sup|sub|mark|a\s|hr)|style=|page-break|mso-|SutonnyMJ/i.test(html)
    );
    if (isRich) {
      e.preventDefault();
      const { html: cleanHtml, convertedBijoy } = sanitizeWordHtml(html, (txt, inSutonny) => {
        if (inSutonny) {
          const conv = convertBijoyToUnicode(txt);
          return { text: conv, converted: conv !== txt };
        }
        return autoConvertIfBijoy(txt);
      });
      if (cleanHtml) {
        document.execCommand("insertHTML", false, cleanHtml);
        markDirty();
        showToast(
          convertedBijoy
            ? (isBn ? "ফরম্যাটিং সহ পেস্ট হয়েছে এবং বিজয়→ইউনিকোড হয়েছে।" : "Pasted with Word formatting & converted Bijoy text.")
            : (isBn ? "ওয়ার্ড ফরম্যাটিং সহ লেখা পেস্ট হয়েছে।" : "Pasted with rich formatting preserved.")
        );
        return;
      }
    }
    const { text: converted, converted: changed } = autoConvertIfBijoy(text);
    if (changed) {
      e.preventDefault();
      document.execCommand("insertText", false, converted);
      markDirty();
      showToast(t("bijoyConverted"));
    }
  });

  // Live checklist Enter continuation & checkbox toggle
  bodyEl.addEventListener("change", (e) => {
    if (e.target.matches('input[type="checkbox"]')) {
      e.target.closest(".wysiwyg-check")?.classList.toggle("checked", e.target.checked);
      markDirty();
    }
  });

  bodyEl.addEventListener("keydown", (e) => {
    if (e.key !== "Enter" || e.shiftKey) return;
    const sel = window.getSelection();
    if (!sel || !sel.rangeCount) return;
    const checkRow = (sel.anchorNode.nodeType === 1 ? sel.anchorNode : sel.anchorNode.parentElement)?.closest?.(".wysiwyg-check");
    if (!checkRow) return;

    e.preventDefault();
    const span = checkRow.querySelector(".wysiwyg-check-text");
    const text = (span?.textContent || "").replace(/\u00a0/g, " ").trim();
    if (!text) {
      const p = document.createElement("p");
      p.innerHTML = "<br>";
      checkRow.replaceWith(p);
      const r = document.createRange();
      r.setStart(p, 0);
      r.collapse(true);
      sel.removeAllRanges();
      sel.addRange(r);
      markDirty();
      return;
    }
    insertChecklistItem(checkRow);
  });

  bodyEl.addEventListener("input", () => {
    markDirty();
    updateToolbarActiveStates();
  });
  bodyEl.addEventListener("keyup", updateToolbarActiveStates);
  bodyEl.addEventListener("mouseup", updateToolbarActiveStates);

  // Find & Replace bar wiring
  $("ed-find-close-btn").onclick = () => $("ed-find-bar").classList.add("hidden");
  $("ed-replace-all-btn").onclick = () => {
    const findStr = $("ed-find-input").value;
    const repStr = $("ed-replace-input").value;
    const icase = $("ed-find-icase").checked;
    if (!findStr) return;
    const escaped = findStr.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const rx = new RegExp(escaped, icase ? "gi" : "g");
    const walker = document.createTreeWalker(bodyEl, NodeFilter.SHOW_TEXT, null);
    let node;
    let total = 0;
    while ((node = walker.nextNode())) {
      const matches = node.nodeValue.match(rx);
      if (matches) {
        total += matches.length;
        node.nodeValue = node.nodeValue.replace(rx, repStr);
      }
    }
    if (total > 0) markDirty();
    showToast(isBn ? `${total} টি জায়গায় পরিবর্তন করা হয়েছে` : `Replaced ${total} occurrence(s)`);
  };

  container.querySelectorAll(".tool-btn").forEach((btn) => {
    btn.addEventListener("mousedown", (e) => e.preventDefault());
    btn.onclick = () => {
      const act = btn.dataset.act;
      bodyEl.focus();
      switch (act) {
        case "undo": document.execCommand("undo", false, null); break;
        case "redo": document.execCommand("redo", false, null); break;
        case "normal": document.execCommand("formatBlock", false, "p"); break;
        case "h1": toggleBlockTag("h1"); return;
        case "h2": toggleBlockTag("h2"); return;
        case "h3": toggleBlockTag("h3"); return;
        case "quote": toggleBlockTag("blockquote"); return;
        case "bold": document.execCommand("bold", false, null); break;
        case "italic": document.execCommand("italic", false, null); break;
        case "underline": document.execCommand("underline", false, null); break;
        case "strike": document.execCommand("strikeThrough", false, null); break;
        case "highlight": {
          const curBg = (document.queryCommandValue("hiliteColor") || document.queryCommandValue("backColor") || "").toLowerCase();
          const isYellow = curBg.includes("254, 240, 138") || curBg.includes("#fef08a") || curBg.includes("yellow");
          document.execCommand("hiliteColor", false, isYellow ? "transparent" : "#fef08a");
          break;
        }
        case "color": openColorSwatchModal(); return;
        case "sup": document.execCommand("superscript", false, null); break;
        case "sub": document.execCommand("subscript", false, null); break;
        case "code": {
          const sel = window.getSelection();
          const txt = sel ? sel.toString() : "";
          document.execCommand("insertHTML", false, `<code class="rich-code">${esc(txt || "code")}</code>&nbsp;`);
          break;
        }
        case "clear": document.execCommand("removeFormat", false, null); break;
        case "align-left": document.execCommand("justifyLeft", false, null); break;
        case "align-center": document.execCommand("justifyCenter", false, null); break;
        case "align-right": document.execCommand("justifyRight", false, null); break;
        case "align-justify": document.execCommand("justifyFull", false, null); break;
        case "bullet": document.execCommand("insertUnorderedList", false, null); break;
        case "numbered": document.execCommand("insertOrderedList", false, null); break;
        case "checkbox": insertChecklistItem(); return;
        case "outdent": document.execCommand("outdent", false, null); break;
        case "indent": document.execCommand("indent", false, null); break;
        case "font": {
          const next = state.editorFontFamily === "SANS" ? "SERIF" : state.editorFontFamily === "SERIF" ? "MONO" : "SANS";
          state.editorFontFamily = next;
          applyEditorFont();
          break;
        }
        case "size-dec":
          state.editorFontSizeScale = Math.max(0.8, Number((state.editorFontSizeScale - 0.1).toFixed(1)));
          applyEditorFont();
          break;
        case "size-inc":
          state.editorFontSizeScale = Math.min(1.5, Number((state.editorFontSizeScale + 0.1).toFixed(1)));
          applyEditorFont();
          break;
        case "table": {
          const tblHtml = `<table class="rich-table wysiwyg-table"><tbody><tr><th>শিরোনাম ১</th><th>শিরোনাম ২</th></tr><tr><td>তথ্য ১</td><td>তথ্য ২</td></tr></tbody></table><p><br></p>`;
          document.execCommand("insertHTML", false, tblHtml);
          break;
        }
        case "divider":
          document.execCommand("insertHTML", false, `<hr class="rich-divider" /><p><br></p>`);
          break;
        case "page-break":
          document.execCommand(
            "insertHTML",
            false,
            `<div class="wysiwyg-page-break" contenteditable="false" data-page-break="true"><span>— পাতা বিরতি / Page Break —</span></div><p><br></p>`
          );
          showToast(isBn ? "নতুন পাতা বিরতি (Page Break) যুক্ত হয়েছে।" : "Page break inserted.");
          break;
        case "timestamp": {
          const stamp = new Date().toLocaleString(isBn ? "bn-BD" : "en-US", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });
          document.execCommand("insertText", false, stamp + " ");
          break;
        }
        case "find":
          $("ed-find-bar").classList.toggle("hidden");
          if (!$("ed-find-bar").classList.contains("hidden")) $("ed-find-input").focus();
          return;
        case "bijoy":
          convertBijoyTextInEditor();
          return;
        case "link": {
          const sel = window.getSelection();
          const savedRange = sel && sel.rangeCount ? sel.getRangeAt(0).cloneRange() : null;
          const selectedText = savedRange ? savedRange.toString().trim() : "";
          const label = prompt(isBn ? "লিংকের লেখা:" : "Link label:", selectedText || "Reference");
          if (label === null) return;
          const url = prompt(isBn ? "URL লিখুন:" : "Enter URL:", "https://");
          if (url && /^https?:\/\//i.test(url)) {
            bodyEl.focus();
            if (savedRange) {
              sel.removeAllRanges();
              sel.addRange(savedRange);
            }
            document.execCommand(
              "insertHTML",
              false,
              `<a href="${esc(url)}" target="_blank" rel="noopener noreferrer" class="rich-link">${esc(label || url)}</a>&nbsp;`
            );
          }
          break;
        }
      }
      markDirty();
      updateToolbarActiveStates();
    };
  });

  $("ed-export-pdf").onclick = () => {
    const doc = editorElementToRichDoc(bodyEl, state.editorFontFamily, state.editorFontSizeScale);
    printNoteAsPdf(titleEl.value.trim() || "Note", JSON.stringify(doc));
  };
  $("ed-export-word").onclick = () => {
    const doc = editorElementToRichDoc(bodyEl, state.editorFontFamily, state.editorFontSizeScale);
    exportNoteAsWordDoc(titleEl.value.trim() || "Note", JSON.stringify(doc));
  };
  $("ed-back").onclick = () => {
    state.editorContext = null;
    render();
  };
  $("ed-save").onclick = () => saveCurrentEditorNote(true);
}

function exportNoteAsWordDoc(title, bodyJson) {
  const safeBase = (title || "Note").replace(/[\\/:*?"<>|]+/g, "_").slice(0, 60) || "Note";
  const html = buildWordDocHtml(title, bodyJson);
  const blob = new Blob(["\ufeff", html], { type: "application/msword;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `${safeBase}.doc`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1500);
}

function printNoteAsPdf(title, bodyJson) {
  const html = buildPrintableNoteHtml(title, bodyJson);
  const win = window.open("", "_blank");
  if (!win) {
    showToast(lang() === "BN" ? "পপ-আপ ব্লক করা হয়েছে। অনুগ্রহ করে পপ-আপ অনুমতি দিন।" : "Pop-up blocked. Allow pop-ups to export PDF.");
    return;
  }
  win.document.open();
  win.document.write(html);
  win.document.close();
}

function wireInlineSearch(inputId, listRoot, cardSelector, emptyElId) {
  const input = $(inputId);
  if (!input || !listRoot) return;
  input.oninput = () => {
    const q = input.value.trim().toLowerCase();
    const cards = listRoot.querySelectorAll(cardSelector);
    let visible = 0;
    cards.forEach((card) => {
      const hay = (card.dataset.searchText || card.textContent || "").toLowerCase();
      const match = !q || hay.includes(q);
      card.classList.toggle("hidden", !match);
      if (match) visible++;
    });
    const emptyEl = emptyElId ? $(emptyElId) : null;
    if (emptyEl) emptyEl.classList.toggle("hidden", visible > 0 || !q);
  };
}

async function saveCurrentEditorNote(closeAfter = true) {
  const ctx = state.editorContext;
  if (!ctx) return;
  const title = $("ed-title")?.value.trim() || "শিরোনামহীন নোট";
  const bodyEl = $("ed-body");
  const doc = bodyEl
    ? editorElementToRichDoc(bodyEl, state.editorFontFamily, state.editorFontSizeScale)
    : { blocks: [], fontFamily: state.editorFontFamily, fontSizeScale: state.editorFontSizeScale };
  const bodyJson = JSON.stringify(doc);
  const plainTextPreview = toPlainPreview(doc);
  const now = Date.now();

  state.snapshot.notes = state.snapshot.notes || [];
  const existing = ctx.noteId ? state.snapshot.notes.find((n) => n.id === ctx.noteId) : null;
  if (existing) {
    Object.assign(existing, {
      title,
      bodyJson,
      plainTextPreview,
      updatedAt: now,
      version: (existing.version || 1) + 1
    });
  } else {
    const newId = crypto.randomUUID();
    state.snapshot.notes.push({
      id: newId,
      parentType: ctx.parentType,
      parentId: ctx.parentId,
      title,
      bodyJson,
      plainTextPreview,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
      version: 1,
      syncState: "SYNCED",
      localSaveState: "SAVED",
      checksum: ""
    });
    ctx.noteId = newId;
  }
  state.unsavedWork = false;
  if (closeAfter) {
    state.editorContext = null;
    render();
  } else if ($("ed-status")) {
    $("ed-status").textContent = "Saved ✓";
  }
  await pushSnapshotToDrive();
}

function attachNoteCheckboxHandlers(scopeEl) {
  scopeEl.querySelectorAll(".note-cb-toggle").forEach((cb) => {
    cb.onchange = async () => {
      const note = (state.snapshot.notes || []).find((n) => n.id === cb.dataset.noteId);
      if (!note) return;
      const doc = decodeBodyJson(note.bodyJson);
      const idx = Number(cb.dataset.blockIdx);
      if (doc.blocks[idx]) {
        doc.blocks[idx].checked = cb.checked;
        note.bodyJson = JSON.stringify(doc);
        note.plainTextPreview = toPlainPreview(doc);
        note.updatedAt = Date.now();
        render();
        await pushSnapshotToDrive();
      }
    };
  });
}

// --- Screen Renderers ---
function renderHome(container, query, data) {
  $("page-title").textContent = t("appName");
  const { cats, tasks, notes, files } = data;
  const now = Date.now();
  const weekAhead = now + 7 * 24 * 3600 * 1000;

  if (query) {
    const mCats = cats.filter((c) => c.name.toLowerCase().includes(query));
    const mTasks = tasks.filter((x) => x.title.toLowerCase().includes(query) || (x.description || "").toLowerCase().includes(query));
    const mNotes = notes.filter((n) => n.title.toLowerCase().includes(query) || (n.plainTextPreview || "").toLowerCase().includes(query));
    const mFiles = files.filter((f) => (f.displayName || "").toLowerCase().includes(query));
    container.innerHTML = `
      <div class="section-head"><h3>সার্চ ফলাফল (${mCats.length + mTasks.length + mNotes.length + mFiles.length})</h3></div>
      <div class="list-stack">
        ${mCats.map((c) => `<div class="card sr-cat" data-id="${esc(c.id)}" style="cursor:pointer">📁 <strong>${esc(c.name)}</strong> (${t("knowledge")})</div>`).join("")}
        ${mTasks.map((x) => `<div class="card sr-task" data-id="${esc(x.id)}" style="cursor:pointer">☑️ <strong>${esc(x.title)}</strong> (${statusLabel(x.status)})</div>`).join("")}
        ${mNotes.map((n) => `<div class="card sr-note" data-pt="${esc(n.parentType)}" data-pid="${esc(n.parentId)}" style="cursor:pointer">📝 <strong>${esc(n.title)}</strong><div class="muted-text" style="font-size:12px">${esc(n.plainTextPreview)}</div></div>`).join("")}
        ${mFiles.map((f) => `<div class="card sr-file" data-did="${esc(f.driveFileId)}" data-name="${esc(f.originalFilename)}" style="cursor:pointer">📎 <strong>${esc(f.displayName)}</strong> (${formatBytes(f.sizeBytes)})</div>`).join("")}
      </div>
    `;
    container.querySelectorAll(".sr-cat").forEach((el) => (el.onclick = () => setRoute("knowledge", { categoryId: el.dataset.id })));
    container.querySelectorAll(".sr-task").forEach((el) => (el.onclick = () => setRoute("tasks", { taskId: el.dataset.id })));
    container.querySelectorAll(".sr-note").forEach((el) => (el.onclick = () => el.dataset.pt === "CATEGORY" ? setRoute("knowledge", { categoryId: el.dataset.pid }) : setRoute("tasks", { taskId: el.dataset.pid })));
    container.querySelectorAll(".sr-file").forEach((el) => (el.onclick = () => drive.downloadBlobToBrowser(el.dataset.did, el.dataset.name)));
    return;
  }

  const completed = tasks.filter((x) => x.status === "COMPLETED").length;
  const inProg = tasks.filter((x) => x.status === "IN_PROGRESS").length;
  const pending = tasks.filter((x) => x.status === "PENDING").length;
  const overdue = tasks.filter((x) => x.deadline && x.deadline < now && x.status !== "COMPLETED").length;
  const upcoming = tasks.filter((x) => x.deadline && x.deadline >= now && x.deadline <= weekAhead && x.status !== "COMPLETED").length;

  const recent = [
    ...notes.map((n) => ({ type: "NOTE", title: n.title, sub: "নোট", time: n.updatedAt, parentType: n.parentType, parentId: n.parentId })),
    ...tasks.map((x) => ({ type: "TASK", title: x.title, sub: `টাস্ক • ${statusLabel(x.status)}`, time: x.updatedAt, id: x.id })),
    ...files.map((f) => ({ type: "FILE", title: f.displayName, sub: "ফাইল যোগ হয়েছে", time: f.updatedAt, driveFileId: f.driveFileId, name: f.originalFilename }))
  ].sort((a, b) => (b.time || 0) - (a.time || 0)).slice(0, 6);

  container.innerHTML = `
    <div class="bento-hero">
      <div id="home-go-kb" class="bento-card bento-blue">
        <div style="font-size:22px">📚</div>
        <div style="font-weight:800;font-size:17px">${t("knowledgeBase")}</div>
        <div style="font-size:13px;opacity:.92">${cats.length} ${t("categoriesCount")} • ${notes.length} ${t("notesCount")}</div>
      </div>
      <div id="home-go-tasks" class="bento-card bento-green">
        <div style="font-size:22px">☑️</div>
        <div style="font-weight:800;font-size:17px">${t("taskManagement")}</div>
        <div style="font-size:13px;opacity:.92">${tasks.length} ${t("tasksCount")}</div>
      </div>
    </div>

    <div class="section-head">
      <h3>${t("taskOverview")}</h3>
      <button id="home-new-task" class="btn-primary btn-sm">${t("newTask")}</button>
    </div>

    <div class="grid-cards">
      <div class="card stat-card" data-filter="ALL"><span class="stat-icon">📋</span><div class="stat-num">${tasks.length}</div><div class="stat-label">${t("total")}</div></div>
      <div class="card stat-card" data-filter="IN_PROGRESS"><span class="stat-icon">🔄</span><div class="stat-num">${inProg}</div><div class="stat-label">${t("inProgress")}</div></div>
      <div class="card stat-card" data-filter="COMPLETED"><span class="stat-icon">✅</span><div class="stat-num" style="color:var(--success)">${completed}</div><div class="stat-label">${t("completed")}</div></div>
      <div class="card stat-card" data-filter="PENDING"><span class="stat-icon">⏸️</span><div class="stat-num" style="color:var(--warning)">${pending}</div><div class="stat-label">${t("pending")}</div></div>
      <div class="card stat-card" data-filter="OVERDUE"><span class="stat-icon">⚠️</span><div class="stat-num" style="color:var(--danger)">${overdue}</div><div class="stat-label">${t("overdue")}</div></div>
      <div class="card stat-card" data-filter="UPCOMING"><span class="stat-icon">📅</span><div class="stat-num" style="color:#6b3fa0">${upcoming}</div><div class="stat-label">${t("upcoming")}</div></div>
    </div>

    <div class="section-head"><h3>${t("recentActivities")}</h3></div>
    <div class="list-stack">
      ${recent.length ? recent.map((r, i) => `
        <div class="card recent-row" data-idx="${i}" style="display:flex;justify-content:space-between;align-items:center;gap:10px;cursor:pointer">
          <div>
            <div style="font-weight:700">${r.type === "NOTE" ? "📄" : r.type === "TASK" ? "✅" : "📎"} ${esc(r.title)}</div>
            <div class="muted-text" style="font-size:12px">${esc(r.sub)}</div>
          </div>
          <div class="muted-text" style="font-size:12px;white-space:nowrap">${formatRelative(r.time)}</div>
        </div>
      `).join("") : `<div class="card muted-text">এখনো কোনো সাম্প্রতিক কার্যক্রম নেই।</div>`}
    </div>
  `;

  $("home-go-kb").onclick = () => setRoute("knowledge");
  $("home-go-tasks").onclick = () => setRoute("tasks");
  $("home-new-task").onclick = () => showTaskModal();
  container.querySelectorAll(".stat-card").forEach((el) => {
    el.onclick = () => setRoute("tasks", { taskFilter: el.dataset.filter });
  });
  container.querySelectorAll(".recent-row").forEach((el) => {
    el.onclick = () => {
      const r = recent[Number(el.dataset.idx)];
      if (!r) return;
      if (r.type === "TASK") setRoute("tasks", { taskId: r.id });
      else if (r.type === "NOTE") r.parentType === "CATEGORY" ? setRoute("knowledge", { categoryId: r.parentId }) : setRoute("tasks", { taskId: r.parentId });
      else if (r.type === "FILE") drive.downloadBlobToBrowser(r.driveFileId, r.name);
    };
  });
}

function renderKnowledge(container, query, data) {
  const { cats, notes, files } = data;
  if (state.selectedCategoryId) {
    const cat = cats.find((c) => c.id === state.selectedCategoryId);
    if (!cat) {
      state.selectedCategoryId = null;
      return renderKnowledge(container, query, data);
    }
    $("page-title").textContent = cat.name;
    const catNotes = notes.filter((n) => n.parentType === "CATEGORY" && n.parentId === cat.id);
    const catFiles = files.filter((f) => f.parentType === "CATEGORY" && f.parentId === cat.id);
    const catColor = colorLongToCss(cat.colorHex);
    const catEmoji = resolveCategoryIconHtml(cat.iconName);
    const catKey = "CATEGORY:" + cat.id;
    const headingOnly = isHeadingOnly(catKey);

    container.innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:10px">
        <button id="back-kb" class="btn-secondary">${t("back")}</button>
        <div style="display:flex;gap:8px">
          <button id="cat-edit-btn" class="btn-secondary">${t("edit")}</button>
          <button id="cat-del-btn" class="btn-danger">${t("del")}</button>
        </div>
      </div>

      <div class="card" style="display:flex;align-items:center;gap:12px;margin-bottom:8px">
        <div class="cat-icon-box" style="background:${catColor}22;color:${catColor}">${catEmoji}</div>
        <div>
          <div style="font-size:18px;font-weight:800">${esc(cat.name)}</div>
          <div class="muted-text" style="font-size:13px">${esc(cat.description || `${catNotes.length} ${t("notesCount")} • ${catFiles.length} ${t("files")}`)}</div>
        </div>
      </div>

      <div class="tabs-row">
        <button class="tab-btn ${state.categoryTab === "notes" ? "active" : ""}" data-tab="notes">${t("notes")} (${catNotes.length})</button>
        <button class="tab-btn ${state.categoryTab === "files" ? "active" : ""}" data-tab="files">${t("files")} (${catFiles.length})</button>
      </div>

      ${state.categoryTab === "notes" ? `
        <div style="margin-bottom:10px;display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
          <div class="view-switcher" role="group" aria-label="Note display mode">
            <button id="cat-mode-full" class="chip-btn ${!headingOnly ? "active" : ""}">${t("fullNote")}</button>
            <button id="cat-mode-heading" class="chip-btn ${headingOnly ? "active" : ""}">${t("headingOnly")}</button>
          </div>
          <button id="cat-add-note" class="btn-primary">${t("newNote")}</button>
        </div>
        ${catNotes.length ? `<input id="cat-notes-search" type="search" class="inline-search-input" placeholder="${lang() === "BN" ? "নোটের শিরোনাম বা লেখা দিয়ে খুঁজুন..." : "Search notes by title or content..."}" />` : ""}
        <div id="cat-notes-list" class="list-stack">
          ${catNotes.length ? catNotes.map((n) => {
            const expanded = !headingOnly || state.expandedNoteIds.has(n.id);
            const hay = esc(`${n.title || ""} ${n.plainTextPreview || ""}`);
            return `
            <div class="card searchable-note-card" data-search-text="${hay}">
              <div class="${headingOnly ? "note-card-header-clickable" : ""}" data-toggle-note="${esc(n.id)}" style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px;${expanded ? "margin-bottom:8px" : ""}">
                <div>
                  <div style="font-weight:800;font-size:16px">${headingOnly ? (expanded ? "▾ " : "▸ ") : ""}${esc(n.title)}</div>
                  <div class="muted-text" style="font-size:12px">${formatRelative(n.updatedAt)}</div>
                </div>
                <div style="display:flex;gap:6px;flex-wrap:wrap">
                  <button class="btn-secondary btn-sm note-pdf-btn" data-id="${esc(n.id)}" title="PDF / Print">🖨️</button>
                  <button class="btn-secondary btn-sm note-word-btn" data-id="${esc(n.id)}" title="Word (.doc)">📝</button>
                  <button class="btn-secondary btn-sm note-edit-btn" data-id="${esc(n.id)}">${t("edit")}</button>
                  <button class="btn-danger btn-sm note-del-btn" data-id="${esc(n.id)}">${t("del")}</button>
                </div>
              </div>
              ${expanded ? `<div>${renderRichBlocksHtml(n.bodyJson, n.id)}</div>` : ""}
            </div>
          `;
          }).join("") : `<div class="card muted-text">${t("noNotes")}</div>`}
        </div>
        <div id="cat-notes-no-match" class="card muted-text hidden">${lang() === "BN" ? "খুঁজে কোনো নোট পাওয়া যায়নি।" : "No matching notes found."}</div>
      ` : `
        <div id="pc-dropzone" class="dropzone">
          <div style="font-weight:600;margin-bottom:8px">ফাইল ড্র্যাগ করে ছাড়ুন অথবা ব্রাউজ করুন (সরাসরি Google Drive-এ আপলোড হবে)</div>
          <div style="display:flex;gap:8px;justify-content:center;flex-wrap:wrap">
            <label class="btn-primary" style="cursor:pointer">ফাইল নির্বাচন <input id="pc-file-input" type="file" multiple hidden /></label>
            <label class="btn-secondary" style="cursor:pointer">ফোল্ডার আপলোড <input id="pc-folder-input" type="file" webkitdirectory multiple hidden /></label>
          </div>
        </div>
        ${catFiles.length ? `<input id="cat-files-search" type="search" class="inline-search-input" placeholder="${lang() === "BN" ? "ফাইলের নাম বা ধরন দিয়ে খুঁজুন..." : "Search files by name or type..."}" />` : ""}
        <div id="cat-files-list" class="list-stack">
          ${catFiles.length ? catFiles.map((f) => `
            <div class="card searchable-file-card" data-search-text="${esc(`${f.displayName || ""} ${f.originalFilename || ""} ${f.extension || ""}`)}" style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
              <div>
                <div style="font-weight:700">📎 ${esc(f.displayName)}</div>
                <div class="muted-text" style="font-size:12px">${formatBytes(f.sizeBytes)} • ${esc((f.extension || "FILE").toUpperCase())} • ☁️ Cloud</div>
              </div>
              <div style="display:flex;gap:6px">
                <button class="btn-secondary btn-sm dl-btn" data-id="${esc(f.driveFileId)}" data-name="${esc(f.originalFilename)}">${t("download")}</button>
                <button class="btn-danger btn-sm file-del-btn" data-id="${esc(f.id)}">${t("del")}</button>
              </div>
            </div>
          `).join("") : `<div class="card muted-text">${t("noFiles")}</div>`}
        </div>
        <div id="cat-files-no-match" class="card muted-text hidden">${lang() === "BN" ? "খুঁজে কোনো ফাইল পাওয়া যায়নি।" : "No matching files found."}</div>
      `}
    `;

    $("back-kb").onclick = () => { state.selectedCategoryId = null; render(); };
    $("cat-edit-btn").onclick = () => showCategoryModal(cat);
    $("cat-del-btn").onclick = async () => {
      if (!confirm(`"${cat.name}" ক্যাটাগরিটি রিসাইকেল বিনে পাঠাবেন?`)) return;
      softDeleteRecord(cat);
      state.selectedCategoryId = null;
      render();
      await pushSnapshotToDrive();
    };
    container.querySelectorAll(".tab-btn").forEach((tb) => {
      tb.onclick = () => { state.categoryTab = tb.dataset.tab; render(); };
    });

    if (state.categoryTab === "notes") {
      $("cat-mode-full").onclick = () => { setHeadingOnly(catKey, false); render(); };
      $("cat-mode-heading").onclick = () => { setHeadingOnly(catKey, true); render(); };
      $("cat-add-note").onclick = () => openNoteEditor("CATEGORY", cat.id, null);
      container.querySelectorAll(".note-card-header-clickable").forEach((hdr) => {
        hdr.onclick = (e) => {
          if (e.target.closest("button")) return;
          toggleNoteExpanded(hdr.dataset.toggleNote);
          render();
        };
      });
      container.querySelectorAll(".note-pdf-btn").forEach((b) => {
        b.onclick = () => {
          const n = catNotes.find((x) => x.id === b.dataset.id);
          if (n) printNoteAsPdf(n.title, n.bodyJson);
        };
      });
      container.querySelectorAll(".note-word-btn").forEach((b) => {
        b.onclick = () => {
          const n = catNotes.find((x) => x.id === b.dataset.id);
          if (n) exportNoteAsWordDoc(n.title, n.bodyJson);
        };
      });
      container.querySelectorAll(".note-edit-btn").forEach((b) => {
        b.onclick = () => openNoteEditor("CATEGORY", cat.id, b.dataset.id);
      });
      container.querySelectorAll(".note-del-btn").forEach((b) => {
        b.onclick = async () => {
          const n = state.snapshot.notes.find((x) => x.id === b.dataset.id);
          if (n && confirm("নোটটি মুছবেন?")) {
            softDeleteRecord(n);
            render();
            await pushSnapshotToDrive();
          }
        };
      });
      wireInlineSearch("cat-notes-search", $("cat-notes-list"), ".searchable-note-card", "cat-notes-no-match");
      attachNoteCheckboxHandlers(container);
    } else {
      $("pc-file-input").onchange = (e) => handlePcUpload(e.target.files, "CATEGORY", cat.id, cat.number, cat.name);
      $("pc-folder-input").onchange = (e) => handlePcUpload(e.target.files, "CATEGORY", cat.id, cat.number, cat.name);
      const dz = $("pc-dropzone");
      dz.ondragover = (e) => e.preventDefault();
      dz.ondrop = (e) => { e.preventDefault(); handlePcUpload(e.dataTransfer.files, "CATEGORY", cat.id, cat.number, cat.name); };
      container.querySelectorAll(".dl-btn").forEach((b) => (b.onclick = () => drive.downloadBlobToBrowser(b.dataset.id, b.dataset.name)));
      container.querySelectorAll(".file-del-btn").forEach((b) => {
        b.onclick = async () => {
          const f = state.snapshot.files.find((x) => x.id === b.dataset.id);
          if (f && confirm("ফাইলটি মুছবেন?")) {
            softDeleteRecord(f);
            render();
            await pushSnapshotToDrive();
          }
        };
      });
      wireInlineSearch("cat-files-search", $("cat-files-list"), ".searchable-file-card", "cat-files-no-match");
    }
    return;
  }

  $("page-title").textContent = t("knowledgeBase");
  const visibleCats = query ? cats.filter((c) => c.name.toLowerCase().includes(query)) : cats;
  const catGridClass = state.categoryView === "list" ? "kb-list" : state.categoryView === "tiles" ? "kb-tiles" : "kb-grid";
  container.innerHTML = `
    <div class="section-head" style="margin-top:0;flex-wrap:wrap;gap:8px">
      <h3>${t("knowledgeBase")} (${visibleCats.length})</h3>
      <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
        <div class="view-switcher">
          <button id="cat-view-grid" class="chip-btn ${state.categoryView === "grid" ? "active" : ""}">গ্রিড</button>
          <button id="cat-view-tiles" class="chip-btn ${state.categoryView === "tiles" ? "active" : ""}">টাইলস</button>
          <button id="cat-view-list" class="chip-btn ${state.categoryView === "list" ? "active" : ""}">লিস্ট</button>
        </div>
        <button id="add-cat-btn" class="btn-primary">${t("newCategory")}</button>
      </div>
    </div>
    ${visibleCats.length === 0 ? `<div class="card muted-text">${t("noCategories")}</div>` : `
      <div class="${catGridClass}">
        ${visibleCats.map((c) => {
          const col = colorLongToCss(c.colorHex);
          const emoji = resolveCategoryIconHtml(c.iconName);
          const cNotes = notes.filter((n) => n.parentType === "CATEGORY" && n.parentId === c.id).length;
          return `
            <div class="card cat-card" data-id="${esc(c.id)}">
              <div class="cat-icon-box" style="background:${col}1f;color:${col}">${emoji}</div>
              <div>
                <div style="font-weight:700;font-size:15px">${esc(c.name)}</div>
                <div class="muted-text" style="font-size:11px">${cNotes} ${t("notesCount")}</div>
              </div>
            </div>
          `;
        }).join("")}
      </div>
    `}
  `;

  $("add-cat-btn").onclick = () => showCategoryModal();
  $("cat-view-grid").onclick = () => { state.categoryView = "grid"; localStorage.setItem("ip_cat_view", "grid"); render(); };
  $("cat-view-tiles").onclick = () => { state.categoryView = "tiles"; localStorage.setItem("ip_cat_view", "tiles"); render(); };
  $("cat-view-list").onclick = () => { state.categoryView = "list"; localStorage.setItem("ip_cat_view", "list"); render(); };
  container.querySelectorAll(".cat-card").forEach((el) => {
    el.onclick = () => {
      const catId = el.dataset.id;
      const hasNotes = notes.some((n) => n.parentType === "CATEGORY" && n.parentId === catId);
      const hasFiles = files.some((f) => f.parentType === "CATEGORY" && f.parentId === catId);
      state.selectedCategoryId = catId;
      state.categoryTab = !hasNotes && hasFiles ? "files" : "notes";
      render();
    };
  });
}

function renderTasks(container, query, data) {
  const { cats, tasks, notes, files } = data;
  if (state.selectedTaskId) {
    const task = tasks.find((x) => x.id === state.selectedTaskId);
    if (!task) {
      state.selectedTaskId = null;
      return renderTasks(container, query, data);
    }
    $("page-title").textContent = task.title;
    const linkedCat = cats.find((c) => c.id === task.categoryId);
    const taskNotes = notes.filter((n) => n.parentType === "TASK" && n.parentId === task.id);
    const taskFiles = files.filter((f) => f.parentType === "TASK" && f.parentId === task.id);

    const taskKey = "TASK:" + task.id;
    const headingOnly = isHeadingOnly(taskKey);

    container.innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:10px">
        <button id="back-tasks" class="btn-secondary">${t("back")}</button>
        <div style="display:flex;gap:8px">
          <button id="t-edit-btn" class="btn-secondary">${t("edit")}</button>
          <button id="t-del-btn" class="btn-danger">${t("del")}</button>
        </div>
      </div>

      <div class="card" style="margin-bottom:14px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
          <select id="t-status-select" style="font-weight:700">
            <option value="NOT_STARTED" ${task.status === "NOT_STARTED" ? "selected" : ""}>${t("notStarted")}</option>
            <option value="IN_PROGRESS" ${task.status === "IN_PROGRESS" ? "selected" : ""}>${t("inProgress")}</option>
            <option value="PENDING" ${task.status === "PENDING" ? "selected" : ""}>${t("pending")}</option>
            <option value="COMPLETED" ${task.status === "COMPLETED" ? "selected" : ""}>${t("completed")}</option>
          </select>
          ${linkedCat ? `<button id="t-open-cat" class="chip-btn">${resolveCategoryIconHtml(linkedCat.iconName)} ${esc(linkedCat.name)}</button>` : ""}
        </div>
        <div class="muted-text" style="font-size:13px;margin-top:8px">
          Start: ${formatDate(task.startDate)} • Deadline: ${formatDate(task.deadline)}
        </div>
        ${task.description ? `<p style="margin:10px 0 0">${esc(task.description)}</p>` : ""}
      </div>

      <div class="section-head" style="flex-wrap:wrap;gap:8px">
        <h3>${t("notes")} (${taskNotes.length})</h3>
        <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
          <div class="view-switcher">
            <button id="t-mode-full" class="chip-btn ${!headingOnly ? "active" : ""}">${t("fullNote")}</button>
            <button id="t-mode-heading" class="chip-btn ${headingOnly ? "active" : ""}">${t("headingOnly")}</button>
          </div>
          <button id="t-add-note" class="btn-primary btn-sm">${t("newNote")}</button>
        </div>
      </div>
      ${taskNotes.length ? `<input id="task-notes-search" type="search" class="inline-search-input" placeholder="${lang() === "BN" ? "নোটের শিরোনাম বা লেখা দিয়ে খুঁজুন..." : "Search task notes..."}" />` : ""}
      <div id="task-notes-list" class="list-stack" style="margin-bottom:16px">
        ${taskNotes.length ? taskNotes.map((n) => {
          const expanded = !headingOnly || state.expandedNoteIds.has(n.id);
          return `
          <div class="card searchable-note-card" data-search-text="${esc(`${n.title || ""} ${n.plainTextPreview || ""}`)}">
            <div class="${headingOnly ? "note-card-header-clickable" : ""}" data-toggle-note="${esc(n.id)}" style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px;${expanded ? "margin-bottom:6px" : ""}">
              <div>
                <div style="font-weight:700">${headingOnly ? (expanded ? "▾ " : "▸ ") : ""}${esc(n.title)}</div>
                <div class="muted-text" style="font-size:12px">${formatRelative(n.updatedAt)}</div>
              </div>
              <div style="display:flex;gap:6px;flex-wrap:wrap">
                <button class="btn-secondary btn-sm t-note-pdf" data-id="${esc(n.id)}" title="PDF / Print">🖨️</button>
                <button class="btn-secondary btn-sm t-note-word" data-id="${esc(n.id)}" title="Word (.doc)">📝</button>
                <button class="btn-secondary btn-sm t-note-edit" data-id="${esc(n.id)}">${t("edit")}</button>
                <button class="btn-danger btn-sm t-note-del" data-id="${esc(n.id)}">${t("del")}</button>
              </div>
            </div>
            ${expanded ? `<div>${renderRichBlocksHtml(n.bodyJson, n.id)}</div>` : ""}
          </div>
        `;
        }).join("") : `<div class="card muted-text">${t("noNotes")}</div>`}
      </div>
      <div id="task-notes-no-match" class="card muted-text hidden" style="margin-bottom:12px">${lang() === "BN" ? "খুঁজে কোনো নোট পাওয়া যায়নি।" : "No matching notes found."}</div>

      <div class="section-head">
        <h3>${t("files")} (${taskFiles.length})</h3>
        <label class="btn-primary btn-sm" style="cursor:pointer">${t("addFile")} <input id="t-file-input" type="file" multiple hidden /></label>
      </div>
      ${taskFiles.length ? `<input id="task-files-search" type="search" class="inline-search-input" placeholder="${lang() === "BN" ? "ফাইলের নাম বা ধরন দিয়ে খুঁজুন..." : "Search task files..."}" />` : ""}
      <div id="task-files-list" class="list-stack">
        ${taskFiles.length ? taskFiles.map((f) => `
          <div class="card searchable-file-card" data-search-text="${esc(`${f.displayName || ""} ${f.originalFilename || ""} ${f.extension || ""}`)}" style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
            <div>
              <div style="font-weight:700">📎 ${esc(f.displayName)}</div>
              <div class="muted-text" style="font-size:12px">${formatBytes(f.sizeBytes)} • ☁️ Cloud</div>
            </div>
            <div style="display:flex;gap:6px">
              <button class="btn-secondary btn-sm dl-btn" data-id="${esc(f.driveFileId)}" data-name="${esc(f.originalFilename)}">${t("download")}</button>
              <button class="btn-danger btn-sm t-file-del" data-id="${esc(f.id)}">${t("del")}</button>
            </div>
          </div>
        `).join("") : `<div class="card muted-text">${t("noFiles")}</div>`}
      </div>
      <div id="task-files-no-match" class="card muted-text hidden">${lang() === "BN" ? "খুঁজে কোনো ফাইল পাওয়া যায়নি।" : "No matching files found."}</div>
    `;

    $("back-tasks").onclick = () => { state.selectedTaskId = null; render(); };
    $("t-edit-btn").onclick = () => showTaskModal(task);
    $("t-del-btn").onclick = async () => {
      if (!confirm(`"${task.title}" টাস্কটি মুছবেন?`)) return;
      softDeleteRecord(task);
      state.selectedTaskId = null;
      render();
      await pushSnapshotToDrive();
    };
    $("t-status-select").onchange = async (e) => {
      task.status = e.target.value;
      task.updatedAt = Date.now();
      task.version = (task.version || 1) + 1;
      render();
      await pushSnapshotToDrive();
    };
    if ($("t-open-cat")) $("t-open-cat").onclick = () => setRoute("knowledge", { categoryId: linkedCat.id });
    $("t-mode-full").onclick = () => { setHeadingOnly(taskKey, false); render(); };
    $("t-mode-heading").onclick = () => { setHeadingOnly(taskKey, true); render(); };
    container.querySelectorAll(".note-card-header-clickable").forEach((hdr) => {
      hdr.onclick = (e) => {
        if (e.target.closest("button")) return;
        toggleNoteExpanded(hdr.dataset.toggleNote);
        render();
      };
    });
    $("t-add-note").onclick = () => openNoteEditor("TASK", task.id, null);
    container.querySelectorAll(".t-note-pdf").forEach((b) => {
      b.onclick = () => {
        const n = taskNotes.find((x) => x.id === b.dataset.id);
        if (n) printNoteAsPdf(n.title, n.bodyJson);
      };
    });
    container.querySelectorAll(".t-note-word").forEach((b) => {
      b.onclick = () => {
        const n = taskNotes.find((x) => x.id === b.dataset.id);
        if (n) exportNoteAsWordDoc(n.title, n.bodyJson);
      };
    });
    container.querySelectorAll(".t-note-edit").forEach((b) => (b.onclick = () => openNoteEditor("TASK", task.id, b.dataset.id)));
    container.querySelectorAll(".t-note-del").forEach((b) => {
      b.onclick = async () => {
        const n = state.snapshot.notes.find((x) => x.id === b.dataset.id);
        if (n && confirm("নোটটি মুছবেন?")) { softDeleteRecord(n); render(); await pushSnapshotToDrive(); }
      };
    });
    wireInlineSearch("task-notes-search", $("task-notes-list"), ".searchable-note-card", "task-notes-no-match");
    attachNoteCheckboxHandlers(container);
    $("t-file-input").onchange = (e) => handlePcUpload(e.target.files, "TASK", task.id, 0, task.title);
    container.querySelectorAll(".dl-btn").forEach((b) => (b.onclick = () => drive.downloadBlobToBrowser(b.dataset.id, b.dataset.name)));
    container.querySelectorAll(".t-file-del").forEach((b) => {
      b.onclick = async () => {
        const f = state.snapshot.files.find((x) => x.id === b.dataset.id);
        if (f && confirm("ফাইলটি মুছবেন?")) { softDeleteRecord(f); render(); await pushSnapshotToDrive(); }
      };
    });
    wireInlineSearch("task-files-search", $("task-files-list"), ".searchable-file-card", "task-files-no-match");
    return;
  }

  $("page-title").textContent = t("taskManagement");
  const now = Date.now();
  const inProg = tasks.filter((x) => x.status === "IN_PROGRESS").length;
  const pending = tasks.filter((x) => x.status === "PENDING").length;
  const completed = tasks.filter((x) => x.status === "COMPLETED").length;
  const isTaskOverdue = (x) => Boolean(x.deadline && x.deadline < now && x.status !== "COMPLETED");
  const isTaskUpcoming = (x) => Boolean(x.deadline && x.deadline >= now && x.deadline <= now + 7 * 86400000 && x.status !== "COMPLETED");
  const overdue = tasks.filter(isTaskOverdue).length;

  const filtered = tasks
    .filter((x) => {
      if (state.taskFilter === "ALL") return true;
      if (state.taskFilter === "OVERDUE") return isTaskOverdue(x);
      if (state.taskFilter === "UPCOMING") return isTaskUpcoming(x);
      return x.status === state.taskFilter;
    })
    .filter((x) => !query || x.title.toLowerCase().includes(query) || (x.description || "").toLowerCase().includes(query));

  container.innerHTML = `
    <div class="card" style="display:flex;justify-content:space-around;text-align:center;margin-bottom:14px;flex-wrap:wrap;gap:8px">
      <button type="button" class="task-stat-btn ${state.taskFilter === "ALL" ? "active" : ""}" data-k="ALL"><strong>${tasks.length}</strong><div class="muted-text" style="font-size:12px">${t("total")}</div></button>
      <button type="button" class="task-stat-btn ${state.taskFilter === "IN_PROGRESS" ? "active" : ""}" data-k="IN_PROGRESS"><strong style="color:var(--primary)">${inProg}</strong><div class="muted-text" style="font-size:12px">${t("inProgress")}</div></button>
      <button type="button" class="task-stat-btn ${state.taskFilter === "PENDING" ? "active" : ""}" data-k="PENDING"><strong style="color:var(--warning)">${pending}</strong><div class="muted-text" style="font-size:12px">${t("pending")}</div></button>
      <button type="button" class="task-stat-btn ${state.taskFilter === "COMPLETED" ? "active" : ""}" data-k="COMPLETED"><strong style="color:var(--success)">${completed}</strong><div class="muted-text" style="font-size:12px">${t("completed")}</div></button>
      <button type="button" class="task-stat-btn ${state.taskFilter === "OVERDUE" ? "active" : ""}" data-k="OVERDUE"><strong style="color:var(--danger)">${overdue}</strong><div class="muted-text" style="font-size:12px">${t("overdue")}</div></button>
    </div>

    <div class="section-head" style="margin-top:0;flex-wrap:wrap;gap:8px">
      <div class="view-switcher">
        <button id="t-view-cards" class="chip-btn ${state.taskView === "cards" ? "active" : ""}">কার্ড</button>
        <button id="t-view-grid" class="chip-btn ${state.taskView === "grid" ? "active" : ""}">গ্রিড</button>
        <button id="t-view-table" class="chip-btn ${state.taskView === "table" ? "active" : ""}">টেবিল</button>
      </div>
      <button id="add-task-btn" class="btn-primary">${t("newTask")}</button>
    </div>

    <div class="chip-row">
      ${[
        ["ALL", t("all")],
        ["NOT_STARTED", t("notStarted")],
        ["IN_PROGRESS", t("inProgress")],
        ["PENDING", t("pending")],
        ["COMPLETED", t("completed")],
        ["OVERDUE", t("overdue")],
        ["UPCOMING", t("upcoming")]
      ].map(([k, lbl]) => `<button class="chip-btn t-filter-chip ${state.taskFilter === k ? "active" : ""}" data-k="${k}">${lbl}</button>`).join("")}
    </div>

    ${filtered.length === 0 ? `<div class="card muted-text">${t("noTasks")}</div>` : state.taskView === "table" ? `
      <div class="file-table-wrap">
        <table class="file-table">
          <thead><tr><th>শিরোনাম</th><th>স্ট্যাটাস</th><th>শুরু</th><th>ডেডলাইন</th></tr></thead>
          <tbody>
            ${filtered.map((x) => `
              <tr class="task-row" data-id="${esc(x.id)}" style="cursor:pointer">
                <td><strong>${esc(x.title)}</strong></td>
                <td><span class="status-badge st-${esc(x.status)}">${statusLabel(x.status)}</span></td>
                <td>${formatDate(x.startDate)}</td>
                <td>${formatDate(x.deadline)}</td>
              </tr>
            `).join("")}
          </tbody>
        </table>
      </div>
    ` : `
      <div class="${state.taskView === "grid" ? "task-grid" : "list-stack"}">
        ${filtered.map((x) => {
          const cat = cats.find((c) => c.id === x.categoryId);
          const isOver = x.deadline && x.deadline < now && x.status !== "COMPLETED";
          return `
            <div class="card task-row" data-id="${esc(x.id)}" style="cursor:pointer;${isOver ? "border-color:#fca5a5" : ""}">
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
                <strong style="font-size:16px">${esc(x.title)}</strong>
                <div style="display:flex;gap:6px">
                  <span class="status-badge st-${esc(x.status)}">${statusLabel(x.status)}</span>
                  ${isOver ? `<span class="status-badge st-OVERDUE">${t("overdue")}</span>` : ""}
                </div>
              </div>
              <div class="muted-text" style="font-size:13px;margin-top:6px">
                Start: ${formatDate(x.startDate)} • Deadline: ${formatDate(x.deadline)}
                ${cat ? ` • ${resolveCategoryIconHtml(cat.iconName)} ${esc(cat.name)}` : ""}
              </div>
            </div>
          `;
        }).join("")}
      </div>
    `}
  `;

  $("add-task-btn").onclick = () => showTaskModal();
  $("t-view-cards").onclick = () => { state.taskView = "cards"; localStorage.setItem("ip_task_view", "cards"); render(); };
  $("t-view-grid").onclick = () => { state.taskView = "grid"; localStorage.setItem("ip_task_view", "grid"); render(); };
  $("t-view-table").onclick = () => { state.taskView = "table"; localStorage.setItem("ip_task_view", "table"); render(); };
  container.querySelectorAll(".t-filter-chip, .task-stat-btn").forEach((c) => {
    c.onclick = () => { state.taskFilter = c.dataset.k; render(); };
  });
  container.querySelectorAll(".task-row").forEach((row) => {
    row.onclick = () => { state.selectedTaskId = row.dataset.id; render(); };
  });
}

function renderSettings(container) {
  $("page-title").textContent = t("settings");
  const s = state.snapshot.settings || {};
  const usedPct = state.driveQuota.limit > 0 ? Math.min(100, Math.round((state.driveQuota.usage / state.driveQuota.limit) * 100)) : 0;

  const delCats = (state.snapshot.categories || []).filter((c) => c.deletedAt);
  const delTasks = (state.snapshot.tasks || []).filter((x) => x.deletedAt);
  const delNotes = (state.snapshot.notes || []).filter((n) => n.deletedAt);
  const delFiles = (state.snapshot.files || []).filter((f) => f.deletedAt);

  container.innerHTML = `
    <div class="list-stack">
      <div class="card">
        <h3 style="margin-top:0">${t("appearance")}</h3>
        <label class="field-label">থিম কালার</label>
        <div class="chip-row" style="margin-top:6px">
          ${THEME_PRESETS.map((p) => `
            <button class="chip-btn theme-opt ${s.themePreset === p.key ? "active" : ""}" data-key="${p.key}" style="${s.themePreset === p.key ? `background:${p.hex};border-color:${p.hex};color:#fff` : ""}">${p.label}</button>
          `).join("")}
        </div>
        <div style="display:flex;gap:12px;flex-wrap:wrap">
          <div>
            <label class="field-label">মোড</label><br/>
            <select id="set-mode">
              <option value="LIGHT" ${s.appearanceMode === "LIGHT" ? "selected" : ""}>Light</option>
              <option value="DARK" ${s.appearanceMode === "DARK" ? "selected" : ""}>Dark</option>
              <option value="SYSTEM" ${s.appearanceMode === "SYSTEM" ? "selected" : ""}>System</option>
            </select>
          </div>
          <div>
            <label class="field-label">ভাষা / Language</label><br/>
            <select id="set-lang">
              <option value="BN" ${lang() === "BN" ? "selected" : ""}>বাংলা</option>
              <option value="EN" ${lang() === "EN" ? "selected" : ""}>English</option>
            </select>
          </div>
        </div>
      </div>

      <div class="card">
        <h3 style="margin-top:0">${t("cloudBackup")}</h3>
        <div style="margin-bottom:8px">অ্যাকাউন্ট: <strong>${esc(state.profile.email || "Google Drive Connected")}</strong></div>
        <div class="muted-text" style="font-size:13px;margin-bottom:6px">
          Google Drive স্টোরেজ: ${formatBytes(state.driveQuota.usage)} / ${formatBytes(state.driveQuota.limit)} (${usedPct}%)
        </div>
        <div style="height:8px;background:var(--surface-tint);border-radius:999px;overflow:hidden;margin-bottom:12px">
          <div style="width:${usedPct}%;height:100%;background:var(--primary)"></div>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap">
          <button id="set-sync-now" class="btn-primary">এখনই সিঙ্ক করুন</button>
          <button id="scan-backups-btn" class="btn-secondary">এনক্রিপ্টেড ব্যাকআপ ডিক্রিপ্ট করুন</button>
        </div>
        <div id="backup-list" style="margin-top:10px;display:flex;gap:8px;flex-wrap:wrap"></div>
      </div>

      <div class="card">
        <h3 style="margin-top:0">${t("recycleBin")} (${delCats.length + delTasks.length + delNotes.length + delFiles.length})</h3>
        ${delCats.length + delTasks.length + delNotes.length + delFiles.length === 0 ? `<div class="muted-text">রিসাইকেল বিন খালি।</div>` : `
          <div class="list-stack">
            ${[
              ...delCats.map((c) => ({ kind: "categories", id: c.id, label: `📁 ${c.name}` })),
              ...delTasks.map((x) => ({ kind: "tasks", id: x.id, label: `☑️ ${x.title}` })),
              ...delNotes.map((n) => ({ kind: "notes", id: n.id, label: `📝 ${n.title}` })),
              ...delFiles.map((f) => ({ kind: "files", id: f.id, label: `📎 ${f.displayName}` }))
            ].map((item) => `
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;padding:6px 0;border-bottom:1px solid var(--border)">
                <span>${esc(item.label)}</span>
                <button class="btn-secondary btn-sm restore-item-btn" data-kind="${item.kind}" data-id="${esc(item.id)}">পুনরুদ্ধার</button>
              </div>
            `).join("")}
          </div>
        `}
      </div>
    </div>
  `;

  container.querySelectorAll(".theme-opt").forEach((b) => {
    b.onclick = async () => {
      state.snapshot.settings = { ...(state.snapshot.settings || {}), themePreset: b.dataset.key, updatedAt: Date.now() };
      applySyncedTheme();
      render();
      await pushSnapshotToDrive();
    };
  });
  $("set-mode").onchange = async (e) => {
    state.snapshot.settings = { ...(state.snapshot.settings || {}), appearanceMode: e.target.value, updatedAt: Date.now() };
    applySyncedTheme();
    render();
    await pushSnapshotToDrive();
  };
  $("set-lang").onchange = async (e) => {
    state.snapshot.settings = { ...(state.snapshot.settings || {}), language: e.target.value, updatedAt: Date.now() };
    updateNavTranslations();
    render();
    await pushSnapshotToDrive();
  };
  $("set-sync-now").onclick = () => syncFromDrive();
  $("scan-backups-btn").onclick = async () => {
    const folders = await drive.ensureFolders();
    const q = `'${folders.encryptedBackupsId}' in parents and trashed=false`;
    const res = await drive.authFetch(`https://www.googleapis.com/drive/v3/files?q=${encodeURIComponent(q)}&fields=files(id,name,size)`);
    const list = (await res.json()).files || [];
    $("backup-list").innerHTML = list.length
      ? list.map((b) => `<button class="btn-secondary restore-b-btn" data-id="${esc(b.id)}">${esc(b.name)}</button>`).join("")
      : `<span class="muted-text">কোনো এনক্রিপ্টেড ব্যাকআপ ফাইল পাওয়া যায়নি।</span>`;
    $("backup-list").querySelectorAll(".restore-b-btn").forEach((btn) => {
      btn.onclick = async () => {
        const pass = prompt("আপনার Recovery Passphrase লিখুন:");
        if (!pass) return;
        try {
          const pkg = await drive.downloadJson(btn.dataset.id);
          const restored = await decryptBackupPackage(pkg, pass);
          state.snapshot = { ...state.snapshot, ...restored };
          alert(`সফলভাবে ডিক্রিপ্ট হয়েছে: ${restored.categories?.length || 0} ক্যাটাগরি ও ${restored.tasks?.length || 0} টাস্ক।`);
          render();
        } catch (e) {
          alert("ডিক্রিপশন ব্যর্থ: " + e.message);
        }
      };
    });
  };
  container.querySelectorAll(".restore-item-btn").forEach((btn) => {
    btn.onclick = async () => {
      const arr = state.snapshot[btn.dataset.kind] || [];
      const item = arr.find((x) => x.id === btn.dataset.id);
      if (item) {
        item.deletedAt = null;
        item.updatedAt = Date.now();
        render();
        await pushSnapshotToDrive();
      }
    };
  });
}

function render() {
  updateNotifCount();
  if (state.editorContext) {
    renderNoteEditorScreen();
    return;
  }
  const container = $("view-container");
  const query = ($("global-search").value || "").trim().toLowerCase();
  const data = getActiveData();

  if (state.route === "home") renderHome(container, query, data);
  else if (state.route === "knowledge") renderKnowledge(container, query, data);
  else if (state.route === "tasks") renderTasks(container, query, data);
  else if (state.route === "settings") renderSettings(container);
}

// Restore persisted Google Drive session immediately on page load / refresh
(function restorePersistedSession() {
  try {
    const cachedSnap = localStorage.getItem("ip_cached_snapshot");
    if (cachedSnap) {
      const parsed = JSON.parse(cachedSnap);
      if (parsed && typeof parsed === "object") {
        state.snapshot = { ...state.snapshot, ...parsed };
      }
    }
    const cachedProf = localStorage.getItem("ip_user_profile");
    if (cachedProf) {
      state.profile = JSON.parse(cachedProf);
      $("profile-name").textContent = state.profile.name || "";
      $("profile-email").textContent = state.profile.email || "";
    }
  } catch (_) {}

  applySyncedTheme();
  updateNavTranslations();

  const savedToken = localStorage.getItem("ip_access_token");
  const expiresAt = Number(localStorage.getItem("ip_token_expires_at") || 0);
  const wasSignedIn = localStorage.getItem("ip_signed_in") === "1";

  if (savedToken && Date.now() < expiresAt) {
    state.accessToken = savedToken;
    $("auth-gate").classList.add("hidden");
    $("app-shell").classList.remove("hidden");
    render();
    syncFromDrive();
  } else if (wasSignedIn) {
    // Keep user inside app shell with cached data and refresh silently if possible
    $("auth-gate").classList.add("hidden");
    $("app-shell").classList.remove("hidden");
    setSyncPill("Reconnect");
    render();
    const clientId = $("web-client-id-input")?.value?.trim();
    if (clientId) {
      let tries = 0;
      const timer = setInterval(() => {
        tries += 1;
        if (window.google?.accounts?.oauth2) {
          clearInterval(timer);
          const tc = createTokenClient(clientId, async () => {
            await fetchUserProfile();
            await syncFromDrive();
          });
          try {
            tc.requestAccessToken({ prompt: "", hint: state.profile.email || undefined });
          } catch (_) {}
        } else if (tries > 20) {
          clearInterval(timer);
        }
      }, 150);
    }
  }
})();

// Wire sync pill click to reconnect smoothly if token expired
$("sync-indicator").onclick = () => {
  if (!state.accessToken && localStorage.getItem("ip_signed_in") === "1") {
    launchGoogleSignIn("");
  } else {
    syncFromDrive();
  }
};

// Auto-sync when returning to the web tab or periodically while active
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "visible" && state.accessToken && !state.editorContext) {
    syncFromDrive(true);
  }
});
setInterval(() => {
  if (document.visibilityState === "visible" && state.accessToken && !state.editorContext && !state.unsavedWork) {
    syncFromDrive(true);
  }
}, 25000);
