import { api } from '../api/client.ts'
import { Combobox, type Found } from '../components/Combobox.tsx'
import type { FieldFrameProps } from '../components/FieldFrame.tsx'
import { Phone } from '../components/Phone.tsx'
import type { Customer } from './CustomerForm.tsx'

/** Fits a phone without a scroll bar inside the list. */
const RESULTS = '6'

type CustomerPickerProps = Omit<FieldFrameProps, 'label'> & {
  label?: string
  value: Customer | null
  /** Null when the user starts to look for another one. */
  onChange: (customer: Customer | null) => void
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
  const parameters = new URLSearchParams({ q, active: 'true', size: RESULTS })
  return api.get<Found<Customer>>(`/api/customers?${parameters}`, signal)
}
