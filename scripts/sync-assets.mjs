import { existsSync, mkdirSync, readdirSync, readFileSync, unlinkSync, writeFileSync } from "node:fs";
import path from "node:path";
import { parseArgs } from "node:util";

const ROOT_DIR = path.resolve(import.meta.dirname, "..");
const WEB = "apps/web/public";
const ANDROID = "apps/android/app/src/main";
const SVG = /^art_.*\.svg$/;
const TEXTURE = /\.webp$/;
const GENERATED = "<!-- Auto-generated from SVG, do not edit directly -->";

const UNSUPPORTED_TAGS = new Set([
  "style",
  "defs",
  "filter",
  "linearGradient",
  "radialGradient",
  "clipPath",
  "mask",
  "use",
]);

const UNSUPPORTED_ATTRS = new Set(["transform", "style", "class", "stroke-dasharray"]);

const SUPPORTED_TAGS = new Set(["svg", "g", "path", "polygon", "circle", "line"]);

const INHERITABLE_ATTRS = [
  "fill",
  "fill-opacity",
  "stroke",
  "stroke-width",
  "stroke-linejoin",
  "stroke-linecap",
  "stroke-opacity",
];

const ATTR_MAP = [
  ["fill", "android:fillColor", (v) => v !== "none"],
  ["fill-opacity", "android:fillAlpha", () => true],
  ["stroke", "android:strokeColor", (v) => v !== "none"],
  ["stroke-width", "android:strokeWidth", () => true],
  ["stroke-linejoin", "android:strokeLineJoin", () => true],
  ["stroke-linecap", "android:strokeLineCap", () => true],
  ["stroke-opacity", "android:strokeAlpha", () => true],
];

function fmt(n) {
  const rounded = Math.round(n * 10000) / 10000;
  if (Object.is(rounded, -0) || rounded === 0) return "0";
  return rounded.toFixed(4).replace(/\.?0+$/, "");
}

function escapeXmlAttr(value) {
  return String(value)
    .replaceAll("&", "&amp;")
    .replaceAll('"', "&quot;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;");
}

