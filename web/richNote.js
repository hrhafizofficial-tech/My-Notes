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
      if (b.type === "PAGE_BREAK") return "";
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
        case "PAGE_BREAK":
          num = 0;
          return `<div class="rich-page-break" data-page-break="true"><span>— পাতা বিরতি / Page Break —</span></div>`;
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
    } else if (b.type === "PAGE_BREAK") {
      parts.push(`<div class="wysiwyg-page-break" contenteditable="false" data-page-break="true"><span>— পাতা বিরতি / Page Break —</span></div>`);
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

    if (el.classList?.contains("wysiwyg-page-break") || el.classList?.contains("rich-page-break") || el.getAttribute?.("data-page-break") === "true") {
      blocks.push(makeBlock("PAGE_BREAK", "", el));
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
        return ["H1", "H2", "H3", "H4", "UL", "OL", "TABLE", "P", "DIV", "BLOCKQUOTE", "HR"].includes(ct) ||
          c.classList?.contains("wysiwyg-check") ||
          c.classList?.contains("wysiwyg-page-break") ||
          c.getAttribute?.("data-page-break") === "true";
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

/**
 * Sanitizes rich HTML pasted from Microsoft Word, Google Docs, LibreOffice, WPS, or browsers.
 * Strips unsafe tags/attributes/Word XML comments while preserving formatting, tables, lists,
 * alignment, indentation, colors, highlights, superscript/subscript, links, and page breaks.
 * Optionally auto-converts SutonnyMJ / Bijoy text nodes to Unicode Bangla.
 */
export function sanitizeWordHtml(rawHtml, autoConvertBijoyFn = null) {
  let convertedBijoy = false;
  if (!rawHtml || typeof rawHtml !== "string") {
    return { html: "", convertedBijoy };
  }

  let cleaned = rawHtml
    .replace(/<!\[if[\s\S]*?<!\[endif\]>/gi, "")
    .replace(/<!--[\s\S]*?-->/g, "")
    .replace(/<(script|style|xml|head|meta|link|title|iframe|object|embed|form|o:p|v:[^>]+)[^>]*>[\s\S]*?<\/\1>/gi, "")
    .replace(/<(meta|link|o:p|w:[^>]+|xml|!DOCTYPE)[^>]*\/?>/gi, "");

  const bodyMatch = cleaned.match(/<body[^>]*>([\s\S]*?)<\/body>/i);
  if (bodyMatch) cleaned = bodyMatch[1];

  if (typeof DOMParser === "undefined") {
    return { html: cleaned, convertedBijoy };
  }

  const doc = new DOMParser().parseFromString(cleaned, "text/html");
  const ALLOWED_TAGS = new Set([
    "P", "DIV", "BR", "HR",
    "H1", "H2", "H3", "H4", "H5", "H6",
    "BLOCKQUOTE", "UL", "OL", "LI",
    "B", "STRONG", "I", "EM", "U", "S", "STRIKE", "DEL",
    "SUP", "SUB", "MARK", "CODE", "SPAN", "FONT", "A",
    "TABLE", "THEAD", "TBODY", "TR", "TH", "TD"
  ]);

  function normalizeColor(val) {
    if (!val) return null;
    const s = String(val).trim();
    if (/^#([0-9a-f]{3}|[0-9a-f]{6})$/i.test(s)) return s;
    const rgb = s.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/i);
    if (rgb) return `rgb(${rgb[1]}, ${rgb[2]}, ${rgb[3]})`;
    const named = s.toLowerCase();
    if (["red","blue","green","purple","orange","gray","grey","navy","teal","maroon","brown","yellow","cyan","lime","pink"].includes(named)) return named;
    return null;
  }

  function buildSafeStyle(el) {
    const st = el.style || {};
    const out = [];
    const align = (st.textAlign || el.getAttribute("align") || "").toLowerCase();
    if (["left", "center", "right", "justify"].includes(align)) {
      out.push(`text-align:${align}`);
    }
    const rawMl = st.marginLeft || st.paddingLeft || "";
    const mlMatch = rawMl.match(/([0-9.]+)(pt|px|em|in|cm)?/i);
    if (mlMatch) {
      const val = parseFloat(mlMatch[1]);
      const unit = (mlMatch[2] || "pt").toLowerCase();
      const pt = unit === "in" ? val * 72 : unit === "cm" ? val * 28.35 : unit === "em" ? val * 12 : unit === "px" ? val * 0.75 : val;
      if (pt >= 20) {
        const lvl = pt >= 72 ? 3 : pt >= 48 ? 2 : 1;
        out.push(`padding-left:${lvl * 20}px`);
      }
    }
    const fw = (st.fontWeight || "").toLowerCase();
    if (fw === "bold" || Number(fw) >= 600) out.push("font-weight:bold");
    if ((st.fontStyle || "").toLowerCase() === "italic") out.push("font-style:italic");
    const td = ((st.textDecoration || "") + " " + (st.textDecorationLine || "")).toLowerCase();
    const tdParts = [];
    if (td.includes("underline")) tdParts.push("underline");
    if (td.includes("line-through")) tdParts.push("line-through");
    if (tdParts.length) out.push(`text-decoration:${tdParts.join(" ")}`);
    const rawColor = el.tagName === "FONT" ? (el.getAttribute("color") || st.color) : st.color;
    const safeColor = normalizeColor(rawColor);
    if (safeColor && !["#000000", "#000", "rgb(0, 0, 0)", "#111827", "#0f172a"].includes(safeColor.toLowerCase())) {
      out.push(`color:${safeColor}`);
    }
    const rawBg = (st.backgroundColor || st.background || "").toLowerCase();
    if (rawBg && !["transparent", "none", "white", "#fff", "#ffffff", "rgba(0, 0, 0, 0)"].includes(rawBg)) {
      const safeBg = normalizeColor(rawBg);
      if (safeBg) out.push(`background-color:${safeBg}`);
    }
    const va = (st.verticalAlign || "").toLowerCase();
    if (va === "super" || va === "sub") out.push(`vertical-align:${va}`);
    return out.join(";");
  }

  function hasPageBreak(el) {
    const rawStyle = (el.getAttribute?.("style") || "").toLowerCase();
    return /page-break-(before|after)\s*:\s*always|break-(before|after)\s*:\s*page/.test(rawStyle);
  }

  function cloneCleanNode(node, inSutonny = false) {
    if (node.nodeType === 3) {
      let text = (node.nodeValue || "").replace(/\r\n|\r|\n/g, " ");
      if (typeof autoConvertBijoyFn === "function" && text.trim()) {
        const res = autoConvertBijoyFn(text, inSutonny);
        if (res && res.converted) {
          text = res.text;
          convertedBijoy = true;
        }
      }
      return document.createTextNode(text);
    }
    if (node.nodeType !== 1) return document.createDocumentFragment();

    const tag = node.tagName.toUpperCase();
    if (["SCRIPT", "STYLE", "XML", "META", "LINK", "TITLE", "IFRAME", "OBJECT", "EMBED"].includes(tag)) {
      return document.createDocumentFragment();
    }

    const ff = (node.style?.fontFamily || node.getAttribute?.("face") || "").toLowerCase();
    const isSutonnyHere = inSutonny || ff.includes("sutonny");
    const pageBreakBefore = hasPageBreak(node) && /page-break-before\s*:\s*always|break-before\s*:\s*page/i.test(node.getAttribute?.("style") || "");
    const pageBreakAfter = hasPageBreak(node) && /page-break-after\s*:\s*always|break-after\s*:\s*page/i.test(node.getAttribute?.("style") || "");

    const frag = document.createDocumentFragment();
    const makeBreakEl = () => {
      const brk = document.createElement("div");
      brk.className = "wysiwyg-page-break";
      brk.setAttribute("contenteditable", "false");
      brk.setAttribute("data-page-break", "true");
      brk.innerHTML = "<span>— পাতা বিরতি / Page Break —</span>";
      return brk;
    };

    if (pageBreakBefore) frag.appendChild(makeBreakEl());

    if (!ALLOWED_TAGS.has(tag)) {
      for (const ch of node.childNodes) {
        frag.appendChild(cloneCleanNode(ch, isSutonnyHere));
      }
      if (pageBreakAfter) frag.appendChild(makeBreakEl());
      return frag;
    }

    if (tag === "BR") {
      if (!pageBreakBefore && !pageBreakAfter) frag.appendChild(document.createElement("br"));
      if (pageBreakAfter) frag.appendChild(makeBreakEl());
      return frag;
    }
    if (tag === "HR") {
      const hr = document.createElement("hr");
      hr.className = "rich-divider";
      frag.appendChild(hr);
      return frag;
    }

    const outTag = ["H4", "H5", "H6"].includes(tag) ? "H3" : tag === "FONT" ? "SPAN" : tag;
    const outEl = document.createElement(outTag.toLowerCase());
    if (outTag === "TABLE") outEl.className = "rich-table wysiwyg-table";
    if (outTag === "BLOCKQUOTE") outEl.className = "rich-quote";
    if (outTag === "CODE") outEl.className = "rich-code";
    if (outTag === "A") {
      const href = node.getAttribute("href") || "";
      if (/^https?:\/\//i.test(href)) {
        outEl.setAttribute("href", href);
        outEl.setAttribute("target", "_blank");
        outEl.setAttribute("rel", "noopener noreferrer");
        outEl.className = "rich-link";
      }
    }
    const safeStyle = buildSafeStyle(node);
    if (safeStyle) outEl.setAttribute("style", safeStyle);

    for (const ch of node.childNodes) {
      outEl.appendChild(cloneCleanNode(ch, isSutonnyHere));
    }

    frag.appendChild(outEl);
    if (pageBreakAfter) frag.appendChild(makeBreakEl());
    return frag;
  }

  const wrapper = document.createElement("div");
  for (const ch of doc.body.childNodes) {
    wrapper.appendChild(cloneCleanNode(ch, false));
  }
  return { html: wrapper.innerHTML, convertedBijoy };
}

/**
 * Generates a multi-page A4 Word-compatible HTML (.doc) string from a note's title & bodyJson.
 */
export function buildWordDocHtml(title, bodyJson) {
  const doc = decodeBodyJson(bodyJson);
  const fontCss = fontCssFromFamily(doc.fontFamily);
  const scale = Math.max(0.8, Math.min(1.5, Number(doc.fontSizeScale || 1.0)));
  let num = 0;

  const bodyHtml = (doc.blocks || [])
    .map((b) => {
      const styleAttr = blockStyleAttr(b);
      switch (b.type) {
        case "PAGE_BREAK":
          num = 0;
          return `<br clear="all" style="page-break-before:always;mso-break-type:section-break" />`;
        case "DIVIDER":
          num = 0;
          return `<hr style="border:none;border-top:1px solid #cbd5e1;margin:10pt 0" />`;
        case "H1":
          num = 0;
          return `<h1${styleAttr} style="font-size:18pt;color:#1565c0;margin:10pt 0 4pt">${renderInlineMarkup(b.text)}</h1>`;
        case "H2":
          num = 0;
          return `<h2${styleAttr} style="font-size:15pt;color:#1e293b;margin:8pt 0 3pt">${renderInlineMarkup(b.text)}</h2>`;
        case "H3":
          num = 0;
          return `<h3${styleAttr} style="font-size:13pt;color:#334155;margin:6pt 0 2pt">${renderInlineMarkup(b.text)}</h3>`;
        case "QUOTE":
          num = 0;
          return `<blockquote${styleAttr} style="border-left:3pt solid #1565c0;padding-left:10pt;margin:6pt 0;color:#475569;font-style:italic">${renderInlineMarkup(b.text)}</blockquote>`;
        case "BULLET":
          num = 0;
          return `<p${styleAttr} style="margin:2pt 0 2pt 16pt">• ${renderInlineMarkup(b.text)}</p>`;
        case "NUMBERED":
          num += 1;
          return `<p${styleAttr} style="margin:2pt 0 2pt 16pt">${num}. ${renderInlineMarkup(b.text)}</p>`;
        case "CHECKBOX":
          num = 0;
          return `<p${styleAttr} style="margin:2pt 0 2pt 12pt">${b.checked ? "☑" : "☐"} ${renderInlineMarkup(b.text)}</p>`;
        case "TABLE":
          num = 0;
          if (!b.rows || !b.rows.length) return "";
          return `<table style="width:100%;border-collapse:collapse;margin:8pt 0;font-size:10.5pt">
            <thead><tr>${(b.rows[0] || []).map((c) => `<th style="border:1px solid #94a3b8;padding:5pt;background:#eef3fb;text-align:left">${renderInlineMarkup(c)}</th>`).join("")}</tr></thead>
            <tbody>${b.rows.slice(1).map((r) => `<tr>${r.map((c) => `<td style="border:1px solid #cbd5e1;padding:5pt">${renderInlineMarkup(c)}</td>`).join("")}</tr>`).join("")}</tbody>
          </table>`;
        case "IMAGE":
          num = 0;
          return `<p style="color:#475569;font-style:italic">[Image: ${esc(b.text || b.url || "Image")}]</p>`;
        default:
          num = 0;
          return b.text ? `<p${styleAttr} style="margin:3pt 0">${renderInlineMarkup(b.text)}</p>` : `<p style="margin:3pt 0">&nbsp;</p>`;
      }
    })
    .join("\n");

  const safeTitle = esc(title || "Note");
  return `<!DOCTYPE html>
<html xmlns:o="urn:schemas-microsoft-com:office:office"
      xmlns:w="urn:schemas-microsoft-com:office:word"
      xmlns="http://www.w3.org/TR/REC-html40">
<head>
<meta charset="utf-8" />
<title>${safeTitle}</title>
<style>
  @page { size: A4; margin: 18mm 16mm; }
  body { font-family: ${fontCss}; font-size: ${(11.5 * scale).toFixed(1)}pt; color: #0f172a; line-height: 1.55; }
  .doc-title { font-size: 20pt; font-weight: bold; color: #1565c0; border-bottom: 1.5pt solid #cbd5e1; padding-bottom: 6pt; margin-bottom: 12pt; }
  mark, .rich-highlight { background: #fef08a; color: #1f2937; }
  code, .rich-code { font-family: Consolas, monospace; background: #f1f5f9; color: #b91c1c; padding: 1pt 3pt; }
</style>
</head>
<body>
<div class="doc-title">${safeTitle}</div>
${bodyHtml}
</body>
</html>`;
}

/**
 * Generates clean printable A4 HTML for multi-page Print / Save as PDF in the browser.
 */
export function buildPrintableNoteHtml(title, bodyJson) {
  const safeTitle = esc(title || "Note");
  return `<!DOCTYPE html>
<html lang="bn">
<head>
<meta charset="utf-8" />
<title>${safeTitle}</title>
<style>
  @page { size: A4; margin: 16mm; }
  body { font-family: system-ui, -apple-system, "Noto Sans Bengali", "Segoe UI", sans-serif; color: #0f172a; margin: 0; padding: 0; line-height: 1.55; }
  h1.print-title { font-size: 22pt; color: #1565c0; border-bottom: 2px solid #dbe3ef; padding-bottom: 8px; margin: 0 0 14px; }
  .rich-h1 { font-size: 17pt; color: #1565c0; margin: 12px 0 4px; }
  .rich-h2 { font-size: 14pt; margin: 10px 0 4px; }
  .rich-h3 { font-size: 12pt; margin: 8px 0 3px; }
  .rich-p { margin: 4px 0; }
  .rich-bullet { margin: 3px 0; padding-left: 8px; }
  .rich-quote { border-left: 4px solid #1565c0; background: #f1f5f9; padding: 8px 12px; margin: 8px 0; font-style: italic; }
  .rich-divider { border: none; border-top: 1px solid #cbd5e1; margin: 12px 0; }
  .rich-page-break { page-break-before: always; break-before: page; height: 0; visibility: hidden; }
  .rich-table { width: 100%; border-collapse: collapse; margin: 10px 0; font-size: 10.5pt; }
  .rich-table th, .rich-table td { border: 1px solid #94a3b8; padding: 6px 8px; text-align: left; }
  .rich-table th { background: #eef3fb; }
  .rich-highlight { background: #fef08a; color: #1f2937; padding: 0 3px; }
  .rich-code { font-family: Consolas, monospace; background: #f1f5f9; color: #b91c1c; padding: 1px 4px; border-radius: 3px; }
  .rich-check { display: flex; align-items: center; gap: 6px; margin: 3px 0; }
  .rich-check.checked span { text-decoration: line-through; color: #64748b; }
  .rich-link { color: #1565c0; }
</style>
</head>
<body>
<h1 class="print-title">${safeTitle}</h1>
${renderRichBlocksHtml(bodyJson, "print")}
<script>window.onload = function(){ setTimeout(function(){ window.print(); }, 250); };</script>
</body>
</html>`;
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
