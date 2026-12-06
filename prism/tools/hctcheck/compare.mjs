#!/usr/bin/env node
// Compares the Kotlin port against the JS reference line by line.
//
//   node prism/tools/hctcheck/compare.mjs <ref.out> <kot.out>
//
// Rules: ARGB ("i:"), raw-bit ("t:") and boolean ("b:") fields must match exactly;
// float fields must be bit-equal or agree to 1e-9 relative. Exit code 1 on any
// mismatch.
import {readFileSync} from 'node:fs';

const REL_TOL = 1e-9;
const WHAT = {
  F: 'fromInt -> h/c/t, toInt, CAM16 h/C/J/Q/M/s/J*/a*/b*, viewed()',
  G: 'from(h,c,t) -> h/c/t, toInt',
  X: 'isDisliked + fixIfDisliked().toInt()',
  P: 'TonalPalette.get(tone)',
  T: 'numeric tables (raw bits)',
};

const ref = readFileSync(process.argv[2], 'utf8').split('\n').filter((l) => l.trim());
const kot = readFileSync(process.argv[3], 'utf8').split('\n').filter((l) => l.trim());

const stats = new Map();
function bucket(tag) {
  if (!stats.has(tag)) {
    stats.set(tag, {
      lines: 0, floatFields: 0, intFields: 0, bitFields: 0, boolFields: 0,
      exact: 0, withinTol: 0, mismatches: [],
    });
  }
  return stats.get(tag);
}

let totalMismatch = 0;
let maxRel = 0;
let maxRelWhere = '';

if (ref.length !== kot.length) {
  console.error(`line count differs: ref ${ref.length}, kot ${kot.length}`);
  process.exit(1);
}

for (let i = 0; i < ref.length; i++) {
  const a = ref[i].split('\t');
  const b = kot[i].split('\t');
  const s = bucket(a[0]);
  s.lines++;
  if (a.length !== b.length || a[0] !== b[0]) {
    s.mismatches.push(`line ${i + 1}: shape ${a.length}/${b.length}, tags ${a[0]}/${b[0]}`);
    totalMismatch++;
    continue;
  }
  for (let f = 1; f < a.length; f++) {
    const x = a[f];
    const y = b[f];
    if (x !== y && (x.startsWith('i:') || x.startsWith('t:') || x.startsWith('b:'))) {
      if (x.startsWith('i:')) s.intFields++;
      else if (x.startsWith('t:')) s.bitFields++;
      else s.boolFields++;
      s.mismatches.push(`line ${i + 1} field ${f}: ${x} != ${y}`);
      totalMismatch++;
      continue;
    }
    if (x.startsWith('i:')) s.intFields++;
    else if (x.startsWith('t:')) s.bitFields++;
    else if (x.startsWith('b:')) s.boolFields++;
    if (x === y) {
      s.exact++;
      continue;
    }
    // float field: "<9 decimals>|<shortest round-trip>"
    s.floatFields++;
    const nx = Number(x.slice(x.lastIndexOf('|') + 1));
    const ny = Number(y.slice(y.lastIndexOf('|') + 1));
    if (nx === ny) {
      s.exact++;
      continue;
    }
    const denom = Math.max(Math.abs(nx), Math.abs(ny), Number.MIN_VALUE);
    const rel = Math.abs(nx - ny) / denom;
    const abs = Math.abs(nx - ny);
    if (rel > maxRel) {
      maxRel = rel;
      maxRelWhere = `line ${i + 1} field ${f}: ref ${nx} vs kot ${ny}`;
    }
    if (rel <= REL_TOL || abs <= REL_TOL) {
      s.withinTol++;
    } else {
      s.mismatches.push(`line ${i + 1} field ${f}: ${nx} != ${ny} (rel ${rel.toExponential(3)})`);
      totalMismatch++;
    }
  }
}

console.log('Kotlin HCT port vs @material/material-color-utilities 0.4.0');
console.log(`float tolerance: ${REL_TOL} relative; ARGB/bit fields: exact`);
console.log(`lines compared: ${ref.length}`);
let intTotal = 0;
let bitTotal = 0;
let floatTotal = 0;
for (const [tag, s] of stats) {
  intTotal += s.intFields;
  bitTotal += s.bitFields;
  floatTotal += s.floatFields;
  console.log(
      `\n[${tag}] ${WHAT[tag] || '?'}\n` +
      `  lines ${s.lines} | floats ${s.floatFields} (exact ${s.exact > 0 ? 'see below' : 0}) ` +
      `| ARGB ${s.intFields} | bits ${s.bitFields} | bool ${s.boolFields}\n` +
      `  exact values ${s.exact}, within tolerance ${s.withinTol}, mismatches ${s.mismatches.length}`);
  for (const m of s.mismatches.slice(0, 10)) console.log(`    ! ${m}`);
  if (s.mismatches.length > 10) console.log(`    ... ${s.mismatches.length - 10} more`);
}

console.log(`\ntotals: ${floatTotal} float fields, ${intTotal} ARGB fields, ${bitTotal} bit fields`);
console.log(`max relative difference among non-bit-identical floats: ${maxRel.toExponential(3)}`);
if (maxRel > 0) console.log(`  at ${maxRelWhere}`);
console.log(totalMismatch === 0 ?
    '\nRESULT: PASS - 0 mismatches' :
    `\nRESULT: FAIL - ${totalMismatch} mismatches`);
process.exit(totalMismatch === 0 ? 0 : 1);
