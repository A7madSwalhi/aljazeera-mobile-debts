# المرحلة 4: تصميم الواجهة

الطابع تراثي: أخضر غامق، ورق عاجي، ذهبي، ونجمة ثمانية فيها هاتف قديم. الجداول تشبه دفتر الحسابات.

| الملف | المحتوى |
| --- | --- |
| [design-system.md](design-system.md) | الألوان والخطوط والمكونات |
| [responsive.md](responsive.md) | السلوك من الكمبيوتر حتى الموبايل |
| `design/tokens.css` | الألوان والخطوط جاهزة لـ Tailwind |
| `design/brand/` | اللوجو والأيقونة |
| `design/prototype/` | مصدر الشاشات، وفيه منطق التحقق والرسائل |

## الشاشات

| الشاشة | كمبيوتر | تابلت | موبايل | Stories |
| --- | --- | --- | --- | --- |
| تسجيل الدخول | [صورة](../../design/screens/desktop/Login.png) | [صورة](../../design/screens/tablet/Login.png) | [صورة](../../design/screens/mobile/Login.png) | S-07 |
| إعداد أول مرة | [صورة](../../design/screens/desktop/Setup.png) | [صورة](../../design/screens/tablet/Setup.png) | [صورة](../../design/screens/mobile/Setup.png) | S-06 |
| تغيير كلمة السر | [صورة](../../design/screens/desktop/ChangePassword.png) | [صورة](../../design/screens/tablet/ChangePassword.png) | [صورة](../../design/screens/mobile/ChangePassword.png) | S-08 |
| المدينون (الصفحة الرئيسية) | [صورة](../../design/screens/desktop/Main.png) | [صورة](../../design/screens/tablet/Main.png) | [صورة](../../design/screens/mobile/Main.png) | S-31 |
| الزبائن | [صورة](../../design/screens/desktop/Customers.png) | [صورة](../../design/screens/tablet/Customers.png) | [صورة](../../design/screens/mobile/Customers.png) | S-13، S-14 |
| حساب الزبون | [صورة](../../design/screens/desktop/Customer.png) | [صورة](../../design/screens/tablet/Customer.png) | [صورة](../../design/screens/mobile/Customer.png) | S-30، S-25، S-29 |
| الفواتير | [صورة](../../design/screens/desktop/Invoices.png) | [صورة](../../design/screens/tablet/Invoices.png) | [صورة](../../design/screens/mobile/Invoices.png) | S-45 |
| فاتورة جديدة | [صورة](../../design/screens/desktop/NewInvoice.png) | [صورة](../../design/screens/tablet/NewInvoice.png) | [صورة](../../design/screens/mobile/NewInvoice.png) | S-19 إلى S-22 |
| فاتورة مدفوعة جزئيًا | [صورة](../../design/screens/desktop/Invoice1042.png) | [صورة](../../design/screens/tablet/Invoice1042.png) | [صورة](../../design/screens/mobile/Invoice1042.png) | S-23 |
| فاتورة فيها خصم | [صورة](../../design/screens/desktop/Invoice1036.png) | [صورة](../../design/screens/tablet/Invoice1036.png) | [صورة](../../design/screens/mobile/Invoice1036.png) | S-23 |
| فاتورة مسددة | [صورة](../../design/screens/desktop/Invoice1018.png) | [صورة](../../design/screens/tablet/Invoice1018.png) | [صورة](../../design/screens/mobile/Invoice1018.png) | S-23 |
| تسجيل دفعة | [صورة](../../design/screens/desktop/Payment.png) | [صورة](../../design/screens/tablet/Payment.png) | [صورة](../../design/screens/mobile/Payment.png) | S-26 إلى S-28 |
| السلع | [صورة](../../design/screens/desktop/Products.png) | [صورة](../../design/screens/tablet/Products.png) | [صورة](../../design/screens/mobile/Products.png) | S-16، S-17 |
| التصنيفات | [صورة](../../design/screens/desktop/Categories.png) | [صورة](../../design/screens/tablet/Categories.png) | [صورة](../../design/screens/mobile/Categories.png) | S-15 |
| التقارير | [صورة](../../design/screens/desktop/Reports.png) | [صورة](../../design/screens/tablet/Reports.png) | [صورة](../../design/screens/mobile/Reports.png) | S-34 إلى S-36 |
| سجل العمليات | [صورة](../../design/screens/desktop/AuditLog.png) | [صورة](../../design/screens/tablet/AuditLog.png) | [صورة](../../design/screens/mobile/AuditLog.png) | S-32 |
| المستخدمون | [صورة](../../design/screens/desktop/Users.png) | [صورة](../../design/screens/tablet/Users.png) | [صورة](../../design/screens/mobile/Users.png) | S-09 |
| الإعدادات والنسخ | [صورة](../../design/screens/desktop/Settings.png) | [صورة](../../design/screens/tablet/Settings.png) | [صورة](../../design/screens/mobile/Settings.png) | S-33، S-37 |

