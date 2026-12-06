#!/usr/bin/env node
// Reference results from @material/material-color-utilities 0.4.0 for the cases
// written by gen_cases.mjs.
//
//   node prism/tools/hctcheck/ref.mjs <cases.txt> > ref.out
//
// Numbers are printed as "<9 decimals>|<shortest round-trip>", ARGB values as
// "i:<8 hex digits>", raw doubles as "t:<16 hex digits>". The comparator uses the
// shortest/raw forms, the 9-decimal prefix is for human eyes.
import {readFileSync} from 'node:fs';
import {pathToFileURL} from 'node:url';
import {join} from 'node:path';

const hctDir = process.env.HCT_DIR || '/workspace/hct';
const pkg = join(hctDir, 'node_modules', '@material', 'material-color-utilities');
const imp = (p) => import(pathToFileURL(join(pkg, p)).href);

const {Hct} = await imp('hct/hct.js');
const {Cam16} = await imp('hct/cam16.js');
const {HctSolver} = await imp('hct/hct_solver.js');
const {DislikeAnalyzer} = await imp('dislike/dislike_analyzer.js');

const buf = new ArrayBuffer(8);
const dv = new DataView(buf);
const f9 = (x) => x.toFixed(9) + '|' + String(x);
const i8 = (n) => 'i:' + (n >>> 0).toString(16).padStart(8, '0');
const t16 = (x) => {
  dv.setFloat64(0, x);
  return 't:' + dv.getBigUint64(0).toString(16).padStart(16, '0');
};

// color_utils.js keeps these private; lift them out of the source text.
const colorUtilsSrc =
    readFileSync(join(pkg, 'utils/color_utils.js'), 'utf8');
const evalConst = (name) => {
  const m = colorUtilsSrc.match(new RegExp(`const ${name} = (\\[[\\s\\S]*?\\]);`));
  if (!m) throw new Error(`constant ${name} not found`);
  return Function(`"use strict"; return ${m[1]};`)();
};

const out = [];
const cases = readFileSync(process.argv[2], 'utf8').split('\n');
for (const raw of cases) {
  if (!raw.trim()) continue;
  const p = raw.split('\t').map((s) => s.trim());
  switch (p[0]) {
    case 'F': {
      const argb = Number.parseInt(p[1], 16) >>> 0;
      const hct = Hct.fromInt(argb);
      const cam = Cam16.fromInt(argb);
      out.push([
        'F', i8(argb), f9(hct.hue), f9(hct.chroma), f9(hct.tone), i8(hct.toInt()),
        f9(cam.hue), f9(cam.chroma), f9(cam.j), f9(cam.q), f9(cam.m), f9(cam.s),
        f9(cam.jstar), f9(cam.astar), f9(cam.bstar), i8(cam.toInt()),
      ].join('\t'));
      break;
    }
    case 'G': {
      const h = Number(p[1]), c = Number(p[2]), t = Number(p[3]);
      const hct = Hct.from(h, c, t);
      out.push([
        'G', f9(h), f9(c), f9(t),
        f9(hct.hue), f9(hct.chroma), f9(hct.tone), i8(hct.toInt()),
      ].join('\t'));
      break;
    }
    case 'X': {
      const h = Number(p[1]), c = Number(p[2]), t = Number(p[3]);
      const hct = Hct.from(h, c, t);
      const disliked = DislikeAnalyzer.isDisliked(hct);
      const fixed = DislikeAnalyzer.fixIfDisliked(hct);
      out.push([
        'X', f9(h), f9(c), f9(t),
        disliked ? 'b:1' : 'b:0', i8(fixed.toInt()),
      ].join('\t'));
      break;
    }
    case 'P': {
      const hue = Number(p[1]), chroma = Number(p[2]);
      const tones = p[3].split(',').map(Number);
      // The Kotlin contract is TonalPalette.get(tone) == Hct.from(hue, chroma, tone).toInt().
      const fields = ['P', f9(hue), f9(chroma)];
      for (const tone of tones) fields.push(i8(Hct.from(hue, chroma, tone).toInt()));
      out.push(fields.join('\t'));
      break;
    }
    case 'T': {
      const fields = ['T'];
      for (const row of HctSolver.SCALED_DISCOUNT_FROM_LINRGB) for (const v of row) fields.push(t16(v));
      for (const row of HctSolver.LINRGB_FROM_SCALED_DISCOUNT) for (const v of row) fields.push(t16(v));
      for (const v of HctSolver.Y_FROM_LINRGB) fields.push(t16(v));
      for (const v of HctSolver.CRITICAL_PLANES) fields.push(t16(v));
      for (const row of evalConst('SRGB_TO_XYZ')) for (const v of row) fields.push(t16(v));
      for (const row of evalConst('XYZ_TO_SRGB')) for (const v of row) fields.push(t16(v));
      for (const v of evalConst('WHITE_POINT_D65')) fields.push(t16(v));
      out.push(fields.join('\t'));
      break;
    }
    default:
      throw new Error(`unknown case: ${raw}`);
  }
}
process.stdout.write(out.join('\n') + '\n');
