import type { ComponentProps, MouseEvent } from 'react'
import { buttonClass, type ButtonVariant } from './button-class.ts'

type ButtonProps = ComponentProps<'button'> & {
  variant?: ButtonVariant
  /** Work in progress: ignores clicks but keeps the keyboard focus, unlike `disabled`. */
  busy?: boolean
}

export function Button({
  variant,
  busy = false,
  className,
  type = 'button',
  onClick,
  ...rest
}: ButtonProps) {
  function handleClick(event: MouseEvent<HTMLButtonElement>) {
    // Also stops a busy submit button from submitting its form again
    if (busy) event.preventDefault()
    else onClick?.(event)
  }

  return (
    <button
      {...rest}
      type={type}
      aria-busy={busy || undefined}
      aria-disabled={busy || undefined}
      className={buttonClass(variant, className)}
      onClick={handleClick}
    />
  )
}
