/// <reference types="vite/client" />

declare module 'virtual:echo-android-files' {
  export interface AndroidProjectFile {
    path: string;
    content: string;
    language: string;
  }
  export const ANDROID_PROJECT_FILES: AndroidProjectFile[];
}
