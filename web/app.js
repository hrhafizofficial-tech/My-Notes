import { WebDriveClient } from "./drive.js";
import { decryptBackupPackage } from "./crypto.js";

const DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file openid email profile";
const LARGE_FILE_BYTES = 1024 * 1024 * 1024; // 1 GB

const state = {
  accessToken: null,
  profile: { name: "", email: "" },
  route: "home",
  snapshot: { categories: [], tasks: [], notes: [], files: [], versionHistory: [], settings: {} },
  manifest: null,
  unsavedWork: false,
  taskView: localStorage.getItem("ip_task_view") || "table",
  selectedCategoryId: null,
  selectedTaskId: null
};

const drive = new WebDriveClient(() => state.accessToken);
const $ = (id) => document.getElementById(id);

function setSyncPill(text) {
  $("sync-indicator").textContent = text;
}

function updateOnlineBanner() {
  if (!navigator.onLine) {
    $("offline-banner").classList.remove("hidden");
  } else {
    $("offline-banner").classList.add("hidden");
  }
}

window.addEventListener("online", updateOnlineBanner);
window.addEventListener("offline", updateOnlineBanner);
$("retry-online-btn").addEventListener("click", () => {
  updateOnlineBanner();
  if (navigator.onLine && state.accessToken) syncFromDrive();
});

const originHint = $("current-origin-text");
if (originHint) originHint.textContent = window.location.origin;

const LEGACY_WEB_CLIENT_ID = "1075120061914-2kbb4q249evi3rifjpgeibgk1a2918lt.apps.googleusercontent.com";
const savedWebClientId = localStorage.getItem("ip_web_client_id");
if (savedWebClientId && savedWebClientId !== LEGACY_WEB_CLIENT_ID && $("web-client-id-input")) {
  $("web-client-id-input").value = savedWebClientId;
} else if (savedWebClientId === LEGACY_WEB_CLIENT_ID) {
  localStorage.removeItem("ip_web_client_id");
}

$("google-signin-btn").addEventListener("click", () => {
  const clientId = $("web-client-id-input").value.trim();
  if (!clientId) {
    alert("Enter your Google Web OAuth Client ID first.");
    return;
  }
  localStorage.setItem("ip_web_client_id", clientId);
  if (!window.google?.accounts?.oauth2) {
    alert("Google Identity Services script still loading or blocked offline.");
    return;
  }
  const tokenClient = window.google.accounts.oauth2.initTokenClient({
    client_id: clientId,
    scope: DRIVE_SCOPE,
    callback: async (resp) => {
      if (resp.error || !resp.access_token) {
        alert("OAuth consent failed: " + (resp.error || "Unknown"));
        return;
      }
      state.accessToken = resp.access_token;
      await fetchUserProfile();
      $("auth-gate").classList.add("hidden");
      $("app-shell").classList.remove("hidden");
      await syncFromDrive();
    }
  });
  tokenClient.requestAccessToken({ prompt: "consent" });
});

async function fetchUserProfile() {
  const res = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
    headers: { Authorization: `Bearer ${state.accessToken}` }
  });
  if (res.ok) {
    const info = await res.json();
    state.profile = { name: info.name || "Google User", email: info.email || "" };
    $("profile-name").textContent = state.profile.name;
    $("profile-email").textContent = state.profile.email;
  }
}

$("profile-btn").addEventListener("click", () => {
  $("profile-dropdown").classList.toggle("hidden");
});

$("logout-btn").addEventListener("click", () => {
  if (state.unsavedWork && !confirm("You have unsaved changes. Logout anyway?")) return;
  state.accessToken = null;
  $("app-shell").classList.add("hidden");
  $("auth-gate").classList.remove("hidden");
});

document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".nav-btn").forEach((b) => b.classList.remove("active"));
    btn.classList.add("active");
    state.route = btn.dataset.route;
    state.selectedCategoryId = null;
    state.selectedTaskId = null;
    render();
  });
});

