/// <reference types="vite/client" />

interface Window {
  showDirectoryPicker?: (options?: { mode?: "read" | "readwrite" }) => Promise<FileSystemDirectoryHandle>;
  __phosphor?: Record<string, unknown>;
}

interface HTMLInputElement {
  webkitdirectory: boolean;
}

interface FileSystemDirectoryHandle {
  kind: "directory";
  name: string;
  values(): AsyncIterable<FileSystemHandle>;
  requestPermission?: (options?: { mode?: "read" }) => Promise<PermissionState>;
  queryPermission?: (options?: { mode?: "read" }) => Promise<PermissionState>;
}
