import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT_DIR = path.resolve(__dirname, "..");
const SRC_DIR = path.join(ROOT_DIR, "public", "art");
const OUT_DIR = path.join(ROOT_DIR, "android", "app", "src", "main", "res", "drawable");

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
    "<!-- Auto-generated from SVG, do not edit directly -->",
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

function main() {
  const args = process.argv.slice(2);
  const checkOnly = args.includes("--check");
  const unknownArgs = args.filter((arg) => arg !== "--check");
  if (unknownArgs.length > 0) {
    console.error(`Unknown argument(s): ${unknownArgs.join(", ")}`);
    process.exit(1);
  }

  if (!existsSync(SRC_DIR)) {
    console.error(`Source directory not found: ${SRC_DIR}`);
    process.exit(1);
  }

  const svgFiles = readdirSync(SRC_DIR)
    .filter((name) => /^art_.*\.svg$/.test(name))
    .sort((a, b) => a.localeCompare(b));

  if (svgFiles.length === 0) {
    console.error(`No art_*.svg files found in ${SRC_DIR}`);
    process.exit(1);
  }

  const outputs = svgFiles.map((svgFile) => {
    const srcPath = path.join(SRC_DIR, svgFile);
    const xmlFile = svgFile.replace(/\.svg$/, ".xml");
    const outPath = path.join(OUT_DIR, xmlFile);
    const svgContent = readFileSync(srcPath, "utf8");
    const xmlContent = convertSvgToVectorDrawable(svgContent, svgFile);
    return { svgFile, xmlFile, outPath, xmlContent };
  });

  if (checkOnly) {
    const problems = [];
    for (const { svgFile, xmlFile, outPath, xmlContent } of outputs) {
      if (!existsSync(outPath)) {
        problems.push(`missing ${path.relative(ROOT_DIR, outPath)} (from ${svgFile})`);
        continue;
      }
      const existing = readFileSync(outPath, "utf8");
      if (existing !== xmlContent) {
        problems.push(`out of sync ${path.relative(ROOT_DIR, outPath)} (from ${svgFile})`);
      } else {
        console.log(`ok ${xmlFile}`);
      }
    }
    if (problems.length > 0) {
      for (const problem of problems) {
        console.error(`error: ${problem}`);
      }
      console.error('Run "pnpm sync:art" to regenerate Android VectorDrawable files.');
      process.exit(1);
    }
    console.log(`All ${outputs.length} VectorDrawable file(s) are up to date.`);
    return;
  }

  mkdirSync(OUT_DIR, { recursive: true });
  for (const { svgFile, xmlFile, outPath, xmlContent } of outputs) {
    writeFileSync(outPath, xmlContent, "utf8");
    console.log(`generated ${path.relative(ROOT_DIR, outPath)} <- public/art/${svgFile}`);
    void xmlFile;
  }
}

main();