$("sync-indicator").addEventListener("click", () => syncFromDrive());
$("global-search").addEventListener("input", () => render());

document.addEventListener("keydown", (e) => {
  const mod = e.ctrlKey || e.metaKey;
  if (mod && e.key.toLowerCase() === "k") {
    e.preventDefault();
    $("global-search").focus();
  } else if (mod && e.key.toLowerCase() === "s") {
    e.preventDefault();
    if (state.accessToken) pushSnapshotToDrive();
  }
});

async function syncFromDrive() {
  if (!navigator.onLine) {
    updateOnlineBanner();
    setSyncPill("Sync Failed • Retry");
    return;
  }
  setSyncPill("Syncing...");
  try {
    const folders = await drive.ensureFolders();
    const sharedMeta = await drive.findFile("shared_data.json", folders.sharedDataId);
    if (sharedMeta) {
      state.snapshot = await drive.downloadJson(sharedMeta.id);
    }
    const manifestMeta = await drive.findFile("drive_manifest.json", folders.manifestsId);
    if (manifestMeta) {
      state.manifest = await drive.downloadJson(manifestMeta.id);
    }
    applySyncedTheme();
    setSyncPill("Synced");
    render();
  } catch (err) {
    setSyncPill("Sync Failed • Retry");
    console.warn("Drive sync failed:", err.message);
  }
}

async function pushSnapshotToDrive() {
  if (!navigator.onLine) {
    alert("Internet disconnected. Online-only web app cannot save offline.");
    return;
  }
  setSyncPill("Syncing...");
  try {
    const folders = await drive.ensureFolders();
    const sharedMeta = await drive.findFile("shared_data.json", folders.sharedDataId);
    state.snapshot.updatedAt = Date.now();
    state.snapshot.revision = (state.snapshot.revision || 0) + 1;
    await drive.uploadJson("shared_data.json", folders.sharedDataId, state.snapshot, sharedMeta?.id || null);
    state.unsavedWork = false;
    setSyncPill("Synced");
  } catch (err) {
    setSyncPill("Sync Failed • Retry");
    alert("Save failed: " + err.message);
  }
}

function applySyncedTheme() {
  const s = state.snapshot.settings || {};
  const map = {
    OCEAN_BLUE: "#1565c0",
    EMERALD_GREEN: "#0e7c5b",
    SUNSET_ORANGE: "#d95b16",
    ROYAL_PURPLE: "#6b3fa0",
    MIDNIGHT_NAVY: "#142b4f",
    TEAL: "#00796b",
    ROSE_PINK: "#c2185b",
    MINT_GREEN: "#2e8b57"
  };
  const color = map[s.themePreset] || "#1565c0";
  document.documentElement.style.setProperty("--primary", color);
  if (s.appearanceMode === "DARK") document.body.classList.add("dark");
  else if (s.appearanceMode === "LIGHT") document.body.classList.remove("dark");
}

function buildStorageName(parentNum, parentName, base, serial, ext) {
  const p = String(parentNum || 0).padStart(2, "0");
  const cleanP = (parentName || "General").replace(/[\\/:*?"<>|\s]+/g, "_");
  const cleanB = (base || "File").replace(/[\\/:*?"<>|\s]+/g, "_");
  const s = String(serial || 1).padStart(2, "0");
  return ext ? `${p}-${cleanP}-${cleanB}-${s}.${ext}` : `${p}-${cleanP}-${cleanB}-${s}`;
}

async function handlePcUpload(fileList, parentType, parentId, parentNumber, parentName) {
  const files = Array.from(fileList);
  if (!files.length) return;
  const large = files.filter((f) => f.size > LARGE_FILE_BYTES);
  if (large.length > 0) {
    const details = large.map((f) => `- ${f.name} (${(f.size / 1e9).toFixed(2)} GB)`).join("\n");
    const ok = confirm(`Large file confirmation (> 1 GB):\nTotal selected: ${files.length}\n\n${details}\n\nUpload directly to Google Drive?`);
    if (!ok) return;
  }

  setSyncPill("Syncing...");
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
        version: 1
      });
    }
  }
  await pushSnapshotToDrive();
  render();
}

