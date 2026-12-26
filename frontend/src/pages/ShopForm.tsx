import { Button } from '../components/Button.tsx'
import { Field } from '../components/Field.tsx'
import { normalizePhone } from '../customer-rules.ts'
import {
  checkLateDays,
  checkShopAddress,
  checkShopName,
  checkShopPhone,
} from '../settings-rules.ts'
import { SettingsFormFeedback } from './SettingsFormFeedback.tsx'
import { useSettingsForm, type Settings, type SettingsFormProps } from './use-settings-form.ts'

const toValues = ({ shopName, shopPhone, shopAddress, lateDays }: Settings) => ({
  shopName,
  shopPhone: shopPhone ?? '',
  shopAddress: shopAddress ?? '',
  lateDays: String(lateDays),
})
type Values = ReturnType<typeof toValues>

const check = ({ shopName, shopPhone, shopAddress, lateDays }: Values) => ({
  shopName: checkShopName(shopName),
  shopPhone: checkShopPhone(shopPhone),
  shopAddress: checkShopAddress(shopAddress),
  lateDays: checkLateDays(lateDays),
})

const toChange = ({ shopName, shopPhone, shopAddress, lateDays }: Values) => ({
  shopName: shopName.trim(),
  shopPhone: normalizePhone(shopPhone) || null,
  shopAddress: shopAddress.trim() || null,
  lateDays: lateDays.trim(),
})

/** The shop details and the late days. */
export function ShopForm({ autoFocus, onReload, ...page }: SettingsFormProps) {
  const { form, field, busy, ...feedback } = useSettingsForm({ ...page, toValues, check, toChange })

  return (
    <form {...form} className="flex flex-col gap-5">
      <div className="flex flex-wrap gap-5">
        <Field
          label="اسم المحل"
          className="flex-[1_1_240px]"
          autoFocus={autoFocus}
          {...field('shopName')}
        />
        <Field
          label="هاتف المحل"
          className="flex-[1_1_240px]"
          kind="phone"
          placeholder="0790000000"
          {...field('shopPhone')}
        />
        <Field
          label="العنوان"
          className="flex-[1_1_240px]"
          placeholder="المدينة، الشارع"
          {...field('shopAddress')}
        />
      </div>
      <Field
        label="يظهر الزبون متأخرًا إذا مر عليه دون دفع (يوم)"
        className="[&_input]:max-w-65"
        kind="integer"
        {...field('lateDays')}
      />
      <SettingsFormFeedback {...feedback} onReload={onReload} />
      <Button type="submit" busy={busy} className="self-start">
        حفظ الإعدادات
      </Button>
    </form>
  )
}
