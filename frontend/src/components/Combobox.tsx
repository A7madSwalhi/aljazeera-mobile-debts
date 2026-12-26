import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { ApiError } from '../api/client.ts'
import { Button } from './Button.tsx'
import { FieldFrame, type FieldFrameProps } from './FieldFrame.tsx'

/** After the last key, so that a word is one request. */
const SEARCH_DELAY = 300

export type Found<T> = { items: T[]; total: number }

/** What Enter found for the whole text, or why it chose nothing. */
export type LookupAnswer<T> = { item: T } | { problem: ReactNode }

export type ComboboxProps<T> = FieldFrameProps & {
  placeholder?: string
  /** The chosen item, shown in the field. Leave it out when a choice only empties the field. */
  value?: T | null
  /** Null when the user starts to type over the chosen item. */
  onChange: (item: T | null) => void
  /** The first few items for this text. Another function searches again, so never a new one. */
  load: (text: string, signal: AbortSignal) => Promise<Found<T>>
  /** For Enter without a choice from the list, such as the Enter of a barcode scanner. */
  lookup?: (text: string, signal: AbortSignal) => Promise<LookupAnswer<T>>
  itemKey: (item: T) => string | number
  /** What the field shows for the chosen item, and what a screen reader hears about it. */
  itemText: (item: T) => string
  /** The line of the list. By default the text. */
  renderItem?: (item: T) => ReactNode
  emptyMessage: string
  /** Under the list when it has all the results. */
  pickHint: string
}

type Problem = { text: string; message: ReactNode; canRetry: boolean }

/**
 * A field that searches the server while the user types: the editable combobox with a list of
 * WAI-ARIA. The focus stays in the field. Nothing is highlighted before the user asks with the
 * arrows, so Enter never chooses something that nobody chose, and it never submits the form.
 *
 * The list is part of the page and not a layer over it, so nothing can cut it off.
 */
