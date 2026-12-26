import { api } from '../api/client.ts'
import { Combobox, type Found } from '../components/Combobox.tsx'
import type { FieldFrameProps } from '../components/FieldFrame.tsx'
import { Phone } from '../components/Phone.tsx'

/** Fits a phone without a scroll bar inside the list. */
const RESULTS = '6'

/** All that the user of an invoice or a payment may see of a customer, even without the customers page. */
export type CustomerChoice = { id: number; fullName: string; phone: string }

type CustomerPickerProps = Omit<FieldFrameProps, 'label'> & {
  label?: string
  value: CustomerChoice | null
  /** Null when the user starts to look for another one. */
  onChange: (customer: CustomerChoice | null) => void
  /** Only those who owe, active or stopped, instead of all the active ones. */
  owing?: boolean
}

/** Finds a customer by a part of the name or the phone, and shows the chosen one. */
export function CustomerPicker({ label = 'الزبون', owing = false, ...rest }: CustomerPickerProps) {
  return (
    <Combobox
      {...rest}
      label={label}
      placeholder="اكتب اسم الزبون أو رقم الهاتف"
      load={owing ? searchOwing : searchActive}
      itemKey={(customer) => customer.id}
      itemText={(customer) => `${customer.fullName}، ${customer.phone}`}
      renderItem={({ fullName, phone }) => (
        <>
          <bdi className="min-w-0 font-semibold wrap-anywhere">{fullName}</bdi>
          <Phone number={phone} />
        </>
      )}
      emptyMessage={owing ? 'لا يوجد زبون مطابق عليه دين.' : 'لا يوجد زبون مطابق.'}
      pickHint="اضغط على الزبون لاختياره."
    />
  )
}

type Search = (q: string, signal: AbortSignal) => Promise<Found<CustomerChoice>>

const searchIn =
  (path: `/api/${string}`): Search =>
  (q, signal) =>
    api.get(`${path}?${new URLSearchParams({ q, size: RESULTS })}`, signal)

const searchActive = searchIn('/api/invoices/customers')
const searchOwing = searchIn('/api/payments/customers')
