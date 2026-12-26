import axeCore from 'axe-core'
import { expect, type CDPSession, type Locator, type Page } from '@playwright/test'

/** What the final review of the screens (S-40) looked for, on every screen and at every size. */

type Screen = { width: number; height: number; scale?: number; mobile?: boolean }
type Size = Screen & { name: string }

/** docs/04-ui-design/responsive.md. A zoom of 200% halves the room of a page and doubles its pixels. */
export const sizes: Size[] = [
  { name: '360', width: 360, height: 800, scale: 2, mobile: true },
  { name: '390', width: 390, height: 844, scale: 2, mobile: true },
  { name: '768', width: 768, height: 1024 },
  { name: '1024', width: 1024, height: 768 },
  { name: '1280', width: 1280, height: 820 },
  { name: '1920', width: 1920, height: 1080 },
  { name: '768 at 200%', width: 384, height: 512, scale: 2 },
  { name: '1024 at 200%', width: 512, height: 384, scale: 2 },
  { name: '1280 at 200%', width: 640, height: 410, scale: 2 },
  { name: '1920 at 200%', width: 960, height: 540, scale: 2 },
]

/** Between the checks, for what the test types and presses. */
const USUAL = { width: 1280, height: 820 }

/** From here a table may be wider than its card, and is then scrolled alone. */
const TABLE_WIDTH = 700

/**
 * A problem that is still there after this time is not a page in the middle of a change. It is for
 * all the sizes of a state together, so that a broken page does not hold up the others.
 */
const PATIENCE = 2_000

type Look = {
  /** What the browser itself writes about an answer that this state is made of. */
  expected?: RegExp
  /** Leave it out for all of them. */
  only?: (size: Size) => boolean
}

/**
 * Collects what the page writes to the console from now on, and returns the check of one state: it
 * waits for `shown`, then looks at the page at every size. The page is opened once and resized,
 * because only the CSS decides what a size looks like.
 */
export async function watch(page: Page, usual: Screen = USUAL) {
  const errors: string[] = []
  page.on('console', (message) => {
    if (message.type() === 'error') errors.push(`${message.text()} ${message.location().url}`)
  })
  page.on('pageerror', (error) => errors.push(String(error)))
  const waiting = watchRequests(page)
  // Not a <script>, which the security policy of the app refuses
  await page.addInitScript(axeCore.source)
  await page.addInitScript(readArabic)
  const devtools = await page.context().newCDPSession(page)
  await resize(page, devtools, usual)

  return async (state: string, shown: Locator, { expected, only = () => true }: Look = {}) => {
    await expect(shown.first(), state).toBeVisible()
    await expect(page.getByText('جارٍ التحميل'), state).toHaveCount(0)
    await expect.poll(waiting, { message: `${state}: requests without an answer` }).toEqual([])
    const problems: string[] = []
    let patience = PATIENCE
    for (const size of sizes.filter(only)) {
      await resize(page, devtools, size)
      let found = await findProblems(page)
      while (found.length > 0 && patience > 0) {
        const start = Date.now()
        found = await findProblems(page)
        patience -= Date.now() - start
      }
      problems.push(...found.map((text) => `${size.name}: ${text}`))
    }
    await resize(page, devtools, usual)
    for (const error of errors.splice(0))
      if (!expected?.test(error)) problems.push(`console: ${error}`)
    // Soft, so that one run shows the problems of all the states
    expect.soft(problems, state).toEqual([])
  }
}

/** @returns the addresses that the server has not answered yet */
function watchRequests(page: Page) {
  const waiting = new Map<object, string>()
  page.on('request', (request) => {
    if (request.url().includes('/api/')) waiting.set(request, request.url())
  })
  page.on('requestfinished', (request) => waiting.delete(request))
  page.on('requestfailed', (request) => waiting.delete(request))
  return () => [...waiting.values()]
}

async function resize(
  page: Page,
  devtools: CDPSession,
  { width, height, scale = 1, mobile = false }: Screen,
) {
  // Not page.setViewportSize, which can change neither the zoom nor the kind of the device
  const screen = { width, height, deviceScaleFactor: scale, mobile }
  await devtools.send('Emulation.setDeviceMetricsOverride', screen)
  await page.waitForFunction(
    ([wide, high, pixels]) =>
      document.documentElement.clientWidth === wide &&
      document.documentElement.clientHeight === high &&
      devicePixelRatio === pixels,
    [width, height, scale],
  )
  await page.evaluate(async () => {
    // Letters that are still waiting for their font have another width
    await document.fonts.ready
    // The observers of the size run between the first frame and the second
    for (let frame = 0; frame < 2; frame++) await new Promise(requestAnimationFrame)
  })
}

const findProblems = async (page: Page) => [
  ...(await page.evaluate(lookAtLayout, TABLE_WIDTH)),
  ...(await runAxe(page)),
]

/**
 * axe leaves out text that it takes for an icon font. It knows one by the first letter, which looks
 * different inside the word, and so do the letters of every Arabic word. This takes the guess away
 * from the two rules that use it, and what they measure stays that of axe.
 */
function readArabic() {
  const { axe } = window as unknown as { axe: typeof axeCore }
  const isUsable = (node: Element) => {
    const label = node.closest('label')
    return (
      !node.closest('[inert], :disabled, [aria-disabled=true]') &&
      !label?.control?.matches(':disabled')
    )
  }
  const hasText = (node: Element) =>
    node.matches('select, textarea, input:not([type=checkbox], [type=radio], [type=file])') ||
    (!node.matches('option') &&
      [...node.childNodes].some(({ nodeType, nodeValue }) => nodeType === 3 && nodeValue?.trim()))
  axe.configure({
    rules: [{ id: 'color-contrast', matches: (node) => isUsable(node) && hasText(node) }],
    // No text differs from its first letter by more than all its pixels
    checks: [{ id: 'label-content-name-mismatch', options: { pixelThreshold: 1.1 } }],
  })
}

