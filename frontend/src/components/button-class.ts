export type ButtonVariant = 'primary' | 'secondary' | 'danger'

const base =
  'inline-flex min-h-12 min-w-11 cursor-pointer items-center justify-center gap-2 border px-6 py-2 text-base font-semibold no-underline ' +
  'disabled:cursor-not-allowed disabled:border-line disabled:text-muted ' +
  'aria-disabled:cursor-progress'

const variants: Record<ButtonVariant, string> = {
  primary: 'border-green bg-green text-paper not-disabled:hover:bg-green-hover disabled:bg-line',
  secondary:
    'border-field-line bg-sheet text-ink not-disabled:not-aria-pressed:hover:bg-row-hover ' +
    'aria-pressed:border-warn aria-pressed:bg-warn aria-pressed:text-sheet',
  danger: 'border-danger bg-danger text-paper not-disabled:hover:brightness-110 disabled:bg-line',
}

/** For links that look like buttons. Real actions use the Button component. */
export function buttonClass(variant: ButtonVariant = 'primary', className = ''): string {
  return `${base} ${variants[variant]} ${className}`
}

/** For a button inside a table row, smaller than the others. */
export const rowButton = 'min-h-11! px-3.5! text-[15px]! font-normal! whitespace-nowrap'
