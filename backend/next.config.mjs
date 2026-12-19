/** @type {import('next').NextConfig} */
export default {
  output: "standalone",
  // node:sqlite is a Node builtin; keep it out of the bundler.
  serverExternalPackages: [],
  poweredByHeader: false,
  outputFileTracingRoot: import.meta.dirname,
};