القائمة مفتوحة على الموبايل: [صورة](../../design/screens/mobile/menu-open.png)

صورة الفواتير أحدث من غيرها: فيها "الفواتير" في القائمة، ومسافات القائمة أضيق. الصور الأخرى أُخذت قبل هذا التعديل، والقائمة الصحيحة في `design/prototype/` وصورة الفواتير.

## حالات مهمة

| الحالة | الصورة |
| --- | --- |
| البحث عن سلعة في الفاتورة | [invoice-search.png](../../design/screens/states/invoice-search.png) |
| تحذير سعر مختلف قبل الحفظ | [invoice-price-warning.png](../../design/screens/states/invoice-price-warning.png) |
| بعد حفظ الفاتورة | [invoice-saved.png](../../design/screens/states/invoice-saved.png) |
| رفض إلغاء فاتورة عليها دفعات | [invoice-void-blocked.png](../../design/screens/states/invoice-void-blocked.png) |
| اختيار فواتير بعينها | [payment-choose-invoices.png](../../design/screens/states/payment-choose-invoices.png) |
| مراجعة الدفعة مع تنبيه التكرار | [payment-review-duplicate-warning.png](../../design/screens/states/payment-review-duplicate-warning.png) |
| مبلغ أكبر من المتبقي | [payment-over-limit.png](../../design/screens/states/payment-over-limit.png) |
| بعد حفظ الدفعة | [payment-saved.png](../../design/screens/states/payment-saved.png) |
| تصحيح دفعة | [customer-correct-payment.png](../../design/screens/states/customer-correct-payment.png) |
| إضافة دين قديم | [customer-add-old-debt.png](../../design/screens/states/customer-add-old-debt.png) |
| زبون جديد، ومعه حقل ملاحظة اختياري للدين القديم ليس في الصورة | [customer-form-new.png](../../design/screens/states/customer-form-new.png) |
| تأكيد إيقاف زبون | [customer-form-edit-stop-confirm.png](../../design/screens/states/customer-form-edit-stop-confirm.png) |
| رفض إيقاف زبون عليه دين | [customer-stop-blocked.png](../../design/screens/states/customer-stop-blocked.png) |
| تعديل بطاقة شحن | [product-form-card.png](../../design/screens/states/product-form-card.png) |
| تقرير الزبائن مع فلتر مبلغ | [report-customers-filtered.png](../../design/screens/states/report-customers-filtered.png) |
| تقرير الفواتير بين تاريخين | [report-invoices-between-dates.png](../../design/screens/states/report-invoices-between-dates.png) |
| تقرير التحصيل | [report-collection.png](../../design/screens/states/report-collection.png) |
| أعمار الديون | [report-ageing.png](../../design/screens/states/report-ageing.png) |
| تفاصيل زبون | [report-customer-details.png](../../design/screens/states/report-customer-details.png) |
| الحساب مقفل | [login-locked.png](../../design/screens/states/login-locked.png) |

## كيف تقرأ ملفات prototype

كل ملف `.dc.html` شاشة كاملة. القالب بين `<x-dc>` و`</x-dc>`، والمنطق في `<script data-dc-script>`:

- `{{ name }}` قيمة من `renderVals()`
- `<sc-if value="{{ x }}">` عرض شرطي
- `<sc-for list="{{ rows }}" as="r">` تكرار

الملفات لا تعمل وحدها في المتصفح، لأنها تعتمد على محرك خارجي. استخدمها كمرجع للنصوص والتحقق والقياسات، واعتمد على الصور للشكل. **لا تنسخها كما هي إلى المشروع**: أعد بناءها كمكونات React.

فرق واحد عن المطلوب: `Products.dc.html` يعرف البطاقة من اسم التصنيف. في التطبيق استخدم `categories.is_card`، وأضف خيار "تصنيف بطاقات شحن" إلى نموذج التصنيف.

البيانات فيها تجريبية، و"اليوم" فيها ثابت على 25/12/2026.