export function Combobox<T>({
  label,
  hideLabel,
  hint,
  error,
  className,
  placeholder,
  value = null,
  onChange,
  load,
  lookup,
  itemKey,
  itemText,
  renderItem = itemText,
  emptyMessage,
  pickHint,
}: ComboboxProps<T>) {
  const id = useId()
  const input = useRef<HTMLInputElement>(null)
  const listbox = useRef<HTMLUListElement>(null)
  const [text, setText] = useState('')
  const [open, setOpen] = useState(false)
  /** From the start of the list, or -1 for its end. May be set before the results arrive. */
  const [active, setActive] = useState<number | null>(null)
  const [chosenText, setChosenText] = useState('')
  const { query, answer, failure, search, retry } = useSearch(load)
  const { problem, setProblem, isAsking, ask, leave, cancel } = useLookup(lookup, accept)

  const isOpen = open && query.text !== ''
  // Until its answer arrives, the list still shows the one before it
  const isFresh = answer?.query === query
  const items = failure ? [] : (answer?.items ?? [])
  const isListShown = isOpen && items.length > 0
  const activeIndex =
    isListShown && isFresh && active !== null ? (active < 0 ? items.length - 1 : active) : null

  useEffect(() => {
    if (activeIndex === null) return
    listbox.current?.children[activeIndex]?.scrollIntoView({ block: 'nearest' })
  }, [activeIndex])

  // The next key then replaces the chosen item
  useEffect(() => {
    if (value !== null && document.activeElement === input.current) input.current?.select()
  }, [value])

  function type(typed: string) {
    leave()
    if (value !== null) onChange(null)
    // The problem of an earlier scan stays while the next one is typed
    if (problem?.text === query.text) setProblem(null)
    setText(typed)
    search(typed)
    setOpen(true)
    setActive(null)
    setChosenText('')
  }

  function clear() {
    setText('')
    search('')
    close()
  }

  function close() {
    setOpen(false)
    setActive(null)
  }

  function choose(item: T) {
    cancel()
    setProblem(null)
    clear()
    accept(item)
    input.current?.focus()
  }

  function accept(item: T, isStillTyped = false) {
    if (isStillTyped) clear()
    setChosenText(itemText(item))
    onChange(item)
  }

  function move(step: 1 | -1) {
    if (query.text === '') return
    setOpen(true)
    if (activeIndex === null) setActive(step > 0 ? 0 : -1)
    else setActive((activeIndex + step + items.length) % items.length)
  }

  function pressEnter() {
    if (activeIndex !== null) choose(items[activeIndex])
    // With an arrow before the results, the user waits for the list
    else if (active !== null && !isFresh && !failure) return
    else if (lookup && query.text !== '' && !isAsking()) {
      ask(query.text, true)
      // The next scan then replaces this one
      input.current?.select()
    }
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    // These keys belong to the input method. Safari says so only with the code 229
    if (event.nativeEvent.isComposing || event.keyCode === 229) return
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault()
        if (event.altKey) setOpen(true)
        else move(1)
        break
      case 'ArrowUp':
        event.preventDefault()
        if (event.altKey) close()
        else move(-1)
        break
      case 'Enter':
        event.preventDefault()
        pressEnter()
        break
      case 'Escape':
        if (!isOpen && text === '' && !problem) break
        // Or a dialog around the field closes too
        event.preventDefault()
        cancel()
        setProblem(null)
        if (isOpen) close()
        else clear()
        break
      case 'Tab':
        if (isListShown) close()
        break
      case 'Home':
      case 'End':
      case 'ArrowLeft':
      case 'ArrowRight':
        // Back to the text, where the key moves the caret
        setActive(null)
        break
    }
  }

  return (
    <FieldFrame {...{ label, hideLabel, hint, error, className }}>
      {(control) => (
        <>
          <input
            autoComplete="off"
            autoCapitalize="none"
            spellCheck={false}
            placeholder={placeholder}
            {...control}
            ref={input}
            role="combobox"
            aria-autocomplete="list"
            aria-expanded={isListShown}
            aria-controls={isListShown ? `${id}-list` : undefined}
            aria-activedescendant={activeIndex === null ? undefined : `${id}-${activeIndex}`}
            value={value === null ? text : itemText(value)}
            onChange={(event) => type(event.target.value)}
            onKeyDown={handleKeyDown}
            onFocus={() => value !== null && input.current?.select()}
          />
          {problem && (
            <Trouble
              message={problem.message}
              onRetry={
                problem.canRetry
                  ? () => {
                      ask(problem.text, problem.text === query.text)
                      input.current?.focus()
                    }
                  : undefined
              }
            />
          )}
          <div className={isOpen ? 'border border-line bg-sheet' : 'sr-only'}>
            {isListShown && (
              <ul
                ref={listbox}
                id={`${id}-list`}
                role="listbox"
                aria-label={label}
                aria-busy={!isFresh}
              >
                {items.map((item, index) => (
                  <li
                    key={itemKey(item)}
                    id={`${id}-${index}`}
                    role="option"
                    aria-selected={index === activeIndex}
                    className={
                      'flex min-h-13 cursor-pointer items-center justify-between gap-4 border-b ' +
                      'border-line px-4 py-2 hover:bg-row-hover aria-selected:bg-row-hover ' +
                      'aria-selected:outline-3 aria-selected:-outline-offset-3 aria-selected:outline-gold'
                    }
                    // Keeps the focus in the field
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => choose(item)}
                  >
                    {renderItem(item)}
                  </li>
                ))}
              </ul>
            )}
            {isOpen && failure && (
              <div className="px-4 py-2.5">
                <Trouble
                  message={failure}
                  onRetry={() => {
                    retry()
                    input.current?.focus()
                  }}
                />
              </div>
            )}
            {isOpen && !isFresh && !failure && (
              <p aria-hidden="true" className="px-4 py-2.5 text-sm text-muted">
                جارٍ البحث…
              </p>
            )}
            {/* Always here, or a screen reader misses its first text */}
            <p role="status" className={isOpen && isFresh ? 'px-4 py-2.5 text-sm text-muted' : ''}>
              {!isOpen ? (
                chosenText && `تم الاختيار: ${chosenText}`
              ) : !isFresh ? null : items.length === 0 ? (
                emptyMessage
              ) : answer.total > items.length ? (
                `تظهر أول ${items.length} نتائج من ${answer.total}. اكتب كلمة أخرى للتضييق.`
              ) : (
                <>
                  <span className="sr-only">عدد النتائج: {answer.total}. </span>
                  {pickHint}
                </>
              )}
            </p>
          </div>
        </>
      )}
    </FieldFrame>
  )
}

