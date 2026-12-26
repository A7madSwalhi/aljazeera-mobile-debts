/** As DD/MM/YYYY, whatever the zone and the language of the device. */
const shopDay = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Amman',
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
})

const swap = (date: string, from: string, to: string) => date.split(from).reverse().join(to)

/** Today in the shop as YYYY-MM-DD, like the dates of the API. The server decides with its own. */
export const todayInShop = () => swap(shopDay.format(new Date()), '/', '-')

/** The day in the shop of a moment from the API, as YYYY-MM-DD. */
export const dayInShop = (moment: string) => swap(shopDay.format(new Date(moment)), '/', '-')

/** 2026-12-25 as 25/12/2026. */
export const formatDate = (date: string) => swap(date, '-', '/')

const shopTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Amman',
  hour: '2-digit',
  minute: '2-digit',
})

/** A moment from the API as its day and time in the shop: 25/12/2026، 14:10. */
export function formatMoment(moment: string) {
  const at = new Date(moment)
  return `${shopDay.format(at)}، ${shopTime.format(at)}`
}
