import { DOCUMENT } from '@angular/common';
import { InjectionToken, inject } from '@angular/core';

/** Hands a file to the browser as a download. A token so tests can catch the file instead. */
export type FileSaver = (blob: Blob, fileName: string) => void;

export const FILE_SAVER = new InjectionToken<FileSaver>('FILE_SAVER', {
  providedIn: 'root',
  factory: () => {
    const doc = inject(DOCUMENT);
    return (blob: Blob, fileName: string) => {
      const url = URL.createObjectURL(blob);
      const link = doc.createElement('a');
      link.href = url;
      link.download = fileName;
      link.style.display = 'none';
      doc.body.appendChild(link);
      link.click();
      link.remove();
      // Give the browser a moment to start the download before the address is freed.
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    };
  },
});

/**
 * The file name from a `Content-Disposition: attachment; filename="..."` header, kept to letters,
 * digits, dots, dashes and underscores; the fallback when the header is missing or has no usable name.
 */
export function attachmentFileName(contentDisposition: string | null, fallback: string): string {
  const match = /filename\s*=\s*"([^"]*)"|filename\s*=\s*([^;\s]+)/i.exec(contentDisposition ?? '');
  const raw = (match?.[1] ?? match?.[2] ?? '').trim();
  const safe = raw.replace(/[^A-Za-z0-9._-]/g, '_').replace(/^\.+/, '');
  return safe ? safe : fallback;
}
