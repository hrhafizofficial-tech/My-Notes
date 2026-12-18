// RichNoteParser, Starter Categories, and BN/EN Translations matching Android app models

export const STARTER_CATEGORIES = [
  { name: "হত্যা", iconName: "Security", colorHex: 0xFFC62828, emoji: "🎯" },
  { name: "মারামারি", iconName: "Warning", colorHex: 0xFFD95B16, emoji: "⚡" },
  { name: "জিডি", iconName: "Description", colorHex: 0xFF1565C0, emoji: "📄" },
  { name: "ঝগড়া", iconName: "Warning", colorHex: 0xFFAD1457, emoji: "💬" },
  { name: "চুরি", iconName: "Security", colorHex: 0xFF6B3FA0, emoji: "🔒" },
  { name: "আইন", iconName: "Gavel", colorHex: 0xFF142B4F, emoji: "⚖️" },
  { name: "তদন্ত", iconName: "Search", colorHex: 0xFF00796B, emoji: "🔍" },
  { name: "জমি", iconName: "Land", colorHex: 0xFF0E7C5B, emoji: "📍" },
  { name: "প্রযুক্তি", iconName: "Tech", colorHex: 0xFF1976D2, emoji: "💻" },
  { name: "হিসাব", iconName: "Account", colorHex: 0xFF2E7D32, emoji: "🧮" },
  { name: "বই", iconName: "Book", colorHex: 0xFF5D4037, emoji: "📘" },
  { name: "অন্যান্য", iconName: "Archive", colorHex: 0xFF455A64, emoji: "🗂️" }
];

export const CATEGORY_ICON_EMOJI = {
  Security: "🎯",
  Warning: "⚡",
  Description: "📄",
  Gavel: "⚖️",
  Search: "🔍",
  Land: "📍",
  Tech: "💻",
  Account: "🧮",
  Book: "📘",
  Archive: "🗂️",
  Folder: "📁"
};

export const THEME_PRESETS = [
  { key: "OCEAN_BLUE", label: "Ocean Blue", hex: "#1565c0" },
  { key: "EMERALD_GREEN", label: "Emerald Green", hex: "#0e7c5b" },
  { key: "SUNSET_ORANGE", label: "Sunset Orange", hex: "#d95b16" },
  { key: "ROYAL_PURPLE", label: "Royal Purple", hex: "#6b3fa0" },
  { key: "MIDNIGHT_NAVY", label: "Midnight Navy", hex: "#142b4f" },
  { key: "TEAL", label: "Teal", hex: "#00796b" },
  { key: "ROSE_PINK", label: "Rose Pink", hex: "#c2185b" },
  { key: "MINT_GREEN", label: "Mint Green", hex: "#2e8b57" }
];

export function colorLongToCss(colorHex) {
  if (typeof colorHex === "string" && colorHex.startsWith("#")) return colorHex;
  const num = Number(colorHex);
  if (!Number.isFinite(num)) return "#1565c0";
  const rgb = (num & 0xffffff).toString(16).padStart(6, "0");
  return `#${rgb}`;
}

export function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function decodeBodyJson(bodyJson) {
  if (!bodyJson || !String(bodyJson).trim()) return { blocks: [] };
  try {
    const parsed = JSON.parse(bodyJson);
    if (parsed && Array.isArray(parsed.blocks)) return parsed;
  } catch (_) {}
  return {
    blocks: String(bodyJson)
      .split("\n")
      .map((line) => ({ type: "PARAGRAPH", text: line, checked: false, rows: [], url: "" }))
  };
}

