import { inflateSync } from 'node:zlib'

/**
 * The amounts in a PDF of the reports, in the order they are drawn. It reads only the files that
 * our own server writes (docs/03-system-design/pdf.md), to need no library: an amount is drawn in
 * one piece, and each font has a table of what its codes mean.
 */
export function amountsIn(pdf: Buffer): string[] {
  const { objects, contents } = open(pdf)
  const all = [...objects.values()].join('\n')
  const letters = new Map(
    [...all.matchAll(/\/F(\d) (\d+) 0 R/g)].map(([, font, id]) => {
      const table = /\/ToUnicode (\d+) 0 R/.exec(objects.get(id) ?? '')?.[1]
      return [font, codesOf(contents.get(table ?? '') ?? '')]
    }),
  )
  const amounts: string[] = []
  for (const drawn of contents.values()) {
    let codes: Map<string, string> | undefined
    for (const [, font, pieces] of drawn.matchAll(/\/F(\d) [\d.]+ Tf|\[([^\]]*)\]\s*TJ/g)) {
      if (font) codes = letters.get(font)
      const text = [...(pieces ?? '').matchAll(/<(\w{4})>/g)].map(([, code]) => codes?.get(code))
      if (/^\d+\.\d{3}$/.test(text.join(''))) amounts.push(text.join(''))
    }
  }
  return amounts
}

/** Every object by its number, and the content of those that have one. */
function open(pdf: Buffer) {
  const file = pdf.toString('latin1')
  const objects = new Map<string, string>()
  const contents = new Map<string, string>()
  for (const { 0: start, 1: id, 2: dictionary, index } of file.matchAll(
    /(\d+) 0 obj\s(.*?)(?:stream\r?\n|endobj)/gs,
  )) {
    objects.set(id, dictionary)
    // The pictures are of no use here
    if (!dictionary.includes('/FlateDecode') || dictionary.includes('/Image')) continue
    const content = inflateSync(pdf.subarray(index + start.length)).toString('latin1')
    if (!dictionary.includes('/ObjStm')) {
      contents.set(id, content)
      continue
    }
    // Small objects together: first their numbers and places, then themselves
    const first = Number(/\/First (\d+)/.exec(dictionary)?.[1])
    const places = [...content.slice(0, first).matchAll(/(\d+) (\d+)/g)]
    places.forEach(([, number, place], i) => {
      const end = places[i + 1] ? first + Number(places[i + 1][2]) : undefined
      objects.set(number, content.slice(first + Number(place), end))
    })
  }
  return { objects, contents }
}

const codesOf = (table: string) =>
  new Map(
    [...table.matchAll(/^<(\w{4})> <(\w+)>$/gm)].map(([, code, letters]) => [
      code,
      Buffer.from(letters, 'hex').swap16().toString('utf16le'),
    ]),
  )
