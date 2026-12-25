import { useState } from 'react'
import { thumbnailUrl } from '../product-photo.ts'

const CARD = 'M4 6h16v12H4zM4 10h16M7 15h4'
const PHONE =
  'M8 3h8a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 16 21H8a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 8 3zM11 18h2'

type ProductPhotoProps = {
  id: number
  /** From the server, or null without a photo. */
  image: string | null
  /** A recharge card has its own picture. */
  card: boolean
}

/** Beside the name of the product, so it says nothing more to a screen reader. */
export function ProductPhoto({ id, image, card }: ProductPhotoProps) {
  const [missing, setMissing] = useState<string | null>(null)
  if (image && image !== missing) {
    return (
      <img
        src={thumbnailUrl(id, image)}
        alt=""
        loading="lazy"
        className="size-11 flex-none object-cover"
        onError={() => setMissing(image)}
      />
    )
  }
  return (
    <span
      aria-hidden="true"
      data-placeholder={card ? 'card' : 'product'}
      className="flex size-11 flex-none items-center justify-center bg-line-soft text-green"
    >
      <svg
        width="26"
        height="26"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d={card ? CARD : PHONE} />
      </svg>
    </span>
  )
}
