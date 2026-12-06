#!/usr/bin/env node
// Writes the HCT case list shared by the JS reference (ref.mjs) and the Kotlin
// port (HctCheck.kt). Every line is tab separated:
//
//   F <argb>                     Hct.fromInt(argb)
//   G <hue> <chroma> <tone>     Hct.from(hue, chroma, tone)
//   X <hue> <chroma> <tone>     DislikeAnalyzer over Hct.from(hue, chroma, tone)
//   P <hue> <chroma> <t0,t1,..> TonalPalette.of(hue, chroma).get(tone)
//   T                           the numeric tables, dumped as raw bits
//
//   node prism/tools/hctcheck/gen_cases.mjs [--out <path>]
import {mkdirSync, writeFileSync} from 'node:fs';
import {dirname, join, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const outDir = process.env.HCTCHECK_OUT || '/tmp/hctcheck';
const outIdx = process.argv.indexOf('--out');
const outPath = outIdx > 0 ?
    resolve(process.argv[outIdx + 1]) :
    join(outDir, 'cases.txt');
mkdirSync(dirname(outPath), {recursive: true});

const lines = [];

// 1. Every 15 degrees, five chromas, nine tones.
const HUES = [];
for (let h = 0; h < 360; h += 15) HUES.push(h);
const CHROMAS = [8, 24, 48, 72, 100];
const TONES = [0, 10, 25, 40, 50, 60, 75, 90, 100];

for (const h of HUES) {
  for (const c of CHROMAS) {
    for (const t of TONES) {
      lines.push(`G\t${h}\t${c}\t${t}`);
      lines.push(`X\t${h}\t${c}\t${t}`);
    }
  }
}

// 2. Grays: chroma 0.
for (let h = 0; h < 360; h += 45) {
  for (const t of TONES) {
    lines.push(`G\t${h}\t0\t${t}`);
    lines.push(`X\t${h}\t0\t${t}`);
  }
}

// 3. The bundled box seeds (PrismPalettes.kt) plus saturated and neutral colors.
const SEEDS = [0xFF007AFF, 0xFFCB30E0, 0xFFFF2D55, 0xFF34C759];
const SATURATED = [
  0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFF7F7F7F, 0xFF000000, 0xFFFFFFFF,
  0xFFFFFF00, 0xFF00FFFF, 0xFFFF00FF, 0xFF010101, 0xFFFEFEFE, 0xFF800000,
  0xFF008000, 0xFF000080, 0xFF808080, 0xFF123456, 0xFFAABBCC, 0xFFFEDCBA,
  0x8000FF00, // half transparent: alpha must be ignored
];
const fromInts = [...SEEDS, ...SATURATED];

// Deterministic pseudo-random colors, so the run is reproducible.
let seed = 0x2545F491;
const nextRand = () => {
  seed ^= seed << 13;
  seed >>>= 0;
  seed ^= seed >>> 17;
  seed ^= seed << 5;
  seed >>>= 0;
  return seed;
};
for (let i = 0; i < 300; i++) {
  fromInts.push((0xFF000000 | (nextRand() & 0xFFFFFF)) >>> 0);
}
for (const argb of fromInts) lines.push(`F\t0x${argb.toString(16).toUpperCase()}`);

// 4. Edge cases: hue wrapping, chroma/tone thresholds around solveToInt's guards.
const EDGE = [
  [-30, 24, 50], [390, 24, 50], [720.5, 24, 50], [359.9999, 48, 50],
  [0, 0.00005, 50], [0, 0.0001, 50], [0, 0.0002, 50], [0, 0, 50],
  [0, 24, 0.00005], [0, 24, 0.0001], [0, 24, 99.9999], [0, 24, 99.99995],
  [0, 24, 100], [0, 24, 0], [0, 24, -5], [0, 24, 150],
  [123.456, 33.3, 45.6], [271.8, 88.8, 61.2], [17.25, 120, 50],
  [90, 16.0, 64.9999], [90.4, 16.4, 64.4], [111.4, 16.4, 64.4],
  [111.6, 16.6, 64.6], [90, 16.6, 64.4], [89.4, 16.6, 64.4], [100, 17, 64],
  [100, 16, 65],
];
for (const [h, c, t] of EDGE) {
  lines.push(`G\t${h}\t${c}\t${t}`);
  lines.push(`X\t${h}\t${c}\t${t}`);
}

// 5. TonalPalette: a few hue/chroma pairs at every 5th tone.
const PALETTES = [
  [255.0, 47.0], [290.0, 70.0], [350.0, 78.0], [140.0, 62.0],
  [0.0, 0.0], [210.5, 24.0], [95.0, 30.0],
];
const PALETTE_TONES = [];
for (let t = 0; t <= 100; t += 5) PALETTE_TONES.push(t);
for (const [h, c] of PALETTES) {
  lines.push(`P\t${h}\t${c}\t${PALETTE_TONES.join(',')}`);
}

// 6. Table dump.
lines.push('T');

const count = (tag) => lines.filter((l) => l.startsWith(tag)).length;
writeFileSync(outPath, lines.join('\n') + '\n');
console.log(
    `wrote ${outPath}: ${lines.length} cases ` +
    `(${count('F')} fromInt, ${count('G')} from, ${count('X')} dislike, ` +
    `${count('P')} palette x ${PALETTE_TONES.length} tones, 1 table dump)`);
