import { Link } from 'react-router'
import { buttonClass } from '../components/button-class.ts'
import { Page } from '../layout/Page.tsx'

export function NotFoundPage() {
  return (
    <Page title="الصفحة غير موجودة">
      <p>تأكد من الرابط، أو اختر قسمًا من القائمة.</p>
      <Link to="/" className={buttonClass('primary', 'self-start')}>
        الصفحة الرئيسية
      </Link>
    </Page>
  )
}
