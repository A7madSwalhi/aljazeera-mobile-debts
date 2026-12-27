import { formatMoment } from './shop-date.ts'

/**
 * DRIVE_ENDED: an ADMIN has to connect again. DRIVE_LATE: two days without an upload. While Google
 * Drive is connected these take the place of NOT_COPIED.
 */
export type DriveProblem = 'DRIVE_ENDED' | 'DRIVE_FULL' | 'DRIVE_LATE'

export type BackupStatus = {
  /** Null without any good copy. */
  lastSuccessAt: string | null
  /**
   * LAST_FAILED: the last attempt, or its file is damaged. TOO_OLD: two days without a good one.
   * NOT_COPIED: two days without a copy on the USB disk or folder outside the computer.
   */
  problem: 'LAST_FAILED' | 'TOO_OLD' | 'NOT_COPIED' | DriveProblem | null
  /** With LAST_FAILED, in Arabic. */
  reason: string | null
}

export type Backup = {
  id: number
  createdAt: string
  kind: 'AUTO' | 'MANUAL'
  /** DAMAGED was good, and its file is now missing or cut short. */
  status: 'RUNNING' | 'DONE' | 'FAILED' | 'DAMAGED'
  sizeBytes: number | null
  /** Why it failed, in Arabic. */
  error: string | null
}

/** The answer of GET and POST /api/backups. */
export type BackupList = { status: BackupStatus; backups: Backup[] }

export const backupKinds = { AUTO: 'تلقائية', MANUAL: 'يدوية' }

export const backupStates = {
  RUNNING: { name: 'تعمل الآن', tone: 'text-muted' },
  DONE: { name: 'ناجحة', tone: 'text-ok' },
  FAILED: { name: 'فشلت', tone: 'text-danger' },
  DAMAGED: { name: 'تالفة', tone: 'text-danger' },
}

/** What an ADMIN has to know about the backups, or an empty text when all is well. */
export function describeProblem({ problem, reason, lastSuccessAt }: BackupStatus): string {
  const last = lastSuccessAt
    ? `آخر نسخة ناجحة: ${formatMoment(lastSuccessAt)}.`
    : 'لا توجد أي نسخة ناجحة.'
  switch (problem) {
    case 'LAST_FAILED':
      return `فشلت آخر نسخة احتياطية: ${reason}. ${last}`
    case 'TOO_OLD':
      return lastSuccessAt
        ? `مر يومان أو أكثر دون نسخة احتياطية ناجحة. ${last}`
        : 'لا توجد نسخة احتياطية ناجحة بعد.'
    case 'NOT_COPIED':
      return 'مر يومان أو أكثر دون نسخ البيانات خارج جهاز المحل. تأكد أن الفلاشة موصولة به.'
    case 'DRIVE_ENDED':
      return 'انتهى الربط مع Google Drive، والنسخ لا تُرفع إليه. اربطه من جديد من الإعدادات.'
    case 'DRIVE_FULL':
      return 'مساحة حساب Google ممتلئة، والنسخ لا تُرفع إليه. فرّغ مساحة منه.'
    case 'DRIVE_LATE':
      return 'مر يومان أو أكثر دون رفع نسخة إلى Google Drive. تأكد من الإنترنت على جهاز المحل.'
    default:
      return ''
  }
}
