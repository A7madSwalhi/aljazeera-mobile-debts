import { Button } from '../components/Button.tsx'
import { Field } from '../components/Field.tsx'
import { checkBackupKeep, checkBackupTime } from '../settings-rules.ts'
import { SettingsFormFeedback } from './SettingsFormFeedback.tsx'
import { useSettingsForm, type Settings, type SettingsFormProps } from './use-settings-form.ts'

const toValues = ({ backupTime, backupKeep }: Settings) => ({
  backupTime,
  backupKeep: String(backupKeep),
})
type Values = ReturnType<typeof toValues>

const check = ({ backupTime, backupKeep }: Values) => ({
  backupTime: checkBackupTime(backupTime),
  backupKeep: checkBackupKeep(backupKeep),
})

const toChange = ({ backupTime, backupKeep }: Values) => ({
  backupTime,
  backupKeep: backupKeep.trim(),
})

/** When the daily backup runs and how many are kept. */
export function BackupForm({ autoFocus, onReload, ...page }: SettingsFormProps) {
  const { form, field, busy, ...feedback } = useSettingsForm({ ...page, toValues, check, toChange })

  return (
    <form {...form} className="flex flex-col gap-5">
      <div className="flex flex-wrap items-start gap-5">
        <Field
          label="وقت النسخة اليومية"
          className="flex-[0_1_220px]"
          type="time"
          autoFocus={autoFocus}
          {...field('backupTime')}
        />
        <Field
          label="عدد النسخ المحفوظة"
          className="flex-[0_1_220px]"
          kind="integer"
          {...field('backupKeep')}
        />
      </div>
      <p className="text-sm text-muted">
        هذا عدد النسخ اليومية. تبقى معها آخر نسخة من كل شهر لآخر 12 شهرًا، وكل النسخ اليدوية.
      </p>
      <SettingsFormFeedback {...feedback} onReload={onReload} />
      <Button type="submit" busy={busy} className="self-start">
        حفظ إعدادات النسخ
      </Button>
    </form>
  )
}
