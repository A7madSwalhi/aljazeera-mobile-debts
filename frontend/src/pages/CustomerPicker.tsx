import { api } from '../api/client.ts'
import { Combobox, type Found } from '../components/Combobox.tsx'
import type { FieldFrameProps } from '../components/FieldFrame.tsx'
import { Phone } from '../components/Phone.tsx'

/** Fits a phone without a scroll bar inside the list. */
const RESULTS = '6'

/** All that the user of an invoice may see of a customer, even without the customers page. */
export type CustomerChoice = { id: number; fullName: string; phone: string }

type CustomerPickerProps = Omit<FieldFrameProps, 'label'> & {
  label?: string
  value: CustomerChoice | null
  /** Null when the user starts to look for another one. */
  onChange: (customer: CustomerChoice | null) => void
}

/** Finds an active customer by a part of the name or the phone, and shows the chosen one. */
export function CustomerPicker({ label = 'الزبون', ...rest }: CustomerPickerProps) {
  return (
    <Combobox
      {...rest}
      label={label}
      placeholder="اكتب اسم الزبون أو رقم الهاتف"
      load={searchCustomers}
      itemKey={(customer) => customer.id}
      itemText={(customer) => `${customer.fullName}، ${customer.phone}`}
      renderItem={({ fullName, phone }) => (
        <>
          <bdi className="min-w-0 font-semibold wrap-anywhere">{fullName}</bdi>
          <Phone number={phone} />
        </>
      )}
      emptyMessage="لا يوجد زبون مطابق."
      pickHint="اضغط على الزبون لاختياره."
    />
  )
}

function searchCustomers(q: string, signal: AbortSignal) {
  const parameters = new URLSearchParams({ q, size: RESULTS })
  return api.get<Found<CustomerChoice>>(`/api/invoices/customers?${parameters}`, signal)
}
