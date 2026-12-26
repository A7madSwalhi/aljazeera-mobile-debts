import type { Ref } from 'react'
import { Field } from '../components/Field.tsx'
import { Select } from '../components/Select.tsx'
import { usePermission } from '../permissions.ts'
import { changePeriod, choices, reports, type ReportFilters } from '../report-filters.ts'
import { todayInShop } from '../shop-date.ts'
import { CustomerPicker, type CustomerChoice } from './CustomerPicker.tsx'

type ReportFilterFieldsProps = {
  /** The period, which every report has. */
  ref: Ref<HTMLSelectElement>
  filters: ReportFilters
  errors: Partial<Record<string, string>>
  /** The one of `filters.customerId`, once it is known. */
  customer: CustomerChoice | null | undefined
  onChange: (filters: ReportFilters) => void
  /** For a field where every key is a change. */
  onType: (filters: ReportFilters) => void
  onChoose: (customer: CustomerChoice | null) => void
}

const short = 'flex-[1_1_150px] tablet:max-w-45'

/** Only the filters that this report has (docs/02-requirements/reports.md). */
export function ReportFilterFields({
  ref,
  filters,
  errors,
  customer,
  onChange,
  onType,
  onChoose,
}: ReportFilterFieldsProps) {
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const has = (name: (typeof reports)['customers']['filters'][number]) =>
    reports[filters.report].filters.includes(name)

  return (
    <>
      <Select
        ref={ref}
        className={short}
        label="الفترة"
        options={choices.period}
        value={filters.period}
        onChange={(period) => onChange(changePeriod(filters, period))}
      />
      {filters.period === 'BETWEEN' && (
        <>
          <Field
            className={short}
            label="من"
            type="date"
            max={todayInShop()}
            value={filters.from}
            error={errors.from}
            onChange={(from) => onType({ ...filters, from })}
          />
          <Field
            className={short}
            label="إلى"
            type="date"
            max={todayInShop()}
            value={filters.to}
            error={errors.to}
            onChange={(to) => onType({ ...filters, to })}
          />
        </>
      )}
      {has('customerId') && canSeeCustomers && (
        <CustomerPicker
          className="flex-[1_1_260px] tablet:max-w-90"
          withStopped
          value={
            customer ??
            (filters.customerId
              ? // Until the report tells the name, or when it cannot
                {
                  id: Number(filters.customerId),
                  fullName: `زبون رقم ${filters.customerId}`,
                  phone: '',
                }
              : null)
          }
          error={errors.customerId}
          onChange={onChoose}
        />
      )}
      {has('count') && (
        <Field
          className={short}
          label="عدد الفواتير أكثر من"
          kind="integer"
          placeholder="بلا حد"
          value={filters.count}
          error={errors.count}
          onChange={(count) => onType({ ...filters, count })}
        />
      )}
      {has('amount') && (
        <Field
          className={short}
          label="المبلغ أكثر من (د.أ)"
          kind="amount"
          placeholder="بلا حد"
          value={filters.amount}
          error={errors.amount}
          onChange={(amount) => onType({ ...filters, amount })}
        />
      )}
      {has('basis') && (
        <Select
          className={short}
          label="المبلغ يُقاس على"
          options={choices.basis}
          value={filters.basis}
          onChange={(basis) => onChange({ ...filters, basis })}
        />
      )}
      {has('status') && (
        <Select
          className={short}
          label="الحالة"
          options={choices.status}
          value={filters.status}
          onChange={(status) => onChange({ ...filters, status })}
        />
      )}
      {has('method') && (
        <Select
          className={short}
          label="طريقة الدفع"
          options={choices.method}
          value={filters.method}
          onChange={(method) => onChange({ ...filters, method })}
        />
      )}
    </>
  )
}
