import express from 'express';
import fs from 'node:fs/promises';
import path from 'node:path';
import JSZip from 'jszip';

interface ProjectFileItem {
  path: string;
  name: string;
  sizeBytes: number;
  category: 'Kotlin' | 'Gradle & Manifest' | 'Resources' | 'Documentation';
}

const PORT = 3000;
const ANDROID_ROOT = path.resolve(process.cwd(), 'android');

function classifyFile(relPath: string): ProjectFileItem['category'] {
  if (relPath.endsWith('.kt')) return 'Kotlin';
  if (relPath.endsWith('.md') || relPath === 'database.rules.json') return 'Documentation';
  if (relPath.includes('/res/')) return 'Resources';
  return 'Gradle & Manifest';
}

async function collectFiles(dir: string, baseDir: string): Promise<ProjectFileItem[]> {
  const entries = await fs.readdir(dir, { withFileTypes: true });
  const results: ProjectFileItem[] = [];

  for (const entry of entries) {
    if (entry.name.startsWith('.gradle') || entry.name === 'build') continue;
    const fullPath = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...(await collectFiles(fullPath, baseDir)));
    } else if (entry.isFile()) {
      const stat = await fs.stat(fullPath);
      const relPath = path.relative(baseDir, fullPath).split(path.sep).join('/');
      results.push({
        path: relPath,
        name: entry.name,
        sizeBytes: stat.size,
        category: classifyFile(relPath),
      });
    }
  }

  return results.sort((a, b) => a.path.localeCompare(b.path));
}

function resolveSafeAndroidFile(requestedPath: string): string | null {
  if (!requestedPath || requestedPath.includes('\0')) return null;
  const cleaned = requestedPath.replace(/^\/+/, '');
  const resolved = path.resolve(ANDROID_ROOT, cleaned);
  if (!resolved.startsWith(ANDROID_ROOT + path.sep)) {
    return null;
  }
  return resolved;
}

async function startServer() {
  const app = express();

  app.get('/api/project-tree', async (_req, res) => {
    try {
      const files = await collectFiles(ANDROID_ROOT, ANDROID_ROOT);
      res.json({
        applicationId: 'com.trigono.app',
        viewportBorderPx: 24,
        signatureLength: 16,
        totalFiles: files.length,
        files,
      });
    } catch (err) {
      res.status(500).json({ error: 'Unable to enumerate Android project files' });
    }
  });

  app.get('/api/file-content', async (req, res) => {
    const rawPath = typeof req.query.path === 'string' ? req.query.path : '';
    const safePath = resolveSafeAndroidFile(rawPath);
    if (!safePath) {
      res.status(400).json({ error: 'Invalid file path' });
      return;
    }

    try {
      const stat = await fs.stat(safePath);
      if (!stat.isFile()) {
        res.status(404).json({ error: 'File not found' });
        return;
      }
      const content = await fs.readFile(safePath, 'utf-8');
      res.json({
        path: path.relative(ANDROID_ROOT, safePath).split(path.sep).join('/'),
        sizeBytes: stat.size,
        lines: content.split('\n').length,
        content,
      });
    } catch {
      res.status(404).json({ error: 'File not found' });
    }
  });

  app.get('/api/download-project', async (_req, res) => {
    try {
      const files = await collectFiles(ANDROID_ROOT, ANDROID_ROOT);
      const zip = new JSZip();
      const rootFolder = zip.folder('trigono-android');

      if (!rootFolder) {
        res.status(500).json({ error: 'Failed to initialize ZIP archive' });
        return;
      }

      for (const item of files) {
        const safePath = resolveSafeAndroidFile(item.path);
        if (!safePath) continue;
        const buffer = await fs.readFile(safePath);
        rootFolder.file(item.path, buffer);
      }

      const archiveBuffer = await zip.generateAsync({
        type: 'nodebuffer',
        compression: 'DEFLATE',
        compressionOptions: { level: 6 },
      });

      res.setHeader('Content-Type', 'application/zip');
      res.setHeader(
        'Content-Disposition',
        'attachment; filename="trigono-android-studio-project.zip"'
      );
      res.setHeader('Content-Length', String(archiveBuffer.length));
      res.send(archiveBuffer);
    } catch {
      res.status(500).json({ error: 'Failed to generate Android Studio project archive' });
    }
  });

  const isProd = process.env.NODE_ENV === 'production';

  if (!isProd) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Trigono Android workspace server running on http://0.0.0.0:${PORT}`);
  });
}

startServer();
