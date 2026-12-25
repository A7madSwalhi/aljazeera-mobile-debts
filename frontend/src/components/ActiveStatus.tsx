/** Whether a user or a customer is active. */
export function ActiveStatus({ active }: { active: boolean }) {
  return (
    <span
      className={`inline-flex items-center gap-2 font-semibold whitespace-nowrap ${active ? 'text-ok' : 'text-warn'}`}
    >
      <span aria-hidden="true" className="size-2 rounded-full bg-current" />
      {active ? 'فعال' : 'موقوف'}
    </span>
  )
}