export function fromMarkup(raw) {
  const lines = String(raw ?? "").split("\n");
  const blocks = [];
  let i = 0;
  while (i < lines.length) {
    const line = lines[i];
    const trimmedStart = line.replace(/^\s+/, "");
    const trimmed = line.trim();
    if (trimmedStart.startsWith("### ")) {
      blocks.push({ type: "H3", text: trimmedStart.slice(4), checked: false, rows: [], url: "" });
    } else if (trimmedStart.startsWith("## ")) {
      blocks.push({ type: "H2", text: trimmedStart.slice(3), checked: false, rows: [], url: "" });
    } else if (trimmedStart.startsWith("# ")) {
      blocks.push({ type: "H1", text: trimmedStart.slice(2), checked: false, rows: [], url: "" });
    } else if (trimmedStart.toLowerCase().startsWith("- [x] ")) {
      blocks.push({ type: "CHECKBOX", text: trimmedStart.slice(6), checked: true, rows: [], url: "" });
    } else if (trimmedStart.startsWith("- [ ] ")) {
      blocks.push({ type: "CHECKBOX", text: trimmedStart.slice(6), checked: false, rows: [], url: "" });
    } else if (trimmedStart.startsWith("- ")) {
      blocks.push({ type: "BULLET", text: trimmedStart.slice(2), checked: false, rows: [], url: "" });
    } else if (/^\d+\.\s/.test(trimmedStart)) {
      blocks.push({
        type: "NUMBERED",
        text: trimmedStart.replace(/^\d+\.\s+/, ""),
        checked: false,
        rows: [],
        url: ""
      });
    } else if (trimmed.startsWith("![") && trimmed.includes("](") && trimmed.endsWith(")")) {
      const cap = trimmed.slice(2, trimmed.indexOf("]("));
      const url = trimmed.slice(trimmed.indexOf("](") + 2, -1);
      blocks.push({ type: "IMAGE", text: cap, checked: false, rows: [], url });
    } else if (trimmed.startsWith("|") && trimmed.endsWith("|")) {
      const tableRows = [];
      while (i < lines.length && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
        const inner = lines[i].trim().replace(/^\|+|\|+$/g, "");
        if (inner.replace(/[-|\s]/g, "") !== "") {
          tableRows.push(inner.split("|").map((c) => c.trim()));
        }
        i++;
      }
      blocks.push({ type: "TABLE", text: "", checked: false, rows: tableRows, url: "" });
      continue;
    } else {
      blocks.push({ type: "PARAGRAPH", text: line, checked: false, rows: [], url: "" });
    }
    i++;
  }
  return { blocks };
}

export function toMarkup(doc) {
  let num = 0;
  return (doc?.blocks || [])
    .map((b) => {
      switch (b.type) {
        case "H1":
          num = 0;
          return `# ${b.text || ""}`;
        case "H2":
          num = 0;
          return `## ${b.text || ""}`;
        case "H3":
          num = 0;
          return `### ${b.text || ""}`;
        case "BULLET":
          num = 0;
          return `- ${b.text || ""}`;
        case "NUMBERED":
          num += 1;
          return `${num}. ${b.text || ""}`;
        case "CHECKBOX":
          num = 0;
          return b.checked ? `- [x] ${b.text || ""}` : `- [ ] ${b.text || ""}`;
        case "IMAGE":
          num = 0;
          return `![${b.text || ""}](${b.url || ""})`;
        case "TABLE":
          num = 0;
          return (b.rows || []).map((r) => `| ${r.join(" | ")} |`).join("\n");
        default:
          num = 0;
          return b.text || "";
      }
    })
    .join("\n");
}

export function toPlainPreview(doc) {
  return (doc?.blocks || [])
    .map((b) => {
      if (b.type === "TABLE") return (b.rows || []).flat().join(" ");
      if (b.type === "IMAGE") return `[Image] ${b.text || ""}`;
      return String(b.text || "")
        .replace(/\[([^\]]+)\]\((https?:\/\/[^)]+)\)/g, "$1")
        .replace(/\*\*|__|_/g, "");
    })
    .join(" ")
    .trim()
    .slice(0, 180);
}

function renderInlineMarkup(text) {
  let out = esc(text);
  // Links: [label](https://...)
  out = out.replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, (_, label, url) => {
    return `<a href="${url}" target="_blank" rel="noopener noreferrer" class="rich-link">${label}</a>`;
  });
  // Bold **text**
  out = out.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  // Underline __text__
  out = out.replace(/__([^_]+)__/g, "<u>$1</u>");
  // Italic _text_
  out = out.replace(/_([^_]+)_/g, "<em>$1</em>");
  return out;
}

