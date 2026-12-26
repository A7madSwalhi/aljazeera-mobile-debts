import { api } from '../api/client.ts'
import { ActiveStatus } from '../components/ActiveStatus.tsx'
import { Combobox, type Found } from '../components/Combobox.tsx'
import type { FieldFrameProps } from '../components/FieldFrame.tsx'
import { Phone } from '../components/Phone.tsx'

/** Fits a phone without a scroll bar inside the list. */
const RESULTS = '6'

/** All that the user of an invoice may see of a customer, even without the customers page. */
export type CustomerChoice = {
  id: number
  fullName: string
  phone: string
  /** Only the search with the stopped customers tells it. */
  active?: boolean
}

type CustomerPickerProps = Omit<FieldFrameProps, 'label'> & {
  label?: string
  /** Finds the stopped customers too, for an ADMIN only. */
  withStopped?: boolean
  emptyMessage?: string
  value: CustomerChoice | null
  /** Null when the user starts to look for another one. */
  onChange: (customer: CustomerChoice | null) => void
}

/** Finds a customer by a part of the name or the phone, and shows the chosen one. */
export function CustomerPicker({
  label = 'الزبون',
  withStopped = false,
  emptyMessage = 'لا يوجد زبون مطابق.',
  ...rest
}: CustomerPickerProps) {
  return (
    <Combobox
      {...rest}
      label={label}
      placeholder="اكتب اسم الزبون أو رقم الهاتف"
      load={withStopped ? searchAll : searchActive}
      itemKey={(customer) => customer.id}
      itemText={({ fullName, phone, active }) =>
        `${fullName}، ${phone}${active === false ? '، موقوف' : ''}`
      }
      renderItem={({ fullName, phone, active }) => (
        <>
          <span className="flex min-w-0 flex-wrap items-center gap-x-3">
            <bdi className="min-w-0 font-semibold wrap-anywhere">{fullName}</bdi>
            {active === false && <ActiveStatus active={false} />}
          </span>
          <Phone number={phone} />
        </>
      )}
      emptyMessage={emptyMessage}
      pickHint="اضغط على الزبون لاختياره."
    />
  )
}

const searchIn = (path: `/api/${string}`) => (q: string, signal: AbortSignal) =>
  api.get<Found<CustomerChoice>>(`${path}?${new URLSearchParams({ q, size: RESULTS })}`, signal)

const searchActive = searchIn('/api/invoices/customers')
/** The list of the customers page, which is closed to whoever may only add invoices. */
const searchAll = searchIn('/api/customers')
