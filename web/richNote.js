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

export function resolveCategoryIconHtml(iconName, fallbackEmoji = "📁") {
  if (!iconName) return fallbackEmoji;
  if (iconName.startsWith("emoji:")) {
    return esc(iconName.slice(6) || fallbackEmoji);
  }
  return CATEGORY_ICON_EMOJI[iconName] || fallbackEmoji;
}

export function decodeBodyJson(bodyJson) {
  if (!bodyJson || !String(bodyJson).trim()) {
    return { blocks: [], fontFamily: "SANS", fontSizeScale: 1.0 };
  }
  try {
    const parsed = JSON.parse(bodyJson);
    if (parsed && Array.isArray(parsed.blocks)) {
      return {
        blocks: parsed.blocks,
        fontFamily: parsed.fontFamily || "SANS",
        fontSizeScale: Number(parsed.fontSizeScale || 1.0)
      };
    }
  } catch (_) {}
  return {
    blocks: String(bodyJson)
      .split("\n")
      .map((line) => ({ type: "PARAGRAPH", text: line, checked: false, rows: [], url: "", align: "LEFT", indentLevel: 0 })),
    fontFamily: "SANS",
    fontSizeScale: 1.0
  };
}

export function toPlainPreview(doc) {
  return (doc?.blocks || [])
    .map((b) => {
      if (b.type === "DIVIDER") return "—";
      if (b.type === "TABLE") return (b.rows || []).flat().join(" ");
      if (b.type === "IMAGE") return `[Image] ${b.text || ""}`;
      return String(b.text || "")
        .replace(/\[([^\]]+)\]\((https?:\/\/[^)]+)\)/g, "$1")
        .replace(/\{\{color:#[0-9A-Fa-f]{6,8}\}\}/g, "")
        .replace(/\{\{\/color\}\}|\{\{sup\}\}|\{\{\/sup\}\}|\{\{sub\}\}|\{\{\/sub\}\}/g, "")
        .replace(/\*\*|__|~~|==|`|_/g, "");
    })
    .join(" ")
    .trim()
    .slice(0, 180);
}

export function fontCssFromFamily(family) {
  switch (String(family || "SANS").toUpperCase()) {
    case "SERIF":
      return 'Georgia, "Noto Serif Bengali", "Times New Roman", serif';
    case "MONO":
      return 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    default:
      return 'system-ui, -apple-system, "Noto Sans Bengali", "Segoe UI", sans-serif';
  }
}

function blockStyleAttr(block) {
  const styles = [];
  const align = String(block?.align || "LEFT").toUpperCase();
  if (align === "CENTER") styles.push("text-align:center");
  else if (align === "RIGHT") styles.push("text-align:right");
  else if (align === "JUSTIFY") styles.push("text-align:justify");
  const indent = Math.max(0, Math.min(3, Number(block?.indentLevel || 0)));
  if (indent > 0) styles.push(`padding-left:${indent * 20}px`);
  return styles.length ? ` style="${styles.join(";")}"` : "";
}

export function renderInlineMarkup(text) {
  let out = esc(text);
  // Protect inline code first so markers inside backticks aren't transformed
  const codeSpans = [];
  out = out.replace(/`([^`]+)`/g, (_, code) => {
    const idx = codeSpans.push(`<code class="rich-code">${code}</code>`) - 1;
    return `\uE010${idx}\uE011`;
  });
  // Links
  out = out.replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, (_, label, url) => {
    return `<a href="${url}" target="_blank" rel="noopener noreferrer" class="rich-link">${label}</a>`;
  });
  // Colors (may nest bold/italic/etc.)
  out = out.replace(/\{\{color:(#[0-9A-Fa-f]{6,8})\}\}([\s\S]*?)\{\{\/color\}\}/g, (_, hex, inner) => {
    return `<span style="color:${hex}">${inner}</span>`;
  });
  // Superscript & Subscript
  out = out.replace(/\{\{sup\}\}([\s\S]*?)\{\{\/sup\}\}/g, "<sup>$1</sup>");
  out = out.replace(/\{\{sub\}\}([\s\S]*?)\{\{\/sub\}\}/g, "<sub>$1</sub>");
  // Bold, underline, strike, highlight, italic
  out = out.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  out = out.replace(/__([^_]+)__/g, "<u>$1</u>");
  out = out.replace(/~~([^~]+)~~/g, '<s class="rich-strike">$1</s>');
  out = out.replace(/==([^=]+)==/g, '<mark class="rich-highlight">$1</mark>');
  out = out.replace(/_([^_]+)_/g, "<em>$1</em>");
  // Restore code spans
  out = out.replace(/\uE010(\d+)\uE011/g, (_, idx) => codeSpans[Number(idx)] || "");
  return out;
}

export function renderRichBlocksHtml(bodyJson, noteId) {
  const doc = decodeBodyJson(bodyJson);
  if (!doc.blocks.length) return `<p class="muted-text">(খালি নোট)</p>`;
  const fontCss = fontCssFromFamily(doc.fontFamily);
  const scale = Math.max(0.8, Math.min(1.5, Number(doc.fontSizeScale || 1.0)));
  let num = 0;

  const innerHtml = doc.blocks
    .map((b, idx) => {
      const styleAttr = blockStyleAttr(b);
      switch (b.type) {
        case "DIVIDER":
          num = 0;
          return `<hr class="rich-divider" />`;
        case "H1":
          num = 0;
          return `<h2 class="rich-h1"${styleAttr}>${renderInlineMarkup(b.text)}</h2>`;
        case "H2":
          num = 0;
          return `<h3 class="rich-h2"${styleAttr}>${renderInlineMarkup(b.text)}</h3>`;
        case "H3":
          num = 0;
          return `<h4 class="rich-h3"${styleAttr}>${renderInlineMarkup(b.text)}</h4>`;
        case "QUOTE":
          num = 0;
          return `<blockquote class="rich-quote"${styleAttr}>${renderInlineMarkup(b.text)}</blockquote>`;
        case "BULLET":
          num = 0;
          return `<div class="rich-bullet"${styleAttr}>• ${renderInlineMarkup(b.text)}</div>`;
        case "NUMBERED":
          num += 1;
          return `<div class="rich-bullet"${styleAttr}>${num}. ${renderInlineMarkup(b.text)}</div>`;
        case "CHECKBOX":
          num = 0;
          return `<label class="rich-check ${b.checked ? "checked" : ""}"${styleAttr}>
            <input type="checkbox" class="note-cb-toggle" data-note-id="${esc(noteId)}" data-block-idx="${idx}" ${b.checked ? "checked" : ""} />
            <span>${renderInlineMarkup(b.text)}</span>
          </label>`;
        case "TABLE":
          num = 0;
          if (!b.rows || !b.rows.length) return "";
          return `<div class="rich-table-wrap"><table class="rich-table">
            <thead><tr>${(b.rows[0] || []).map((c) => `<th>${renderInlineMarkup(c)}</th>`).join("")}</tr></thead>
            <tbody>${b.rows.slice(1).map((r) => `<tr>${r.map((c) => `<td>${renderInlineMarkup(c)}</td>`).join("")}</tr>`).join("")}</tbody>
          </table></div>`;
        case "IMAGE":
          num = 0;
          return `<div class="rich-image-badge">🖼️ ${esc(b.text || b.url || "Image")}</div>`;
        default:
          num = 0;
          return b.text ? `<p class="rich-p"${styleAttr}>${renderInlineMarkup(b.text)}</p>` : `<div class="rich-spacer"></div>`;
      }
    })
    .join("");

  return `<div class="rich-doc-wrap" style="font-family:${fontCss};font-size:${(14.5 * scale).toFixed(1)}px">${innerHtml}</div>`;
}

// Convert Android RichNoteDocument -> Live WYSIWYG HTML for contenteditable
export function richDocToEditorHtml(doc) {
  const blocks = doc?.blocks || [];
  if (!blocks.length) return "<p><br></p>";

  const parts = [];
  let i = 0;
  while (i < blocks.length) {
    const b = blocks[i];
    const styleAttr = blockStyleAttr(b);
    const dataIndent = Number(b.indentLevel || 0) > 0 ? ` data-indent="${Math.min(3, Number(b.indentLevel))}"` : "";
    if (b.type === "BULLET") {
      const lis = [];
      while (i < blocks.length && blocks[i].type === "BULLET") {
        lis.push(`<li${blockStyleAttr(blocks[i])}>${renderInlineMarkup(blocks[i].text) || "<br>"}</li>`);
        i++;
      }
      parts.push(`<ul>${lis.join("")}</ul>`);
      continue;
    }
    if (b.type === "NUMBERED") {
      const lis = [];
      while (i < blocks.length && blocks[i].type === "NUMBERED") {
        lis.push(`<li${blockStyleAttr(blocks[i])}>${renderInlineMarkup(blocks[i].text) || "<br>"}</li>`);
        i++;
      }
      parts.push(`<ol>${lis.join("")}</ol>`);
      continue;
    }
    if (b.type === "DIVIDER") {
      parts.push(`<hr class="rich-divider" contenteditable="false" />`);
    } else if (b.type === "H1") {
      parts.push(`<h1${styleAttr}${dataIndent}>${renderInlineMarkup(b.text) || "<br>"}</h1>`);
    } else if (b.type === "H2") {
      parts.push(`<h2${styleAttr}${dataIndent}>${renderInlineMarkup(b.text) || "<br>"}</h2>`);
    } else if (b.type === "H3") {
      parts.push(`<h3${styleAttr}${dataIndent}>${renderInlineMarkup(b.text) || "<br>"}</h3>`);
    } else if (b.type === "QUOTE") {
      parts.push(`<blockquote class="rich-quote"${styleAttr}${dataIndent}>${renderInlineMarkup(b.text) || "<br>"}</blockquote>`);
    } else if (b.type === "CHECKBOX") {
      parts.push(
        `<div class="wysiwyg-check ${b.checked ? "checked" : ""}"${styleAttr}${dataIndent}>` +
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
      parts.push(`<p${styleAttr}${dataIndent}>${b.text ? renderInlineMarkup(b.text) : "<br>"}</p>`);
    }
    i++;
  }
  return parts.join("");
}

function rgbToHex(rgb) {
  if (!rgb) return null;
  const s = String(rgb).trim();
  if (/^#[0-9a-f]{6}$/i.test(s)) return s.toUpperCase();
  if (/^#[0-9a-f]{3}$/i.test(s)) {
    return ("#" + s[1] + s[1] + s[2] + s[2] + s[3] + s[3]).toUpperCase();
  }
  const m = s.match(/rgb\((\d+),\s*(\d+),\s*(\d+)\)/i);
  if (!m) return null;
  return (
    "#" +
    [Number(m[1]), Number(m[2]), Number(m[3])]
      .map((n) => Math.max(0, Math.min(255, n)).toString(16).padStart(2, "0"))
      .join("")
      .toUpperCase()
  );
}

function readBlockAlign(el) {
  const align = (el?.style?.textAlign || el?.getAttribute?.("align") || "").toUpperCase();
  if (["LEFT", "CENTER", "RIGHT", "JUSTIFY"].includes(align)) return align;
  return "LEFT";
}

function readBlockIndent(el) {
  const attr = Number(el?.getAttribute?.("data-indent") || 0);
  if (Number.isFinite(attr) && attr > 0) return Math.min(3, Math.round(attr));
  const padLeft = parseFloat(el?.style?.paddingLeft || el?.style?.marginLeft || "0");
  if (padLeft >= 10) return Math.min(3, Math.round(padLeft / 20));
  return 0;
}

function serializeInlineNodes(node) {
  if (!node) return "";
  if (node.nodeType === 3) {
    return node.nodeValue || "";
  }
  if (node.nodeType !== 1) return "";

  const tag = node.tagName.toUpperCase();
  if (tag === "BR" || tag === "INPUT") return "";

  let inner = "";
  for (const child of node.childNodes) {
    inner += serializeInlineNodes(child);
  }
  if (!inner) return "";

  if (tag === "CODE") return `\`${inner}\``;
  if (tag === "A") {
    const href = node.getAttribute("href") || "";
    if (/^https?:\/\//i.test(href)) return `[${inner}](${href})`;
    return inner;
  }

  let out = inner;
  const style = node.style || {};
  const td = (style.textDecoration || "") + " " + (style.textDecorationLine || "");
  const isBold = tag === "B" || tag === "STRONG" || style.fontWeight === "bold" || Number(style.fontWeight) >= 600;
  const isItalic = tag === "I" || tag === "EM" || style.fontStyle === "italic";
  const isUnderline = tag === "U" || td.includes("underline");
  const isStrike = tag === "S" || tag === "STRIKE" || tag === "DEL" || td.includes("line-through");
  const isHighlight = tag === "MARK" || (style.backgroundColor && !["transparent", "rgba(0, 0, 0, 0)"].includes(style.backgroundColor));
  const isSup = tag === "SUP";
  const isSub = tag === "SUB";
  const rawColor = tag === "FONT" ? node.getAttribute("color") : style.color;
  const colorHex = rgbToHex(rawColor);

  if (isSup) out = `{{sup}}${out}{{/sup}}`;
  if (isSub) out = `{{sub}}${out}{{/sub}}`;
  if (isHighlight) out = `==${out}==`;
  if (isStrike) out = `~~${out}~~`;
  if (isUnderline && tag !== "A") out = `__${out}__`;
  if (isItalic) out = `_${out}_`;
  if (isBold) out = `**${out}**`;
  if (colorHex && colorHex !== "#0F172A" && colorHex !== "#EDF2F7" && colorHex !== "#000000" && colorHex !== "#FFFFFF") {
    out = `{{color:${colorHex}}}${out}{{/color}}`;
  }
  return out;
}

// Convert Live WYSIWYG contenteditable DOM -> Android RichNoteDocument
export function editorElementToRichDoc(rootEl, fontFamily = "SANS", fontSizeScale = 1.0) {
  const blocks = [];

  function makeBlock(type, text, el, extra = {}) {
    return {
      type,
      text: text || "",
      checked: Boolean(extra.checked),
      rows: extra.rows || [],
      url: extra.url || "",
      align: readBlockAlign(el),
      indentLevel: readBlockIndent(el)
    };
  }

  function walkBlock(el) {
    if (!el) return;
    if (el.nodeType === 3) {
      const txt = (el.nodeValue || "").replace(/\u00a0/g, " ");
      if (txt.trim()) blocks.push(makeBlock("PARAGRAPH", txt, null));
      return;
    }
    if (el.nodeType !== 1) return;
    const tag = el.tagName.toUpperCase();

    if (tag === "HR") {
      blocks.push(makeBlock("DIVIDER", "", el));
      return;
    }

    if (el.classList?.contains("wysiwyg-check")) {
      const cb = el.querySelector('input[type="checkbox"]');
      const span = el.querySelector(".wysiwyg-check-text") || el;
      const text = serializeInlineNodes(span).replace(/\u00a0/g, " ").trimEnd();
      blocks.push(makeBlock("CHECKBOX", text, el, { checked: Boolean(cb?.checked) }));
      return;
    }

    if (tag === "H1") {
      blocks.push(makeBlock("H1", serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), el));
      return;
    }
    if (tag === "H2") {
      blocks.push(makeBlock("H2", serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), el));
      return;
    }
    if (tag === "H3" || tag === "H4") {
      blocks.push(makeBlock("H3", serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), el));
      return;
    }
    if (tag === "BLOCKQUOTE") {
      blocks.push(makeBlock("QUOTE", serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd(), el));
      return;
    }
    if (tag === "UL") {
      for (const li of el.children) {
        if (li.tagName?.toUpperCase() === "LI") {
          blocks.push(makeBlock("BULLET", serializeInlineNodes(li).replace(/\u00a0/g, " ").trimEnd(), li));
        }
      }
      return;
    }
    if (tag === "OL") {
      for (const li of el.children) {
        if (li.tagName?.toUpperCase() === "LI") {
          blocks.push(makeBlock("NUMBERED", serializeInlineNodes(li).replace(/\u00a0/g, " ").trimEnd(), li));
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
      if (rows.length) blocks.push(makeBlock("TABLE", "", el, { rows }));
      return;
    }
    if (tag === "P" || tag === "DIV" || tag === "SECTION") {
      const hasBlockChildren = Array.from(el.children).some((c) => {
        const ct = c.tagName.toUpperCase();
        return ["H1", "H2", "H3", "H4", "UL", "OL", "TABLE", "P", "DIV", "BLOCKQUOTE", "HR"].includes(ct) || c.classList?.contains("wysiwyg-check");
      });
      if (hasBlockChildren) {
        for (const child of el.childNodes) walkBlock(child);
      } else {
        const text = serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd();
        blocks.push(makeBlock("PARAGRAPH", text, el));
      }
      return;
    }

    const fallback = serializeInlineNodes(el).replace(/\u00a0/g, " ").trimEnd();
    if (fallback) blocks.push(makeBlock("PARAGRAPH", fallback, el));
  }

  for (const child of rootEl.childNodes) {
    walkBlock(child);
  }

  while (blocks.length > 1 && blocks[blocks.length - 1].type === "PARAGRAPH" && !blocks[blocks.length - 1].text) {
    blocks.pop();
  }
  return {
    blocks,
    fontFamily: String(fontFamily || "SANS").toUpperCase(),
    fontSizeScale: Math.max(0.8, Math.min(1.5, Number(fontSizeScale || 1.0)))
  };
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
    cloudBackup: "ক্লাউড ও এনক্রিপ্টেড ব্যাকআপ",
    fullNote: "সম্পূর্ণ নোট",
    headingOnly: "শুধু শিরোনাম",
    bijoyConverted: "বিজয় (SutonnyMJ) লেখা স্বয়ংক্রিয়ভাবে ইউনিকোড বাংলায় রূপান্তরিত হয়েছে।",
    convertBijoy: "বিজয় → ইউনিকোড"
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
    cloudBackup: "Cloud & Encrypted Backup",
    fullNote: "Full Note",
    headingOnly: "Heading Only",
    bijoyConverted: "Bijoy (SutonnyMJ) text was automatically converted to Unicode Bangla.",
    convertBijoy: "Bijoy → Unicode"
  }
};
