// ESM resolve hook for the reference library: some of its files import siblings
// without the `.js` extension (`from '../dynamiccolor/dynamic_scheme'`), which
// Node's ESM resolver rejects. Retry those specifiers with `.js` appended.
export async function resolve(specifier, context, nextResolve) {
  try {
    return await nextResolve(specifier, context);
  } catch (error) {
    if (error.code === 'ERR_MODULE_NOT_FOUND' && !specifier.endsWith('.js')) {
      return await nextResolve(`${specifier}.js`, context);
    }
    throw error;
  }
}