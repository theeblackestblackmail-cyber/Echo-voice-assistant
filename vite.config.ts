import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import fs from 'fs';
import path from 'path';
import {defineConfig, Plugin} from 'vite';

interface AndroidProjectFile {
  path: string;
  content: string;
  language: string;
}

function collectAndroidFiles(rootDir: string): AndroidProjectFile[] {
  const results: AndroidProjectFile[] = [];
  const topFiles = [
    'build.gradle.kts',
    'settings.gradle.kts',
    'gradle.properties',
    'keystore.properties.example',
    'README.md',
    'LICENSE',
  ];

  const detectLang = (filePath: string): string => {
    if (filePath.endsWith('.kt') || filePath.endsWith('.kts')) return 'kotlin';
    if (filePath.endsWith('.xml')) return 'xml';
    if (filePath.endsWith('.md')) return 'markdown';
    if (filePath.endsWith('.toml') || filePath.endsWith('.properties')) return 'properties';
    return 'text';
  };

  for (const rel of topFiles) {
    const abs = path.join(rootDir, rel);
    if (fs.existsSync(abs) && fs.statSync(abs).isFile()) {
      results.push({
        path: rel,
        content: fs.readFileSync(abs, 'utf8'),
        language: detectLang(rel),
      });
    }
  }

  const walk = (dirRel: string) => {
    const absDir = path.join(rootDir, dirRel);
    if (!fs.existsSync(absDir)) return;
    for (const entry of fs.readdirSync(absDir, {withFileTypes: true})) {
      const childRel = `${dirRel}/${entry.name}`;
      if (entry.isDirectory()) {
        if (entry.name === 'build' || entry.name === '.gradle') continue;
        walk(childRel);
      } else if (entry.isFile()) {
        results.push({
          path: childRel,
          content: fs.readFileSync(path.join(rootDir, childRel), 'utf8'),
          language: detectLang(childRel),
        });
      }
    }
  };

  walk('.github');
  walk('gradle');
  walk('app');
  return results.sort((a, b) => a.path.localeCompare(b.path));
}

function androidProjectVirtualPlugin(rootDir: string): Plugin {
  const virtualModuleId = 'virtual:echo-android-files';
  const resolvedVirtualId = '\0' + virtualModuleId;

  return {
    name: 'echo-android-project-virtual',
    resolveId(id) {
      if (id === virtualModuleId) return resolvedVirtualId;
    },
    load(id) {
      if (id === resolvedVirtualId) {
        const files = collectAndroidFiles(rootDir);
        return `export const ANDROID_PROJECT_FILES = ${JSON.stringify(files)};`;
      }
    },
  };
}

export default defineConfig(() => {
  return {
    plugins: [
      react(),
      tailwindcss(),
      androidProjectVirtualPlugin(import.meta.dirname),
      {
        name: 'copy-unbundled-src-assets',
        apply: 'build',
        closeBundle(error?: Error): void {
          if (error) {
            return;
          }
          const distDir = path.resolve(import.meta.dirname, 'dist');
          const srcAssets = path.resolve(import.meta.dirname, 'src/assets');
          const distAssets = path.resolve(distDir, 'src/assets');
          if (fs.existsSync(distDir) && fs.existsSync(srcAssets)) {
            fs.cpSync(srcAssets, distAssets, {recursive: true, force: true});
          }
        },
      },
    ],
    resolve: {
      alias: {
        '@': path.resolve(import.meta.dirname, '.'),
      },
    },
    server: {
      hmr: process.env.DISABLE_HMR !== 'true',
      watch: process.env.DISABLE_HMR === 'true' ? null : {},
    },
  };
});
