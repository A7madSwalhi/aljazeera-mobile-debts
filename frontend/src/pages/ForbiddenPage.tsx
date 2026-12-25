import { Page } from '../layout/Page.tsx'

export function ForbiddenPage() {
  return (
    <Page title="لا تملك صلاحية">
      <p>هذه الصفحة غير متاحة لحسابك. إذا كنت تحتاجها، اطلبها من صاحب المحل.</p>
    </Page>
  )
}
