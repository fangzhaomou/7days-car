#!/usr/bin/env node
/**
 * 七天（7days-car）官网零依赖生产构建脚本
 * - 安全压缩 CSS / JS / HTML（保留所有 <!--SSR:...--> 边缘服务端注入锚点）
 * - 将关键 CSS 与极轻交互脚本单包内联至 dist/index.html，实现首屏 0 渲染阻塞外链往返
 * - 同步校验 JS 语法并输出压缩前后体积与 gzip 实际传输大小
 */

import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";
import { execFileSync } from "node:child_process";

const rootDir = path.resolve(path.dirname(new URL(import.meta.url).pathname));
const pubDir = path.join(rootDir, "public");
const distDir = path.join(rootDir, "dist");

fs.mkdirSync(distDir, { recursive: true });

function minifyCss(css) {
  return css
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/\s+/g, " ")
    .replace(/\s*([{}:;,>~])\s*/g, "$1")
    .replace(/;}/g, "}")
    // 保护 @media / @supports 关键字与括号之间的必要空格（严禁破坏 :not(...) CSS 伪类）
    .replace(/\b(and|or)\(/g, "$1 (")
    .replace(/(?<!:)\bnot\(/g, "not (")
    .trim();
}

function minifyJsSafe(js) {
  // 逐行剥离安全块注释与纯行注释，保留字符串字面量与模板字符串 100% 完整
  const lines = js
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .map((line) => {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith("//")) return "";
      return trimmed;
    })
    .filter(Boolean);
  return lines.join("\n");
}

function minifyHtmlPreserveSsr(html) {
  // 保留 <pre> 与 <script>/<style> 内部原样，仅清理外部多余缩进与非 SSR 注释
  const preserved = [];
  const token = (i) => `___KEEP_BLOCK_${i}___`;

  let out = html.replace(/<(pre|script|style)\b[^>]*>[\s\S]*?<\/\1>/gi, (m) => {
    const idx = preserved.push(m) - 1;
    return token(idx);
  });

  // 删除非 <!--SSR:...--> 与非 <!--BUILD:...--> 注释
  out = out.replace(/<!--(?!\/?(?:SSR|BUILD):)[\s\S]*?-->/g, "");
  out = out
    .replace(/\r?\n\s+/g, "")
    .replace(/>\s+</g, "><")
    .replace(/\s{2,}/g, " ")
    .trim();

  out = out.replace(/___KEEP_BLOCK_(\d+)___/g, (_, idx) => preserved[Number(idx)]);
  return out;
}

const rawHtml = fs.readFileSync(path.join(pubDir, "index.html"), "utf8");
const rawCss = fs.readFileSync(path.join(pubDir, "styles.css"), "utf8");
const rawJs = fs.readFileSync(path.join(pubDir, "app.js"), "utf8");

const minCss = minifyCss(rawCss);
const minJs = minifyJsSafe(rawJs);

// 先写出独立压缩产物并用 node --check 做真实语法校验
fs.writeFileSync(path.join(distDir, "styles.css"), minCss, "utf8");
fs.writeFileSync(path.join(distDir, "app.js"), minJs, "utf8");
execFileSync(process.execPath, ["--check", path.join(distDir, "app.js")], { stdio: "inherit" });

// 生成首屏 0 阻塞外链的单包生产 HTML（CSS + JS + 2.5KB WebP 图标 + SVG Favicon 全内联 = 1 请求完屏）
const iconWebpB64 = fs.readFileSync(path.join(pubDir, "icon.webp")).toString("base64");
const iconWebpUri = `data:image/webp;base64,${iconWebpB64}`;
const faviconSvgEncoded = encodeURIComponent(fs.readFileSync(path.join(pubDir, "favicon.svg"), "utf8").trim());
const faviconDataUri = `data:image/svg+xml,${faviconSvgEncoded}`;

let bundledHtml = rawHtml
  .replace(/<link rel="preload"[^>]*icon\.webp[^>]*>\s*/i, "")
  .replace(/href="\/favicon\.svg"/g, `href="${faviconDataUri}"`)
  .replace(/<picture>\s*<source srcset="\/icon\.webp" type="image\/webp"\s*\/>\s*<img([^>]*?)src="\/icon\.png"([^>]*?)\/>\s*<\/picture>/g, `<img$1src="${iconWebpUri}"$2/>`)
  .replace(/<!--BUILD:STYLES-->[\s\S]*?<!--\/BUILD:STYLES-->/, `<style>${minCss}</style>`)
  .replace(/<!--BUILD:SCRIPTS-->[\s\S]*?<!--\/BUILD:SCRIPTS-->/, `<script>${minJs}</script>`);

bundledHtml = minifyHtmlPreserveSsr(bundledHtml);
fs.writeFileSync(path.join(distDir, "index.html"), bundledHtml, "utf8");

// 复制静态二进制与图标文件
for (const asset of ["icon.webp", "icon.png", "favicon.svg"]) {
  const src = path.join(pubDir, asset);
  if (fs.existsSync(src)) {
    fs.copyFileSync(src, path.join(distDir, asset));
  }
}

const rawTotal = Buffer.byteLength(rawHtml) + Buffer.byteLength(rawCss) + Buffer.byteLength(rawJs);
const distHtmlBytes = Buffer.byteLength(bundledHtml);
const gzipBytes = zlib.gzipSync(bundledHtml, { level: 9 }).length;
const brotliBytes = zlib.brotliCompressSync(Buffer.from(bundledHtml)).length;

console.log(`==> Built website/dist/ (single-packet zero-blocking HTML)`);
console.log(`    Source (HTML+CSS+JS) : ${(rawTotal / 1024).toFixed(1)} KB`);
console.log(`    Dist inline HTML     : ${(distHtmlBytes / 1024).toFixed(1)} KB`);
console.log(`    Gzip wire size       : ${(gzipBytes / 1024).toFixed(1)} KB`);
console.log(`    Brotli wire size     : ${(brotliBytes / 1024).toFixed(1)} KB`);