function parseAttributes(attrText, fileName, tagName) {
  const attrs = {};
  const attrRe = /([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
  let lastIndex = 0;
  let match;
  while ((match = attrRe.exec(attrText)) !== null) {
    const gap = attrText.slice(lastIndex, match.index);
    if (gap.trim().length > 0) {
      throw new Error(`${fileName}: malformed attributes on <${tagName}> near "${gap.trim()}"`);
    }
    const name = match[1];
    const value = match[2] ?? match[3] ?? "";
    if (UNSUPPORTED_ATTRS.has(name)) {
      throw new Error(`${fileName}: unsupported attribute "${name}" on <${tagName}>`);
    }
    attrs[name] = value;
    lastIndex = attrRe.lastIndex;
  }
  const trailing = attrText.slice(lastIndex);
  if (trailing.trim().length > 0) {
    throw new Error(`${fileName}: malformed attributes on <${tagName}> near "${trailing.trim()}"`);
  }
  return attrs;
}

function requireNumber(attrs, name, fileName, tagName) {
  const raw = attrs[name];
  if (raw === undefined) {
    throw new Error(`${fileName}: <${tagName}> is missing required attribute "${name}"`);
  }
  const num = Number(raw);
  if (!Number.isFinite(num)) {
    throw new Error(`${fileName}: <${tagName}> attribute "${name}" is not a valid number: "${raw}"`);
  }
  return num;
}

function shapeToPathData(tagName, attrs, fileName) {
  if (tagName === "path") {
    const d = attrs.d?.trim();
    if (!d) {
      throw new Error(`${fileName}: <path> is missing required attribute "d"`);
    }
    return d;
  }

  if (tagName === "polygon") {
    const raw = attrs.points?.trim();
    if (!raw) {
      throw new Error(`${fileName}: <polygon> is missing required attribute "points"`);
    }
    const tokens = raw.split(/[\s,]+/).filter(Boolean);
    if (tokens.length < 4 || tokens.length % 2 !== 0) {
      throw new Error(`${fileName}: <polygon> requires an even number of >=4 coordinates`);
    }
    const nums = tokens.map((token) => {
      const n = Number(token);
      if (!Number.isFinite(n)) {
        throw new Error(`${fileName}: invalid polygon coordinate "${token}"`);
      }
      return n;
    });
    const parts = [`M ${fmt(nums[0])},${fmt(nums[1])}`];
    for (let i = 2; i < nums.length; i += 2) {
      parts.push(`L ${fmt(nums[i])},${fmt(nums[i + 1])}`);
    }
    parts.push("Z");
    return parts.join(" ");
  }

  if (tagName === "line") {
    const x1 = requireNumber(attrs, "x1", fileName, tagName);
    const y1 = requireNumber(attrs, "y1", fileName, tagName);
    const x2 = requireNumber(attrs, "x2", fileName, tagName);
    const y2 = requireNumber(attrs, "y2", fileName, tagName);
    return `M ${fmt(x1)},${fmt(y1)} L ${fmt(x2)},${fmt(y2)}`;
  }

  if (tagName === "circle") {
    const cx = requireNumber(attrs, "cx", fileName, tagName);
    const cy = requireNumber(attrs, "cy", fileName, tagName);
    const r = requireNumber(attrs, "r", fileName, tagName);
    if (r < 0) {
      throw new Error(`${fileName}: <circle> radius must be non-negative: ${r}`);
    }
    const startX = fmt(cx - r);
    const cyStr = fmt(cy);
    const rStr = fmt(r);
    const dStr = fmt(2 * r);
    return `M ${startX},${cyStr} a ${rStr},${rStr} 0 1,0 ${dStr},0 a ${rStr},${rStr} 0 1,0 -${dStr},0 Z`;
  }

  throw new Error(`${fileName}: unsupported shape tag <${tagName}>`);
}

function mergeInherited(parent, own) {
  const merged = { ...parent };
  for (const key of INHERITABLE_ATTRS) {
    if (Object.hasOwn(own, key)) {
      merged[key] = own[key];
    }
  }
  return merged;
}

function convertSvgToVectorDrawable(svgContent, fileName) {
  const tokenRe = /<!--([\s\S]*?)-->|<\/([A-Za-z_][A-Za-z0-9_.:-]*)\s*>|<([A-Za-z_][A-Za-z0-9_.:-]*)([\s\S]*?)(\/?)>/g;

  let viewportWidth = 100;
  let viewportHeight = 100;
  let width = 100;
  let height = 100;
  let sawSvgRoot = false;
  let insideSvg = false;
  let sawClosingSvg = false;

  const groupStack = [{}];
  const entries = [];

  let match;
  while ((match = tokenRe.exec(svgContent)) !== null) {
    if (match[1] !== undefined) {
      if (insideSvg) {
        entries.push({ type: "comment", text: match[1] });
      }
      continue;
    }

    if (match[2] !== undefined) {
      const closeName = match[2];
      if (closeName === "svg") {
        if (!insideSvg) {
          throw new Error(`${fileName}: unexpected closing </svg>`);
        }
        insideSvg = false;
        sawClosingSvg = true;
      } else if (closeName === "g") {
        if (groupStack.length <= 1) {
          throw new Error(`${fileName}: unexpected closing </g>`);
        }
        groupStack.pop();
      } else if (!SUPPORTED_TAGS.has(closeName)) {
        throw new Error(`${fileName}: unsupported closing tag </${closeName}>`);
      }
      continue;
    }

    const tagName = match[3];
    const attrText = match[4] ?? "";
    const selfClosing = match[5] === "/";

    if (UNSUPPORTED_TAGS.has(tagName)) {
      throw new Error(`${fileName}: unsupported tag <${tagName}>`);
    }
    if (!SUPPORTED_TAGS.has(tagName)) {
      throw new Error(`${fileName}: unsupported tag <${tagName}>`);
    }

    const attrs = parseAttributes(attrText, fileName, tagName);

    if (tagName === "svg") {
      if (sawSvgRoot) {
        throw new Error(`${fileName}: multiple <svg> roots are not supported`);
      }
      sawSvgRoot = true;
      insideSvg = !selfClosing;

      const viewBoxRaw = attrs.viewBox?.trim() ?? "0 0 100 100";
      const vb = viewBoxRaw.split(/[\s,]+/).filter(Boolean).map(Number);
      if (vb.length !== 4 || vb.some((n) => !Number.isFinite(n))) {
        throw new Error(`${fileName}: invalid viewBox "${viewBoxRaw}"`);
      }
      if (vb[0] !== 0 || vb[1] !== 0) {
        throw new Error(`${fileName}: viewBox origin must be 0 0, got "${viewBoxRaw}"`);
      }
      if (vb[2] <= 0 || vb[3] <= 0) {
        throw new Error(`${fileName}: viewBox dimensions must be positive, got "${viewBoxRaw}"`);
      }
      viewportWidth = vb[2];
      viewportHeight = vb[3];
      width = attrs.width ? Number.parseFloat(attrs.width) : viewportWidth;
      height = attrs.height ? Number.parseFloat(attrs.height) : viewportHeight;
      if (!Number.isFinite(width) || width <= 0 || !Number.isFinite(height) || height <= 0) {
        throw new Error(`${fileName}: invalid svg width/height`);
      }
      continue;
    }

    if (!insideSvg) {
      throw new Error(`${fileName}: <${tagName}> appears outside <svg>`);
    }

    if (tagName === "g") {
      if (!selfClosing) {
        groupStack.push(mergeInherited(groupStack[groupStack.length - 1], attrs));
      }
      continue;
    }

    const effective = { ...mergeInherited(groupStack[groupStack.length - 1], attrs), ...attrs };
    const pathData = shapeToPathData(tagName, attrs, fileName);
    const outAttrs = [`android:pathData="${escapeXmlAttr(pathData)}"`];
    for (const [svgKey, androidKey, shouldEmit] of ATTR_MAP) {
      const value = effective[svgKey];
      if (value !== undefined && shouldEmit(value)) {
        outAttrs.push(`${androidKey}="${escapeXmlAttr(value)}"`);
      }
    }
    entries.push({ type: "path", attrs: outAttrs });
  }

  if (!sawSvgRoot || (!sawClosingSvg && insideSvg)) {
    throw new Error(`${fileName}: missing or unclosed <svg> root element`);
  }
  if (groupStack.length !== 1) {
    throw new Error(`${fileName}: unclosed <g> element`);
  }

  const lines = [
    '<?xml version="1.0" encoding="utf-8"?>',
    GENERATED,
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
    `    android:width="${fmt(width)}dp"`,
    `    android:height="${fmt(height)}dp"`,
    `    android:viewportWidth="${fmt(viewportWidth)}"`,
    `    android:viewportHeight="${fmt(viewportHeight)}">`,
  ];

  for (const entry of entries) {
    if (entry.type === "comment") {
      lines.push(`    <!--${entry.text}-->`);
    } else {
      lines.push("    <path");
      for (let i = 0; i < entry.attrs.length; i += 1) {
        const suffix = i === entry.attrs.length - 1 ? " />" : "";
        lines.push(`        ${entry.attrs[i]}${suffix}`);
      }
    }
  }

  lines.push("</vector>");
  return `${lines.join("\n")}\n`;
}

function readSources(folder, pattern) {
  const dir = path.join(ROOT_DIR, "assets", folder);
  const names = readdirSync(dir).filter((name) => pattern.test(name)).sort();
  if (!names.length) throw new Error(`No matching assets in ${dir}`);
  return new Map(names.map((name) => [name, readFileSync(path.join(dir, name))]));
}

const { values } = parseArgs({
  options: {
    check: { type: "boolean" },
    web: { type: "boolean" },
    vectors: { type: "boolean" },
  },
});
if (values.web && values.vectors) throw new Error("Use either --web or --vectors");

function sync(folder, files, pattern) {
  const dir = path.join(ROOT_DIR, folder);
  const existing = existsSync(dir) ? readdirSync(dir) : [];
  if (!values.check) mkdirSync(dir, { recursive: true });

  for (const [name, data] of files) {
    const dest = path.join(dir, name);
    const found = existsSync(dest);
    if (found && readFileSync(dest).equals(data)) continue;
    if (values.check) {
      console.error(`${found ? "out of sync" : "missing"} ${folder}/${name}`);
      process.exitCode = 1;
    } else {
      writeFileSync(dest, data);
    }
  }

  // Only prune managed files. Other public assets and native drawables stay untouched.
  for (const name of existing) {
    if (!pattern.test(name) || files.has(name)) continue;
    const dest = path.join(dir, name);
    if (name.endsWith(".xml") && !readFileSync(dest, "utf8").includes(GENERATED)) continue;
    if (values.check) {
      console.error(`obsolete ${folder}/${name}`);
      process.exitCode = 1;
    } else {
      unlinkSync(dest);
    }
  }
}

const artwork = readSources("svg", SVG);
const textures = values.vectors ? null : readSources("moto", TEXTURE);
if (!values.web) {
  const vectors = new Map();
  for (const [name, data] of artwork) {
    const xml = convertSvgToVectorDrawable(data.toString("utf8"), name);
    vectors.set(name.replace(/\.svg$/, ".xml"), Buffer.from(xml));
  }
  sync(`${ANDROID}/res/drawable`, vectors, /^art_.*\.xml$/);
  if (textures) sync(`${ANDROID}/assets`, textures, TEXTURE);
}
if (textures) {
  sync(`${WEB}/art`, artwork, SVG);
  sync(`${WEB}/moto`, textures, TEXTURE);
}

if (process.exitCode) {
  console.error('Run "pnpm sync:assets" to refresh the generated files.');
} else if (values.vectors) {
  console.log(`${artwork.size} Android VectorDrawable files are up to date.`);
} else {
  const platforms = values.web ? "Web" : "Web and Android";
  console.log(`${platforms} up to date (${artwork.size} illustrations, ${textures.size} textures).`);
}
