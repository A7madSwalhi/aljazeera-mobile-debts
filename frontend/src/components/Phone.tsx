/** Mobile numbers are grouped as 079 000 0103. Any other number is shown as stored. */
export function Phone({ number }: { number: string }) {
  return (
    <bdi dir="ltr" className="whitespace-nowrap tabular-nums">
      {number.replace(/^(07\d)(\d{3})(\d{4})$/, '$1 $2 $3')}
    </bdi>
  )
}
