// RichNote conversions (Android RichNoteDocument <-> Live WYSIWYG Editor HTML) & Translations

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

export function renderInlineMarkup(text) {
  let out = esc(text);
  out = out.replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, (_, label, url) => {
    return `<a href="${url}" target="_blank" rel="noopener noreferrer" class="rich-link">${label}</a>`;
  });
  out = out.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  out = out.replace(/__([^_]+)__/g, "<u>$1</u>");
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

// Convert Android RichNoteDocument -> Live WYSIWYG HTML for contenteditable
export function richDocToEditorHtml(doc) {
  const blocks = doc?.blocks || [];
  if (!blocks.length) return "<p><br></p>";

  const parts = [];
  let i = 0;
  while (i < blocks.length) {
    const b = blocks[i];
    if (b.type === "BULLET") {
      const lis = [];
      while (i < blocks.length && blocks[i].type === "BULLET") {
        lis.push(`<li>${renderInlineMarkup(blocks[i].text) || "<br>"}</li>`);
        i++;
      }
      parts.push(`<ul>${lis.join("")}</ul>`);
      continue;
    }
    if (b.type === "NUMBERED") {
      const lis = [];
      while (i < blocks.length && blocks[i].type === "NUMBERED") {
        lis.push(`<li>${renderInlineMarkup(blocks[i].text) || "<br>"}</li>`);
        i++;
      }
      parts.push(`<ol>${lis.join("")}</ol>`);
      continue;
    }
    if (b.type === "H1") {
      parts.push(`<h1>${renderInlineMarkup(b.text) || "<br>"}</h1>`);
    } else if (b.type === "H2") {
      parts.push(`<h2>${renderInlineMarkup(b.text) || "<br>"}</h2>`);
    } else if (b.type === "H3") {
      parts.push(`<h3>${renderInlineMarkup(b.text) || "<br>"}</h3>`);
    } else if (b.type === "CHECKBOX") {
      parts.push(
        `<div class="wysiwyg-check ${b.checked ? "checked" : ""}">` +
          `<input type="checkbox" contenteditable="false" ${b.checked ? "checked" : ""} />` +
          `<span class="wysiwyg-check-text">${renderInlineMarkup(b.text) || "<br>"}</span>` +
        `</div>`
      );
    } else if (b.type === "TABLE") {
      const rows = b.rows || [];
      if (rows.length) {
        parts.push(
          `<table class="rich-table wysiwyg-table"><tbody>` +
            rows.map((r, rIdx) => `<tr>${r.map((c) => (rIdx === 0 ? `<th>${esc(c) || "<br>"}</th>` : `<td>${esc(c) || "<br>"}</td>`)).join("")}</tr>`).join("") +
          `</tbody></table><p><br></p>`
        );
      }
    } else if (b.type === "IMAGE") {
      parts.push(`<p>🖼️ ${esc(b.text || b.url || "Image")}</p>`);
    } else {
      parts.push(`<p>${b.text ? renderInlineMarkup(b.text) : "<br>"}</p>`);
    }
    i++;
  }
  return parts.join("");
}