export function renderRichBlocksHtml(bodyJson, noteId) {
  const doc = decodeBodyJson(bodyJson);
  if (!doc.blocks.length) return `<p class="muted-text">(খালি নোট)</p>`;
  let num = 0;
  return doc.blocks
    .map((b, idx) => {
      switch (b.type) {
        case "H1":
          num = 0;
          return `<h2 class="rich-h1">${renderInlineMarkup(b.text)}</h2>`;
        case "H2":
          num = 0;
          return `<h3 class="rich-h2">${renderInlineMarkup(b.text)}</h3>`;
        case "H3":
          num = 0;
          return `<h4 class="rich-h3">${renderInlineMarkup(b.text)}</h4>`;
        case "BULLET":
          num = 0;
          return `<div class="rich-bullet">• ${renderInlineMarkup(b.text)}</div>`;
        case "NUMBERED":
          num += 1;
          return `<div class="rich-bullet">${num}. ${renderInlineMarkup(b.text)}</div>`;
        case "CHECKBOX":
          num = 0;
          return `<label class="rich-check ${b.checked ? "checked" : ""}">
            <input type="checkbox" class="note-cb-toggle" data-note-id="${esc(noteId)}" data-block-idx="${idx}" ${b.checked ? "checked" : ""} />
            <span>${renderInlineMarkup(b.text)}</span>
          </label>`;
        case "TABLE":
          num = 0;
          if (!b.rows || !b.rows.length) return "";
          return `<div class="rich-table-wrap"><table class="rich-table">
            <thead><tr>${(b.rows[0] || []).map((c) => `<th>${esc(c)}</th>`).join("")}</tr></thead>
            <tbody>${b.rows.slice(1).map((r) => `<tr>${r.map((c) => `<td>${esc(c)}</td>`).join("")}</tr>`).join("")}</tbody>
          </table></div>`;
        case "IMAGE":
          num = 0;
          return `<div class="rich-image-badge">🖼️ ${esc(b.text || b.url || "Image")}</div>`;
        default:
          num = 0;
          return b.text ? `<p class="rich-p">${renderInlineMarkup(b.text)}</p>` : `<div class="rich-spacer"></div>`;
      }
    })
    .join("");
}

export const STRINGS = {
  BN: {
    appName: "My Notes",
    home: "হোম",
    knowledge: "নলেজ",
    tasks: "টাস্ক",
    settings: "সেটিংস",
    knowledgeBase: "নলেজ ভান্ডার",
    taskManagement: "টাস্ক ম্যানেজমেন্ট",
    searchPlaceholder: "নোট, টাস্ক, ফাইল খুঁজুন...",
    taskOverview: "টাস্ক ওভারভিউ",
    total: "মোট",
    inProgress: "চলমান",
    completed: "সম্পন্ন",
    pending: "পেন্ডিং",
    overdue: "ওভারডিউ",
    upcoming: "আসন্ন ডেডলাইন",
    recentActivities: "সাম্প্রতিক কার্যক্রম",
    newCategory: "+ নতুন ক্যাটাগরি",
    newNote: "+ নোট যোগ করুন",
    newTask: "+ নতুন টাস্ক",
    addFile: "+ ফাইল যোগ করুন",
    notes: "নোট",
    files: "ফাইল",
    all: "সব",
    notStarted: "শুরু হয়নি",
    back: "← ফিরে যান",
    saveNow: "এখনই সেভ",
    cancel: "বাতিল",
    save: "সংরক্ষণ",
    edit: "এডিট",
    del: "মুছুন",
    download: "ডাউনলোড",
    categoriesCount: "ক্যাটাগরি",
    tasksCount: "টাস্ক",
    notesCount: "নোট",
    noTasks: "কোনো টাস্ক নেই। '+ নতুন টাস্ক' চাপুন।",
    noNotes: "কোনো নোট নেই। '+ নোট যোগ করুন' চাপুন।",
    noFiles: "কোনো ফাইল নেই। ফাইল সিলেক্ট করুন বা ড্র্যাগ করে ছাড়ুন।",
    recycleBin: "রিসাইকেল বিন",
    appearance: "থিম ও অ্যাপিয়ারেন্স",
    cloudBackup: "ক্লাউড ও এনক্রিপ্টেড ব্যাকআপ"
  },
  EN: {
    appName: "My Notes",
    home: "Home",
    knowledge: "Knowledge",
    tasks: "Tasks",
    settings: "Settings",
    knowledgeBase: "Knowledge Base",
    taskManagement: "Task Management",
    searchPlaceholder: "Search notes, tasks, files...",
    taskOverview: "Task Overview",
    total: "Total",
    inProgress: "In Progress",
    completed: "Completed",
    pending: "Pending",
    overdue: "Overdue",
    upcoming: "Upcoming",
    recentActivities: "Recent Activities",
    newCategory: "+ New Category",
    newNote: "+ Add Note",
    newTask: "+ New Task",
    addFile: "+ Add File",
    notes: "Notes",
    files: "Files",
    all: "All",
    notStarted: "Not Started",
    back: "← Back",
    saveNow: "Save Now",
    cancel: "Cancel",
    save: "Save",
    edit: "Edit",
    del: "Delete",
    download: "Download",
    categoriesCount: "Categories",
    tasksCount: "Tasks",
    notesCount: "Notes",
    noTasks: "No tasks yet. Click '+ New Task' to create one.",
    noNotes: "No notes yet. Click '+ Add Note' to create one.",
    noFiles: "No files yet. Select or drag & drop files above.",
    recycleBin: "Recycle Bin",
    appearance: "Theme & Appearance",
    cloudBackup: "Cloud & Encrypted Backup"
  }
};
