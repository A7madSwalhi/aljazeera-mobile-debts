type ActiveStatusProps = {
  active: boolean
  /** For a word that is not masculine, such as a product. */
  labels?: readonly [active: string, stopped: string]
}

/** Whether a user, a customer or a product is active. */
export function ActiveStatus({ active, labels = ['فعال', 'موقوف'] }: ActiveStatusProps) {
  return (
    <span
      className={`inline-flex items-center gap-2 font-semibold whitespace-nowrap ${active ? 'text-ok' : 'text-warn'}`}
    >
      <span aria-hidden="true" className="size-2 rounded-full bg-current" />
      {labels[active ? 0 : 1]}
    </span>
  )
}