async function runAxe(page: Page) {
  const violations = await page.evaluate(async () => {
    const { axe } = window as unknown as { axe: typeof axeCore }
    return (await axe.run({ resultTypes: ['violations'] })).violations
  })
  return violations
    .filter(({ impact }) => impact === 'serious' || impact === 'critical')
    .map(
      ({ id, impact, nodes }) =>
        `axe ${impact} ${id}: ${nodes.map(({ target }) => target.join(' ')).join(', ')}`,
    )
}

/** Runs inside the page, so it uses nothing from outside itself. */
function lookAtLayout(tableWidth: number): string[] {
  type Box = { left: number; right: number; top: number; bottom: number }
  const root = document.documentElement
  const problems: string[] = []

  const describe = (element: Element) =>
    `<${element.tagName.toLowerCase()}> "${(element.textContent || element.getAttribute('aria-label') || '').trim().slice(0, 60)}"`

  /** The only thing that may be scrolled sideways. */
  const isTableScroller = (element: Element) =>
    root.clientWidth >= tableWidth &&
    element.matches(':has(> table)') &&
    getComputedStyle(element).overflowX === 'auto'

  /** Everything that a person can see. Behind an open dialog nothing can be read or used. */
  function visible(element: Element, found: Element[] = []): Element[] {
    if (element instanceof SVGElement) return found
    if (!element.checkVisibility({ visibilityProperty: true, opacityProperty: true })) return found
    const { width, height } = element.getBoundingClientRect()
    // Text for screen readers only
    if (width <= 1 && height <= 1 && getComputedStyle(element).overflow === 'hidden') return found
    found.push(element)
    for (const child of element.children) visible(child, found)
    return found
  }
  const elements = visible(document.querySelector('dialog[open]') ?? document.body)
  const scrollers = elements.filter(isTableScroller)
  const scrollerOf = (element: Element) =>
    scrollers.find((scroller) => scroller !== element && scroller.contains(element))

  const wider = root.scrollWidth - root.clientWidth
  if (wider > 0) problems.push(`the page scrolls sideways by ${wider} pixels`)

  /** How far each of them is from its place. The others are around these, or moved by them. */
  const outside = new Map<Element, number>()
  const cut = new Map<Element, number>()
  function report(problem: string, found: Map<Element, number>) {
    const inner = [...found.keys()]
      .filter((element) => ![...found.keys()].some((el) => el !== element && element.contains(el)))
      .sort((one, other) => found.get(other)! - found.get(one)!)
    for (const element of inner.slice(0, 3)) problems.push(`${problem}: ${describe(element)}`)
    if (inner.length > 3) problems.push(`${problem}: ${inner.length - 3} more`)
  }

  for (const element of elements) {
    const box = element.getBoundingClientRect()
    const away = Math.max(-box.left, box.right - root.clientWidth)
    if (!scrollerOf(element) && away > 0.5) outside.set(element, away)

    if (element instanceof HTMLInputElement) {
      // A long name may be scrolled inside its field. An amount has to be read whole
      const isNumber = ['decimal', 'numeric', 'tel'].includes(element.inputMode)
      if ((isNumber || !element.value) && element.scrollWidth > element.clientWidth + 1)
        problems.push(`cut inside its field: "${element.value || element.placeholder}"`)
      continue
    }
    const style = getComputedStyle(element)
    if (style.display === 'inline' || scrollers.includes(element)) continue
    const across = element.scrollWidth - element.clientWidth
    const down = element.scrollHeight - element.clientHeight
    if (across > 1 || (down > 2 && /hidden|clip/.test(style.overflowY)))
      cut.set(element, Math.max(across, down))
  }
  report('outside the screen', outside)
  report('cut, or wider than its place', cut)

  // The lines of text, each as high as its letters and not as its line
  const lines: { element: Element; text: string; box: Box }[] = []
  for (const element of elements) {
    if (element.matches('select, option')) continue
    const letters = parseFloat(getComputedStyle(element).fontSize) * 0.9
    const clip = scrollerOf(element)?.getBoundingClientRect()
    for (const node of element.childNodes) {
      const text = node.nodeType === Node.TEXT_NODE ? (node.nodeValue ?? '').trim() : ''
      if (!text) continue
      const range = document.createRange()
      range.selectNodeContents(node)
      for (const line of range.getClientRects()) {
        const middle = (line.top + line.bottom) / 2
        const box = {
          left: Math.max(line.left, clip?.left ?? -Infinity),
          right: Math.min(line.right, clip?.right ?? Infinity),
          top: middle - letters / 2,
          bottom: middle + letters / 2,
        }
        if (box.right - box.left > 2) lines.push({ element, text: text.slice(0, 40), box })
      }
    }
  }
  lines.forEach((one, index) => {
    for (const other of lines.slice(index + 1)) {
      if (one.element.contains(other.element) || other.element.contains(one.element)) continue
      const across =
        Math.min(one.box.right, other.box.right) - Math.max(one.box.left, other.box.left)
      const down = Math.min(one.box.bottom, other.box.bottom) - Math.max(one.box.top, other.box.top)
      const smaller = Math.min(one.box.bottom - one.box.top, other.box.bottom - other.box.top)
      if (across > 3 && down > smaller / 2)
        problems.push(`one text over another: "${one.text}" and "${other.text}"`)
    }
  })
  return [...new Set(problems)]
}
