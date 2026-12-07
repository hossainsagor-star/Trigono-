import { useEffect, useMemo, useState } from 'react';
import { Check, Copy, Download, FileCode2, FolderGit2, Search } from 'lucide-react';

interface ProjectFileItem {
  path: string;
  name: string;
  sizeBytes: number;
  category: 'Kotlin' | 'Gradle & Manifest' | 'Resources' | 'Documentation';
}

interface ProjectTreeResponse {
  applicationId: string;
  viewportBorderPx: number;
  signatureLength: number;
  totalFiles: number;
  files: ProjectFileItem[];
}

interface FileContentResponse {
  path: string;
  sizeBytes: number;
  lines: number;
  content: string;
}

type CategoryFilter = 'All' | ProjectFileItem['category'];

const CATEGORIES: CategoryFilter[] = [
  'All',
  'Kotlin',
  'Gradle & Manifest',
  'Resources',
  'Documentation',
];

const QUICK_NAV_DOCS = [
  { label: 'Build Guide', path: 'README.md' },
  { label: 'Firebase Setup', path: 'docs/FIREBASE_SETUP.md' },
  { label: 'RTDB Schema', path: 'docs/RTDB_SCHEMA.md' },
  { label: 'JS Bridge API', path: 'docs/JAVASCRIPT_API.md' },
];