function Trouble({ message, onRetry }: { message: ReactNode; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
      <p className="min-w-0 font-semibold wrap-anywhere text-danger">{message}</p>
      {onRetry && (
        <Button variant="secondary" onClick={onRetry}>
          إعادة المحاولة
        </Button>
      )}
    </div>
  )
}

/** A new object for every search, so that an answer belongs to one of them only. */
type Query = { text: string }

function useSearch<T>(load: ComboboxProps<T>['load']) {
  const [query, setQuery] = useState<Query>({ text: '' })
  const [answer, setAnswer] = useState<(Found<T> & { query: Query }) | null>(null)
  const [failed, setFailed] = useState<{ query: Query; message: string } | null>(null)

  useEffect(() => {
    if (query.text === '') return
    const request = new AbortController()
    const { signal } = request
    const timer = setTimeout(() => {
      load(query.text, signal).then(
        ({ items, total }) => {
          // An answer that arrived just before the abort is late too
          if (!signal.aborted) setAnswer({ items, total, query })
        },
        (error: unknown) => {
          if (!signal.aborted) setFailed({ query, message: messageOf(error) })
        },
      )
    }, SEARCH_DELAY)
    return () => {
      clearTimeout(timer)
      request.abort()
    }
  }, [query, load])

  return {
    query,
    answer,
    failure: failed?.query === query ? failed.message : '',
    search(typed: string) {
      const text = typed.trim()
      // Only a space more or less
      if (text === query.text) return
      setQuery({ text })
      if (text === '') setAnswer(null)
    },
    retry: () => setQuery({ ...query }),
  }
}

/**
 * Enter for the whole text. Typing does not cancel it: a scanner may already send the next barcode,
 * and none may be lost.
 */
function useLookup<T>(
  lookup: ComboboxProps<T>['lookup'],
  accept: (item: T, isStillTyped: boolean) => void,
) {
  const [problem, setProblem] = useState<Problem | null>(null)
  const running = useRef(new Set<AbortController>())
  /** The one for the text that is in the field now. */
  const current = useRef<AbortController>(null)
  // The answer comes in a later render, and must not see the props of this one
  const latest = useRef(accept)
  useEffect(() => {
    latest.current = accept
  })

  useEffect(() => {
    const requests = running.current
    return () => requests.forEach((request) => request.abort())
  }, [])

  /** @param isTyped whether this text is still in the field, to empty it after the choice */
  async function ask(text: string, isTyped: boolean) {
    if (!lookup) return
    const request = new AbortController()
    running.current.add(request)
    if (isTyped) current.current = request
    setProblem(null)
    let outcome: LookupAnswer<T> | Problem
    try {
      outcome = await lookup(text, request.signal)
    } catch (error) {
      outcome = { text, message: messageOf(error), canRetry: true }
    }
    running.current.delete(request)
    const isStillTyped = current.current === request
    if (isStillTyped) current.current = null
    if (request.signal.aborted) return
    if ('item' in outcome) latest.current(outcome.item, isStillTyped)
    else if ('problem' in outcome) setProblem({ text, message: outcome.problem, canRetry: false })
    else setProblem(outcome)
  }

  return {
    problem,
    setProblem,
    ask,
    /** Some scanners send Enter twice. */
    isAsking: () => current.current !== null,
    /** The text changed, so what is running is no longer about it. */
    leave: () => (current.current = null),
    cancel: () => current.current?.abort(),
  }
}

function messageOf(error: unknown): string {
  return error instanceof ApiError ? error.message : String(error)
}