function render() {
  const container = $("view-container");
  const query = $("global-search").value.trim().toLowerCase();
  const cats = (state.snapshot.categories || []).filter((c) => !c.deletedAt);
  const tasks = (state.snapshot.tasks || []).filter((t) => !t.deletedAt);
  const notes = (state.snapshot.notes || []).filter((n) => !n.deletedAt);
  const files = (state.snapshot.files || []).filter((f) => !f.deletedAt);

  if (state.route === "home") {
    $("page-title").textContent = "Home";
    const completed = tasks.filter((t) => t.status === "COMPLETED").length;
    const inProg = tasks.filter((t) => t.status === "IN_PROGRESS").length;
    const pending = tasks.filter((t) => t.status === "PENDING").length;
    const overdue = tasks.filter((t) => t.deadline && t.deadline < Date.now() && t.status !== "COMPLETED").length;
    container.innerHTML = `
      <div class="grid-cards" style="margin-bottom:16px">
        <div class="card"><h3>Knowledge Base</h3><p>${cats.length} Categories • ${notes.length} Notes</p></div>
        <div class="card"><h3>Task Management</h3><p>${tasks.length} Tasks</p></div>
      </div>
      <h3>Task Overview</h3>
      <div class="grid-cards">
        <div class="card stat-card"><span class="stat-icon">📋</span><div class="stat-num">${tasks.length}</div><div>Total</div></div>
        <div class="card stat-card"><span class="stat-icon">🔄</span><div class="stat-num">${inProg}</div><div>In Progress</div></div>
        <div class="card stat-card"><span class="stat-icon">✅</span><div class="stat-num">${completed}</div><div>Completed</div></div>
        <div class="card stat-card"><span class="stat-icon">⏳</span><div class="stat-num">${pending}</div><div>Pending</div></div>
        <div class="card stat-card"><span class="stat-icon">⚠️</span><div class="stat-num">${overdue}</div><div>Overdue</div></div>
      </div>
    `;
  } else if (state.route === "knowledge") {
    $("page-title").textContent = "Knowledge Base";
    if (state.selectedCategoryId) {
      const cat = cats.find((c) => c.id === state.selectedCategoryId);
      const catFiles = files.filter((f) => f.parentId === cat.id);
      container.innerHTML = `
        <button id="back-kb" class="btn-secondary">← Back</button>
        <h3>${cat.name}</h3>
        <div id="pc-dropzone" class="dropzone">
          Drag &amp; Drop files here or select multiple/folder to upload directly to Google Drive
          <br/><br/>
          <input id="pc-file-input" type="file" multiple />
          <input id="pc-folder-input" type="file" webkitdirectory multiple />
        </div>
        <table class="file-table">
          <thead><tr><th>Filename</th><th>Type</th><th>Size</th><th>Status</th><th>Actions</th></tr></thead>
          <tbody>
            ${catFiles.map((f) => `
              <tr>
                <td>${f.displayName}</td>
                <td>${(f.extension || "FILE").toUpperCase()}</td>
                <td>${(f.sizeBytes / 1024).toFixed(1)} KB</td>
                <td>☁️ Cloud</td>
                <td><button class="btn-secondary dl-btn" data-id="${f.driveFileId}" data-name="${f.originalFilename}">Download</button></td>
              </tr>
            `).join("")}
          </tbody>
        </table>
      `;
      $("back-kb").onclick = () => { state.selectedCategoryId = null; render(); };
      $("pc-file-input").onchange = (e) => handlePcUpload(e.target.files, "CATEGORY", cat.id, cat.number, cat.name);
      $("pc-folder-input").onchange = (e) => handlePcUpload(e.target.files, "CATEGORY", cat.id, cat.number, cat.name);
      const dz = $("pc-dropzone");
      dz.ondragover = (e) => e.preventDefault();
      dz.ondrop = (e) => { e.preventDefault(); handlePcUpload(e.dataTransfer.files, "CATEGORY", cat.id, cat.number, cat.name); };
      container.querySelectorAll(".dl-btn").forEach((b) => {
        b.onclick = () => drive.downloadBlobToBrowser(b.dataset.id, b.dataset.name);
      });
    } else {
      const visibleCats = query ? cats.filter((c) => c.name.toLowerCase().includes(query)) : cats;
      container.innerHTML = `
        <div class="grid-cards">
          ${visibleCats.map((c) => `<div class="card cat-card" data-id="${c.id}" style="cursor:pointer;text-align:center"><strong>${c.name}</strong></div>`).join("")}
        </div>
      `;
      container.querySelectorAll(".cat-card").forEach((el) => {
        el.onclick = () => { state.selectedCategoryId = el.dataset.id; render(); };
      });
    }
  } else if (state.route === "tasks") {
    $("page-title").textContent = "Task Management";
    const visibleTasks = query ? tasks.filter((t) => t.title.toLowerCase().includes(query)) : tasks;
    container.innerHTML = `
      <table class="file-table">
        <thead><tr><th>Title</th><th>Status</th><th>Start</th><th>Deadline</th></tr></thead>
        <tbody>
          ${visibleTasks.map((t) => `
            <tr>
              <td>${t.title}</td>
              <td>${t.status}</td>
              <td>${new Date(t.startDate).toDateString()}</td>
              <td>${t.deadline ? new Date(t.deadline).toDateString() : "-"}</td>
            </tr>
          `).join("")}
        </tbody>
      </table>
    `;
  } else if (state.route === "settings") {
    $("page-title").textContent = "Settings";
    container.innerHTML = `
      <div class="card" style="margin-bottom:12px">
        <h3>Cloud Storage &amp; Encrypted Backup</h3>
        <p>Google Drive folder: My Notes/ • Free storage is shared with Gmail, Drive, and Photos.</p>
        <button id="scan-backups-btn" class="btn-primary">Scan &amp; Decrypt Drive Backup</button>
        <div id="backup-list" style="margin-top:10px"></div>
      </div>
      <div class="card">
        <h3>Keyboard Shortcuts</h3>
        <p>Search: Ctrl/Cmd+K • Save: Ctrl/Cmd+S • New Note: Ctrl+Shift+N • New Task: Ctrl+Alt+N • Undo/Redo: Ctrl+Z / Ctrl+Y</p>
      </div>
    `;
    $("scan-backups-btn").onclick = async () => {
      const folders = await drive.ensureFolders();
      const q = `'${folders.encryptedBackupsId}' in parents and trashed=false`;
      const res = await drive.authFetch(`https://www.googleapis.com/drive/v3/files?q=${encodeURIComponent(q)}&fields=files(id,name,size)`);
      const list = (await res.json()).files || [];
      $("backup-list").innerHTML = list.map((b) => `<button class="btn-secondary restore-b-btn" data-id="${b.id}">${b.name}</button>`).join(" ");
      $("backup-list").querySelectorAll(".restore-b-btn").forEach((btn) => {
        btn.onclick = async () => {
          const pass = prompt("Enter your Recovery Passphrase:");
          if (!pass) return;
          try {
            const pkg = await drive.downloadJson(btn.dataset.id);
            const restored = await decryptBackupPackage(pkg, pass);
            state.snapshot = restored;
            alert(`Decrypted ${restored.categories.length} categories and ${restored.tasks.length} tasks successfully.`);
            render();
          } catch (e) {
            alert("Decryption failed: " + e.message);
          }
        };
      });
    };
  }
}
