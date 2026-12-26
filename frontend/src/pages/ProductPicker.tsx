import { api } from '../api/client.ts'
import { Combobox, type Found, type LookupAnswer } from '../components/Combobox.tsx'
import type { FieldFrameProps } from '../components/FieldFrame.tsx'
import { Money } from '../components/Money.tsx'

/** Fits a phone without a scroll bar inside the list. */
const RESULTS = '6'

/** All that the user of an invoice may see of a product, even without the products page. */
export type ProductChoice = { id: number; name: string; defaultPrice: string; active: boolean }

type ProductPickerProps = Omit<FieldFrameProps, 'label'> & {
  label?: string
  /** Once for every choice. The field is then empty and ready for the next product. */
  onSelect: (product: ProductChoice) => void
}

/** Finds an active product by a part of its name, or by its barcode with a USB scanner. */
export function ProductPicker({ label = 'أضف سلعة', onSelect, ...frame }: ProductPickerProps) {
  return (
    <Combobox
      {...frame}
      label={label}
      placeholder="اكتب اسم الجهاز أو البطاقة، مثل: A17 أو زين 5"
      onChange={(product) => product && onSelect(product)}
      load={searchProducts}
      lookup={findByBarcode}
      itemKey={(product) => product.id}
      itemText={(product) => product.name}
      renderItem={({ name, defaultPrice }) => (
        <>
          <bdi className="min-w-0 font-semibold wrap-anywhere">{name}</bdi>
          <Money amount={defaultPrice} />
        </>
      )}
      emptyMessage="لا توجد سلعة مطابقة."
      pickHint="اضغط على السلعة لإضافتها."
    />
  )
}

function searchProducts(q: string, signal: AbortSignal) {
  const parameters = new URLSearchParams({ q, size: RESULTS })
  return api.get<Found<ProductChoice>>(`/api/invoices/products?${parameters}`, signal)
}

/**
 * The server decides whether the text is a barcode, not how fast it was typed. It compares the
 * whole barcode, so a product with this number inside its name or barcode is never chosen.
 */
async function findByBarcode(
  barcode: string,
  signal: AbortSignal,
): Promise<LookupAnswer<ProductChoice>> {
  const parameters = new URLSearchParams({ barcode })
  const { items } = await api.get<Found<ProductChoice>>(
    `/api/invoices/products?${parameters}`,
    signal,
  )
  const product = items.at(0)
  if (!product)
    return {
      problem: (
        <>
          لا توجد سلعة بالباركود <bdi>{barcode}</bdi>.
        </>
      ),
    }
  // Not "unknown", or someone would try to add it again
  if (!product.active)
    return {
      problem: (
        <>
          السلعة <bdi>{product.name}</bdi> موقوفة.
        </>
      ),
    }
  return { item: product }
}
