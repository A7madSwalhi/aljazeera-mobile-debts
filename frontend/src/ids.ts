/** Of an address. Any longer number is not one of ours, and does not fit in the server. */
export const isId = (text: string) => /^[1-9]\d{0,17}$/.test(text)