function serializeInlineNodes(node) {
  if (!node) return "";
  if (node.nodeType === 3) {
    return node.nodeValue || "";
  }
  if (node.nodeType !== 1) return "";

  const tag = node.tagName.toUpperCase();
  if (tag === "BR") return "";
  if (tag === "INPUT") return "";

  let inner = "";
  for (const child of node.childNodes) {
    inner += serializeInlineNodes(child);
  }
  if (!inner) return "";

  if (tag === "A") {
    const href = node.getAttribute("href") || "";
    if (/^https?:\/\//i.test(href)) return `[${inner}](${href})`;
    return inner;
  }

  let out = inner;
  const style = node.style || {};
  const isBold = tag === "B" || tag === "STRONG" || style.fontWeight === "bold" || Number(style.fontWeight) >= 600;
  const isItalic = tag === "I" || tag === "EM" || style.fontStyle === "italic";
  const isUnderline = tag === "U" || (style.textDecoration || "").includes("underline") || (style.textDecorationLine || "").includes("underline");

  if (isUnderline && !(tag === "A")) out = `__${out}__`;
  if (isItalic) out = `_${out}_`;
  if (isBold) out = `**${out}**`;
  return out;
}

// Convert Live WYSIWYG contenteditable DOM -> Android RichNoteDocument
export function editorElementToRichDoc(rootEl) {
  const blocks = [];

  function walkBlock(el) {
    if (!el) return;
    if (el.nodeType === 3) {
      const txt = (el.nodeValue || "").replace(/\u00a0/g, " ");
      if (txt.trim()) blocks.push({ type: "PARAGRAPH", text: txt, checked: false, rows: [], url: "" });
      return;
    }
    if (el.nodeType !== 1) return;
    const tag = el.tagName.toUpperCase();

    if (el.classList?.contains("wysiwyg-check")) {
      const cb = el.querySelector('input[type="checkbox"]');
      const span = el.querySelector(".wysiwyg-check-text") || el;
      const text = serializeInlineNodes(span).replace(/\u00a0/g, " ").trimEnd();
      blocks.push({ type: "CHECKBOX", text, checked: Boolean(cb?.checked), rows: [], url: "" });
      return;
    }

    if (tag === "H1") {
      blocks.push({ type: "H1", text: serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), checked: false, rows: [], url: "" });
      return;
    }
    if (tag === "H2") {
      blocks.push({ type: "H2", text: serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), checked: false, rows: [], url: "" });
      return;
    }
    if (tag === "H3" || tag === "H4") {
      blocks.push({ type: "H3", text: serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), checked: false, rows: [], url: "" });
      return;
    }
    if (tag === "UL") {
      for (const li of el.children) {
        if (li.tagName?.toUpperCase() === "LI") {
          blocks.push({ type: "BULLET", text: serializeInlineNodes(li).replace(/\u00a0/g, " ").trimEnd(), checked: false, rows: [], url: "" });
        }
      }
      return;
    }
    if (tag === "OL") {
      for (const li of el.children) {
        if (li.tagName?.toUpperCase() === "LI") {
          blocks.push({ type: "NUMBERED", text: serializeInlineNodes(li).replace(/\u00a0/g, " ").trimEnd(), checked: false, rows: [], url: "" });
        }
      }
      return;
    }
    if (tag === "TABLE") {
      const rows = [];
      for (const tr of el.querySelectorAll("tr")) {
        const row = [];
        for (const cell of tr.querySelectorAll("th, td")) {
          row.push((cell.textContent || "").replace(/\u00a0/g, " ").trim());
        }
        if (row.length) rows.push(row);
      }
      if (rows.length) blocks.push({ type: "TABLE", text: "", checked: false, rows, url: "" });
      return;
    }
    if (tag === "P" || tag === "DIV" || tag === "SECTION" || tag === "BLOCKQUOTE") {
      const hasBlockChildren = Array.from(el.children).some((c) => {
        const ct = c.tagName.toUpperCase();
        return ["H1", "H2", "H3", "H4", "UL", "OL", "TABLE", "P", "DIV"].includes(ct) || c.classList?.contains("wysiwyg-check");
      });
      if (hasBlockChildren) {
        for (const child of el.childNodes) walkBlock(child);
      } else {
        const text = serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd();
        blocks.push({ type: "PARAGRAPH", text, checked: false, rows: [], url: "" });
      }
      return;
    }

    const fallback = serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd();
    if (fallback) blocks.push({ type: "PARAGRAPH", text: fallback, checked: false, rows: [], url: "" });
  }

  for (const child of rootEl.childNodes) {
    walkBlock(child);
  }

  while (blocks.length > 1 && blocks[blocks.length - 1].type === "PARAGRAPH" && !blocks[blocks.length - 1].text) {
    blocks.pop();
  }
  return { blocks };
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
    noCategories: "কোনো ক্যাটাগরি নেই। '+ নতুন ক্যাটাগরি' চাপুন অথবা অ্যান্ড্রয়েড থেকে সিঙ্ক করুন।",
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
    noCategories: "No categories yet. Click '+ New Category' or sync from Android.",
    noTasks: "No tasks yet. Click '+ New Task' to create one.",
    noNotes: "No notes yet. Click '+ Add Note' to create one.",
    noFiles: "No files yet. Select or drag & drop files above.",
    recycleBin: "Recycle Bin",
    appearance: "Theme & Appearance",
    cloudBackup: "Cloud & Encrypted Backup"
  }
};
