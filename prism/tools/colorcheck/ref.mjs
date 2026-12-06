#!/usr/bin/env node
// Reference results from @material/material-color-utilities 0.4.0 for the same
// seeds, variants and roles ColorCheck.kt prints.
//
//   node prism/tools/colorcheck/ref.mjs > ref.out
//
// The scheme classes run on specVersion '2021' (SchemeContent and
// SchemeMonochrome fall back to it, SchemeTonalSpot defaults to it), which is what
// the Kotlin port implements. The roles are read through an instance of
// MaterialDynamicColors, not through its deprecated statics: the instance methods
// dispatch on the scheme's spec version, the statics are pinned to 2025.
import {register, registerHooks} from 'node:module';
import {pathToFileURL} from 'node:url';
import {join} from 'node:path';

// The reference library has extensionless sibling imports, which Node's ESM
// resolver rejects. Both hook APIs below retry such a specifier with `.js`
// appended; registerHooks is synchronous and preferred, register plus loader.mjs
// is the fallback for older Node.
if (typeof registerHooks === 'function') {
  registerHooks({
    resolve(specifier, context, nextResolve) {
      try {
        return nextResolve(specifier, context);
      } catch (error) {
        if (error.code === 'ERR_MODULE_NOT_FOUND' && !specifier.endsWith('.js')) {
          return nextResolve(`${specifier}.js`, context);
        }
        throw error;
      }
    },
  });
} else {
  register('./loader.mjs', import.meta.url);
}

const hctDir = process.env.HCT_DIR || '/workspace/hct';
const pkg = join(hctDir, 'node_modules', '@material', 'material-color-utilities');
const imp = (p) => import(pathToFileURL(join(pkg, p)).href);

const {Hct} = await imp('hct/hct.js');
const {TonalPalette} = await imp('palettes/tonal_palette.js');
const {SchemeContent} = await imp('scheme/scheme_content.js');
const {SchemeTonalSpot} = await imp('scheme/scheme_tonal_spot.js');
const {SchemeMonochrome} = await imp('scheme/scheme_monochrome.js');
const {MaterialDynamicColors} = await imp('dynamiccolor/material_dynamic_colors.js');

const ROLES = [
  'primary', 'onPrimary', 'primaryContainer', 'onPrimaryContainer',
  'primaryFixed', 'primaryFixedDim', 'onPrimaryFixed', 'onPrimaryFixedVariant',
  'secondary', 'onSecondary', 'secondaryContainer', 'onSecondaryContainer',
  'secondaryFixed', 'secondaryFixedDim', 'onSecondaryFixed',
  'onSecondaryFixedVariant',
  'tertiary', 'onTertiary', 'tertiaryContainer', 'onTertiaryContainer',
  'tertiaryFixed', 'tertiaryFixedDim', 'onTertiaryFixed',
  'onTertiaryFixedVariant',
  'error', 'onError', 'errorContainer', 'onErrorContainer',
  'outline', 'outlineVariant', 'onSurface', 'onSurfaceVariant',
  'inverseSurface', 'inverseOnSurface', 'inversePrimary',
  'shadow', 'scrim', 'surface', 'surfaceBright', 'surfaceDim',
  'surfaceContainerLowest', 'surfaceContainerLow', 'surfaceContainer',
  'surfaceContainerHigh', 'surfaceContainerHighest',
];

const SEEDS = [0xFF007AFF, 0xFFCB30E0, 0xFFFF5722, 0xFF4CAF50];
const VARIANTS = ['content', 'tonalSpot', 'monochrome'];
const PALETTES = ['primary', 'secondary', 'tertiary', 'neutral', 'neutralVariant'];
const YELLOW_CASES = [['yellow', 110.0], ['nonYellow', 80.0]];

const hex = (argb) =>
  '0x' + (argb >>> 0).toString(16).toUpperCase().padStart(8, '0');

const colors = new MaterialDynamicColors();

function schemeOf(variant, seed, isDark) {
  const contrastLevel = 0.0;
  switch (variant) {
    case 'content':
      return new SchemeContent(seed, isDark, contrastLevel);
    case 'tonalSpot':
      return new SchemeTonalSpot(seed, isDark, contrastLevel);
    case 'monochrome':
      return new SchemeMonochrome(seed, isDark, contrastLevel);
    default:
      throw new Error(`unknown variant ${variant}`);
  }
}

function paletteOf(scheme, name) {
  switch (name) {
    case 'primary':
      return scheme.primaryPalette;
    case 'secondary':
      return scheme.secondaryPalette;
    case 'tertiary':
      return scheme.tertiaryPalette;
    case 'neutral':
      return scheme.neutralPalette;
    case 'neutralVariant':
      return scheme.neutralVariantPalette;
    default:
      throw new Error(`unknown palette ${name}`);
  }
}

const out = [];
for (const seedArgb of SEEDS) {
  const seed = Hct.fromInt(seedArgb);
  for (const variant of VARIANTS) {
    for (const isDark of [false, true]) {
      const scheme = schemeOf(variant, seed, isDark);
      const mode = isDark ? 'dark' : 'light';
      for (const role of ROLES) {
        out.push(
            `${hex(seedArgb)} ${variant} ${mode} ${role} ` +
            `${hex(colors[role]().getArgb(scheme))}`);
      }
    }
  }
}

for (const seedArgb of SEEDS) {
  const seed = Hct.fromInt(seedArgb);
  for (const variant of VARIANTS) {
    const scheme = schemeOf(variant, seed, false);
    for (const name of PALETTES) {
      const source = paletteOf(scheme, name);
      const keyColor =
          TonalPalette.fromHueAndChroma(source.hue, source.chroma).keyColor;
      out.push(`KEY ${hex(seedArgb)} ${variant} ${name} ${hex(keyColor.toInt())}`);
    }
  }
}

for (const [label, hue] of YELLOW_CASES) {
  const palette = TonalPalette.fromHueAndChroma(hue, 40.0);
  out.push(`T99 ${label} ${hex(palette.tone(99))} ${hex(palette.tone(98))} ` +
      `${hex(palette.tone(100))}`);
}

process.stdout.write(out.join('\n') + '\n');