export default function App() {
  const [tree, setTree] = useState<ProjectTreeResponse | null>(null);
  const [treeLoading, setTreeLoading] = useState(true);
  const [treeError, setTreeError] = useState<string | null>(null);

  const [selectedPath, setSelectedPath] = useState<string>('README.md');
  const [fileData, setFileData] = useState<FileContentResponse | null>(null);
  const [fileLoading, setFileLoading] = useState(false);
  const [fileError, setFileError] = useState<string | null>(null);

  const [categoryFilter, setCategoryFilter] = useState<CategoryFilter>('All');
  const [searchQuery, setSearchQuery] = useState('');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let active = true;
    async function loadTree() {
      setTreeLoading(true);
      setTreeError(null);
      try {
        const res = await fetch('/api/project-tree');
        if (!res.ok) throw new Error('Unable to load Android project tree.');
        const data: ProjectTreeResponse = await res.json();
        if (!active) return;
        setTree(data);
        if (data.files.length > 0) {
          const defaultFile =
            data.files.find((f) => f.path === 'README.md')?.path ?? data.files[0].path;
          setSelectedPath(defaultFile);
        }
      } catch (err) {
        if (active) {
          setTreeError(err instanceof Error ? err.message : 'Failed to fetch project files.');
        }
      } finally {
        if (active) setTreeLoading(false);
      }
    }
    loadTree();
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!selectedPath) return;
    let active = true;
    async function loadFile() {
      setFileLoading(true);
      setFileError(null);
      try {
        const res = await fetch(`/api/file-content?path=${encodeURIComponent(selectedPath)}`);
        if (!res.ok) throw new Error('Unable to load selected source file.');
        const data: FileContentResponse = await res.json();
        if (active) setFileData(data);
      } catch (err) {
        if (active) {
          setFileError(err instanceof Error ? err.message : 'Failed to load file.');
        }
      } finally {
        if (active) setFileLoading(false);
      }
    }
    loadFile();
    return () => {
      active = false;
    };
  }, [selectedPath]);

  const filteredFiles = useMemo(() => {
    if (!tree) return [];
    const q = searchQuery.trim().toLowerCase();
    return tree.files.filter((file) => {
      if (categoryFilter !== 'All' && file.category !== categoryFilter) return false;
      if (!q) return true;
      return file.path.toLowerCase().includes(q) || file.name.toLowerCase().includes(q);
    });
  }, [tree, categoryFilter, searchQuery]);

  async function handleCopy() {
    if (!fileData?.content) return;
    try {
      await navigator.clipboard.writeText(fileData.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  }

  function handleDownloadArchive() {
    window.location.href = '/api/download-project';
  }

  const codeLines = useMemo(() => {
    return fileData ? fileData.content.split('\n') : [];
  }, [fileData]);

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col">
      {/* Top Bar Contract: 3 zones */}
      <header className="h-16 px-6 border-b border-slate-800 bg-slate-950 flex items-center justify-between gap-8 shrink-0">
        <a
          href="/"
          className="text-lg font-semibold tracking-tight text-white whitespace-nowrap shrink-0"
        >
          Trigono
        </a>

        <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-slate-400">
          {QUICK_NAV_DOCS.map((item) => (
            <button
              key={item.path}
              type="button"
              onClick={() => {
                setCategoryFilter('All');
                setSelectedPath(item.path);
              }}
              className={`transition-colors whitespace-nowrap shrink-0 hover:text-white ${
                selectedPath === item.path ? 'text-white underline underline-offset-8' : ''
              }`}
            >
              {item.label}
            </button>
          ))}
        </nav>

        <div className="shrink-0">
          <button
            type="button"
            onClick={handleDownloadArchive}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-500 text-white text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Download className="w-4 h-4" />
            <span>Download Android Project</span>
          </button>
        </div>
      </header>

      {/* Main Workspace */}
      <div className="flex-1 flex flex-col lg:flex-row min-h-0">
        {/* Sidebar Explorer */}
        <aside className="w-full lg:w-80 border-b lg:border-b-0 lg:border-r border-slate-800 bg-slate-900/50 flex flex-col shrink-0">
          <div className="p-4 border-b border-slate-800 space-y-3">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span className="font-medium text-slate-200">Native Android Studio Project</span>
              <span className="font-mono tabular-nums">
                {tree ? `${tree.totalFiles} files` : '...'}
              </span>
            </div>

            <div className="relative">
              <Search className="w-4 h-4 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Filter Kotlin, Gradle, docs..."
                aria-label="Filter project files"
                className="w-full pl-9 pr-3 py-2 text-xs bg-slate-950 border border-slate-800 rounded-lg text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-blue-500"
              />
            </div>

            <div className="flex flex-wrap gap-1">
              {CATEGORIES.map((cat) => (
                <button
                  key={cat}
                  type="button"
                  onClick={() => setCategoryFilter(cat)}
                  className={`px-2.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                    categoryFilter === cat
                      ? 'bg-slate-800 text-white'
                      : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/50'
                  }`}
                >
                  {cat}
                </button>
              ))}
            </div>
          </div>

          <div className="flex-1 overflow-y-auto max-h-72 lg:max-h-none divide-y divide-slate-800/60">
            {treeLoading && (
              <div className="p-4 space-y-2">
                <div className="h-8 rounded bg-slate-800/50 animate-pulse" />
                <div className="h-8 rounded bg-slate-800/50 animate-pulse" />
                <div className="h-8 rounded bg-slate-800/50 animate-pulse" />
              </div>
            )}

            {treeError && (
              <div className="p-4 text-xs text-red-400">{treeError}</div>
            )}

            {!treeLoading && !treeError && filteredFiles.length === 0 && (
              <div className="p-6 text-xs text-slate-500 text-center">
                No project files match your filter.
              </div>
            )}

            {!treeLoading &&
              !treeError &&
              filteredFiles.map((file) => {
                const isSelected = file.path === selectedPath;
                return (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => setSelectedPath(file.path)}
                    className={`w-full text-left px-4 py-2.5 flex items-center justify-between gap-3 transition-colors cursor-pointer ${
                      isSelected
                        ? 'bg-slate-800/90 text-white'
                        : 'text-slate-300 hover:bg-slate-900'
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="text-xs font-medium truncate">{file.name}</div>
                      <div className="text-[11px] text-slate-500 truncate">{file.path}</div>
                    </div>
                    <span className="text-[11px] font-mono tabular-nums text-slate-500 shrink-0">
                      {(file.sizeBytes / 1024).toFixed(1)} KB
                    </span>
                  </button>
                );
              })}
          </div>
        </aside>

        {/* Main Content Pane */}
        <main className="flex-1 flex flex-col min-w-0 bg-slate-950">
          {/* Specification Summary Strip */}
          <section className="px-6 py-4 border-b border-slate-800 bg-slate-900/30 grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className="p-3 rounded-lg border border-slate-800 bg-slate-900/60">
              <div className="text-xs text-slate-400">Application ID</div>
              <div className="mt-1 text-sm font-mono font-medium text-white">
                {tree?.applicationId ?? 'com.trigono.app'}
              </div>
            </div>
            <div className="p-3 rounded-lg border border-slate-800 bg-slate-900/60">
              <div className="text-xs text-slate-400">Firebase Service</div>
              <div className="mt-1 text-sm font-medium text-white">
                Realtime Database Only (/trigono/os/)
              </div>
            </div>
            <div className="p-3 rounded-lg border border-slate-800 bg-slate-900/60">
              <div className="text-xs text-slate-400">Native Viewport Border</div>
              <div className="mt-1 text-sm font-mono tabular-nums font-medium text-white">
                {tree?.viewportBorderPx ?? 24} px symmetrical (#000000)
              </div>
            </div>
            <div className="p-3 rounded-lg border border-slate-800 bg-slate-900/60">
              <div className="text-xs text-slate-400">APK Build Workflow</div>
              <div className="mt-1 text-sm font-mono font-medium text-white">
                gradle assembleDebug (CI Ready)
              </div>
            </div>
          </section>

          {/* File Header */}
          <div className="px-6 py-3 border-b border-slate-800 flex items-center justify-between gap-4 bg-slate-900/20">
            <div className="flex items-center gap-3 min-w-0">
              <FileCode2 className="w-4 h-4 text-slate-400 shrink-0" />
              <span className="text-sm font-mono text-slate-100 truncate">
                {selectedPath}
              </span>
              {fileData && (
                <span className="text-xs text-slate-500 font-mono tabular-nums whitespace-nowrap shrink-0">
                  {fileData.lines} lines · {fileData.sizeBytes} bytes
                </span>
              )}
            </div>

            <div className="flex items-center gap-2 shrink-0">
              <button
                type="button"
                onClick={handleCopy}
                disabled={!fileData}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-700 bg-slate-900 hover:bg-slate-800 text-xs font-medium text-slate-200 disabled:opacity-40 transition-colors cursor-pointer whitespace-nowrap"
              >
                {copied ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copied ? 'Copied' : 'Copy'}</span>
              </button>
            </div>
          </div>

          {/* Code / Documentation Viewer */}
          <div className="flex-1 overflow-auto p-6">
            {fileLoading && (
              <div className="space-y-2">
                <div className="h-4 w-3/4 rounded bg-slate-800/50 animate-pulse" />
                <div className="h-4 w-1/2 rounded bg-slate-800/50 animate-pulse" />
                <div className="h-4 w-2/3 rounded bg-slate-800/50 animate-pulse" />
              </div>
            )}

            {fileError && (
              <div className="p-4 rounded-lg border border-red-900/50 bg-red-950/30 text-sm text-red-300">
                {fileError}
              </div>
            )}

            {!fileLoading && !fileError && fileData && (
              <div className="rounded-lg border border-slate-800 bg-slate-900/40 overflow-x-auto">
                <table className="w-full border-collapse text-xs font-mono leading-6">
                  <tbody>
                    {codeLines.map((line, index) => (
                      <tr key={index} className="hover:bg-slate-800/30">
                        <td className="select-none text-right pr-4 pl-4 text-slate-600 tabular-nums w-12 align-top border-r border-slate-800/70">
                          {index + 1}
                        </td>
                        <td className="pl-4 pr-6 text-slate-200 whitespace-pre">
                          {line.length > 0 ? line : ' '}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {!fileLoading && !fileError && !fileData && (
              <div className="py-16 text-center text-sm text-slate-500 flex flex-col items-center gap-3">
                <FolderGit2 className="w-8 h-8 text-slate-600" />
                <p>Select any Android source, Gradle, or documentation file from the explorer.</p>
              </div>
            )}
          </div>
        </main>
      </div>
    </div>
  );
}
