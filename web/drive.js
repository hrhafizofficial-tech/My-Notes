// Direct browser-to-Google Drive v3 REST API client (no Vercel proxy or backend)

const DRIVE_API = "https://www.googleapis.com/drive/v3";
const DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3";

export class WebDriveClient {
  constructor(getToken) {
    this.getToken = getToken;
    this.folders = null;
  }

  async authFetch(url, options = {}) {
    if (!navigator.onLine) throw new Error("OFFLINE");
    const token = this.getToken();
    if (!token) throw new Error("AUTH_REQUIRED");
    const headers = new Headers(options.headers || {});
    headers.set("Authorization", `Bearer ${token}`);
    const res = await fetch(url, { ...options, headers });
    if (res.status === 401) throw new Error("AUTH_REQUIRED");
    if (res.status === 403 || res.status === 429) {
      const txt = await res.text();
      if (txt.includes("Quota") || txt.includes("Rate")) throw new Error("QUOTA_EXCEEDED");
      throw new Error(txt);
    }
    if (!res.ok) throw new Error(await res.text());
    return res;
  }

  async findOrCreateFolder(name, parentId = null) {
    const escaped = name.replace(/'/g, "\\'");
    const parentClause = parentId ? `and '${parentId}' in parents` : "and 'root' in parents";
    const q = `mimeType='application/vnd.google-apps.folder' and name='${escaped}' and trashed=false ${parentClause}`;
    const res = await this.authFetch(
      `${DRIVE_API}/files?q=${encodeURIComponent(q)}&fields=files(id,name)&pageSize=5`
    );
    const data = await res.json();
    if (data.files && data.files.length > 0) return data.files[0].id;

    const createRes = await this.authFetch(`${DRIVE_API}/files?fields=id`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        name,
        mimeType: "application/vnd.google-apps.folder",
        parents: parentId ? [parentId] : undefined
      })
    });
    return (await createRes.json()).id;
  }

  async ensureFolders() {
    if (this.folders) return this.folders;
    const rootId = await this.findOrCreateFolder("My Notes");
    const [kbId, tasksId, filesId, notesId, backupId] = await Promise.all([
      this.findOrCreateFolder("Knowledge Base", rootId),
      this.findOrCreateFolder("Tasks", rootId),
      this.findOrCreateFolder("Files", rootId),
      this.findOrCreateFolder("Notes", rootId),
      this.findOrCreateFolder("Backup & Metadata", rootId)
    ]);
    const [sharedDataId, manifestsId, changeLogsId, encryptedBackupsId] = await Promise.all([
      this.findOrCreateFolder("Shared Data", backupId),
      this.findOrCreateFolder("Manifests", backupId),
      this.findOrCreateFolder("Change Logs", backupId),
      this.findOrCreateFolder("Encrypted Backups", backupId)
    ]);
    this.folders = { rootId, kbId, tasksId, filesId, notesId, backupId, sharedDataId, manifestsId, changeLogsId, encryptedBackupsId };
    return this.folders;
  }

  async findFile(name, parentId) {
    const q = `name='${name.replace(/'/g, "\\'")}' and '${parentId}' in parents and trashed=false`;
    const res = await this.authFetch(`${DRIVE_API}/files?q=${encodeURIComponent(q)}&fields=files(id,name,modifiedTime,size)&pageSize=5`);
    const data = await res.json();
    return data.files?.[0] || null;
  }

  async downloadJson(fileId) {
    const res = await this.authFetch(`${DRIVE_API}/files/${fileId}?alt=media`);
    return res.json();
  }

  async uploadJson(name, parentId, obj, existingFileId = null) {
    const boundary = "ip_boundary_" + Date.now();
    const meta = { name, mimeType: "application/json", ...(existingFileId ? {} : { parents: [parentId] }) };
    const body =
      `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(meta)}\r\n` +
      `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(obj)}\r\n` +
      `--${boundary}--`;
    const url = existingFileId
      ? `${DRIVE_UPLOAD}/files/${existingFileId}?uploadType=multipart&fields=id,name`
      : `${DRIVE_UPLOAD}/files?uploadType=multipart&fields=id,name`;
    const res = await this.authFetch(url, {
      method: existingFileId ? "PATCH" : "POST",
      headers: { "Content-Type": `multipart/related; boundary=${boundary}` },
      body
    });
    return res.json();
  }

  async resumableUpload(file, storageName, parentId, onProgress) {
    const initRes = await this.authFetch(
      `${DRIVE_UPLOAD}/files?uploadType=resumable&fields=id,name,size,md5Checksum`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json; charset=UTF-8",
          "X-Upload-Content-Type": file.type || "application/octet-stream",
          "X-Upload-Content-Length": String(file.size)
        },
        body: JSON.stringify({ name: storageName, parents: [parentId] })
      }
    );
    const sessionUri = initRes.headers.get("Location");
    if (!sessionUri) throw new Error("Missing Drive resumable Location URI");

    const chunkSize = 8 * 1024 * 1024;
    let offset = 0;
    while (offset < file.size) {
      const end = Math.min(offset + chunkSize, file.size);
      const chunk = file.slice(offset, end);
      const resp = await fetch(sessionUri, {
        method: "PUT",
        headers: { "Content-Range": `bytes ${offset}-${end - 1}/${file.size}` },
        body: chunk
      });
      if (resp.status === 200 || resp.status === 201) {
        onProgress(1);
        return resp.json();
      }
      if (resp.status !== 308) {
        throw new Error(`Upload failed at byte ${offset}: HTTP ${resp.status}`);
      }
      offset = end;
      onProgress(offset / Math.max(1, file.size));
    }
    return null;
  }

  async downloadBlobToBrowser(fileId, filename) {
    const res = await this.authFetch(`${DRIVE_API}/files/${fileId}?alt=media`);
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 5000);
  }
}
