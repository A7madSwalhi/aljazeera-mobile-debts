# الـ REST API

مسودة العقد. إذا احتاجت story تغييرًا فيه، يُعدّل هذا الملف في الـ PR نفسه.

## قواعد عامة

- JSON بأسماء camelCase. التواريخ `YYYY-MM-DD`، والأوقات ISO-8601 مع المنطقة.
- **المبالغ نص** بثلاث منازل، مثل `"150.000"`، حتى لا يحوّلها JavaScript إلى float. أي `BigDecimal` في الرد يخرج هكذا وحده (`common/MoneySerializer`).
- كل طلب يغيّر البيانات يحمل ترويسة CSRF. الواجهة تطلب رمزًا جديدًا من `GET /api/auth/csrf` قبل كل طلب منها. شكل الرد `{ "headerName": "X-CSRF-TOKEN", "token": "…" }`. الرمز مرتبط بالجلسة، وطلب دون رمز صالح يُرفض برمز 403 و`CSRF_INVALID`.
- كل عنوان تحت `/api` يحتاج مستخدمًا داخلًا، إلا العناوين المكتوبة في `auth/SecurityConfiguration`. عنوان غير موجود يعيد 401 لمن لم يدخل، و404 لمن دخل.
- كل نقطة تعلن صلاحيتها كما في عمود "الصلاحية" أدناه، ونقطة دون صلاحية معلنة تُرفض للجميع. الطريقة في [access.md](access.md).
- `requestKey` (UUID) إلزامي في إنشاء الفاتورة والدفعة والتصحيح والرصيد الافتتاحي. تكراره بالمحتوى نفسه يعيد النتيجة الأولى برمز 200، وتكراره بمحتوى مختلف يُرفض برمز 409.
- البحث `q` في الأسماء لا يفرّق بين أ وإ وآ وا، ولا بين ة وه، ولا بين الأرقام العربية والإنجليزية. الاسم يُحفظ ويُعرض كما كُتب. القاعدة في `common/TypedText` (`toSearchText`، والثابتان لـ `translate` في الاستعلام).
- الصفحات: `page` يبدأ من 0 و`size` افتراضيه 20 وأقصاه 100. الرد `{ items, page, size, total }`. قيمة خارج الحدود تصبح أقرب قيمة مسموحة. في الـ backend: ‏`common/PageView`.

## الأخطاء

صيغة واحدة (RFC 9457 `application/problem+json`) مع `code` ثابت و`errors` لكل حقل:

```json
{ "status": 422, "code": "AMOUNT_EXCEEDS_BALANCE", "detail": "المبلغ أكبر من المتبقي على الزبون، وهو 150.000 د.أ", "errors": { "amount": "المبلغ أكبر من المتبقي على الزبون، وهو 150.000 د.أ" } }
```

| الرمز | متى |
| --- | --- |
| 400 | صيغة الطلب غير صحيحة (`MALFORMED_REQUEST`) |
| 401 | لا توجد جلسة (`UNAUTHENTICATED`) |
| 403 | لا توجد صلاحية (`ACCESS_DENIED`)، أو CSRF غير صالح (`CSRF_INVALID`)، أو يلزم تغيير كلمة السر (`PASSWORD_CHANGE_REQUIRED`) |
| 404 | العنصر غير موجود |
| 409 | تعارض: اسم مكرر، أو عملية ملغاة سابقًا، أو يلزم تأكيد (`CONFIRMATION_REQUIRED`)، أو تغيّرت أرقام المراجعة (`REVIEW_OUTDATED`) |
| 422 | مخالفة لقاعدة عمل، أو حقول غير صحيحة (`VALIDATION_FAILED` مع `errors` لكل حقل) |

في الـ backend ارمِ `ApiException`، واجمع أخطاء الحقول بـ `FieldErrors`، وكلاهما في `common`. الـ `ApiExceptionHandler` يحوّلهما إلى هذه الصيغة.

الواجهة تعرض `detail` فقط إذا كان معه `code`، لأن أخطاء الإطار نفسه تأتي بالإنجليزية ودون `code`. وإلا تعرض رسالة عربية عامة حسب الرمز. وأي 401 يفتح صفحة الدخول.

التحذيرات التي تقبل المتابعة (هاتف مكرر، سعر مختلف، دفعة مشابهة) تعود 409 مع `CONFIRMATION_REQUIRED` ونوع التحذير في `warning`، ولا يُحفظ شيء:

```json
{ "status": 409, "code": "CONFIRMATION_REQUIRED", "warning": "DUPLICATE_PHONE", "detail": "هذا الرقم مسجل باسم محمد العلي. إذا كان الرقم مشتركًا، احفظ للمتابعة." }
```

- إذا وافق المستخدم، يُعاد الطلب نفسه مع `confirmed: ["DUPLICATE_PHONE"]`. الحقل اختياري، وقيمة غير معروفة فيه تعيد 400.
- الرد يحمل تحذيرًا واحدًا. إذا بقي تحذير آخر يعود في الرد التالي، ويُرسل الاثنان معًا في `confirmed`.
- ما تحتاجه الواجهة لعرض السؤال يأتي في `data`، وهو في `ApiError.data`. لا تقرأه الواجهة من نص `detail`.
- الأنواع في `common/Warning`، وتُرمى بـ `ConfirmationRequiredException`. الواجهة تقرأ `ApiError.warning`. تحذير جديد = قيمة في الـ enum وسطر هنا.

| `warning` | متى | Story |
| --- | --- | --- |
| `DUPLICATE_PHONE` | الهاتف مسجل لزبون آخر، فعال أو موقوف | S-13 |
| `PRICE_DIFFERS` | سعر البيع أقل أو أكثر من سعر السلعة الحالي. معه `data.prices`، انظر إنشاء فاتورة | S-21 |

## الدخول

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `GET /api/setup` | هل يحتاج النظام إعدادًا أول؟ | عام | S-06 |
| `POST /api/setup` | إنشاء أول ADMIN | عام، مرة واحدة | S-06 |
| `GET /api/auth/csrf` | رمز CSRF | عام | S-06 |
| `POST /api/auth/login` | دخول | عام | S-07 |
| `POST /api/auth/logout` | خروج | أي مستخدم | S-07 |
| `GET /api/auth/me` | المستخدم وصلاحياته | أي مستخدم | S-07 |
| `POST /api/auth/password` | تغيير كلمة السر | أي مستخدم | S-08 |

الإعداد الأول:

- `GET /api/setup` يعيد `{ "required": true }` ما دام لا يوجد أي مستخدم.
- `POST /api/setup` يستقبل `{ "fullName", "username", "password" }` ويعيد 204 دون محتوى. إذا وُجد أي مستخدم يعيد 409 مع `SETUP_DONE`.
- طلبان معًا: الثاني ينتظر قفل جدول `users` ثم يُرفض، فلا يُنشأ إلا حساب واحد.

الدخول والخروج:

- `POST /api/auth/login` يستقبل `{ "username", "password" }` ويعيد 204 مع cookie اسمها `SESSION`. الرفض 422 وليس 401، لأن 401 يعني "لا توجد جلسة":
  - `BAD_CREDENTIALS`: اسم غير موجود أو كلمة سر خاطئة أو مستخدم موقوف، بالرد نفسه.
  - `ACCOUNT_LOCKED`: الحساب مقفل، ومنها المحاولة الخاطئة الخامسة نفسها.
  - `VALIDATION_FAILED`: حقل فارغ، ولا يُحسب محاولة.
- `POST /api/auth/logout` يعيد 204 ويحذف الجلسة من الخادم. دون جلسة يعيد 401.
- `GET /api/auth/me` يعيد المستخدم كما هو الآن في قاعدة البيانات:

```json
{ "id": 2, "username": "sara", "fullName": "سارة", "role": "CUSTOM", "mustChangePassword": false, "permissions": ["CUSTOMERS:view", "CUSTOMERS:create"] }
```

`permissions` لدور CUSTOM فقط، بصيغة `القسم:view` أو `create` أو `edit`، وفارغة لغيره لأن الدور يحدد. الواجهة تطلب `/me` عند كل انتقال بين الصفحات، وتتعامل مع 401 منه بنفسها.

تغيير كلمة السر:

- `POST /api/auth/password` يستقبل `{ "currentPassword", "newPassword" }` ويعيد 204. تنتهي جلسات المستخدم الأخرى، وتبقى الجلسة الحالية برقم جديد في الـ cookie.
- الرفض 422 مع `errors` للحقل: `WRONG_PASSWORD` لكلمة السر الحالية الخاطئة، و`VALIDATION_FAILED` لحقل فارغ أو كلمة جديدة تخالف القواعد أو تساوي الحالية.
- كلمة السر الحالية الخاطئة تُحسب مع أخطاء الدخول في عداد واحد. إذا كانت الخامسة، أو كان الحساب مقفلًا، فالرد 422 مع `ACCOUNT_LOCKED` ودون `errors`، حتى لو كانت كلمة السر صحيحة. الجلسة تبقى مفتوحة. `VALIDATION_FAILED` لا يُحسب.
- من لديه كلمة سر مؤقتة (`mustChangePassword`) يصل إلى أربعة عناوين فقط: `GET /api/auth/me` و`GET /api/auth/csrf` و`POST /api/auth/password` و`POST /api/auth/logout`. كل عنوان آخر تحت `/api` يعيد 403 مع `PASSWORD_CHANGE_REQUIRED`، والواجهة تفتح صفحة التغيير.

## المستخدمون

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `GET /api/users` | القائمة | ADMIN | S-09 |
| `POST /api/users` | إضافة | ADMIN | S-09 |
| `PUT /api/users/{id}` | تعديل الدور والصلاحيات وكلمة السر المؤقتة | ADMIN | S-09 |
| `POST /api/users/{id}/status` | إيقاف أو تفعيل | ADMIN | S-09 |

`GET /api/users` يعيد كل المستخدمين، الفعال والموقوف، بترتيب إضافتهم ودون صفحات:

```json
[{ "id": 2, "username": "sara", "fullName": "سارة", "role": "CUSTOM", "active": true, "permissions": ["CUSTOMERS:view", "CUSTOMERS:create"], "updatedAt": "2026-12-27T08:00:00.123456Z" }]
```

- `POST` و`PUT` يستقبلان `{ "fullName", "username", "password", "role", "permissions" }` ويعيدان 204. `PUT` يستبدل كل القيم، وكلمة السر فيه اختيارية: `null` أو فارغة تبقي الحالية.
- `PUT` يستقبل أيضًا `updatedAt` كما وصل من القائمة، ودونه يعود 400. إذا عدّل ADMIN آخر الاسم أو اسم المستخدم أو الدور أو الصلاحيات بعدها يعود 409 `USER_CHANGED` ولا يُحفظ شيء، ومنه كلمة السر. `data.current` فيها `{ "fullName", "username", "role", "permissions", "updatedAt" }` المحفوظة الآن، والحفظ عن قصد كما في الزبون.
- الدخول وكلمة السر والإيقاف والتفعيل لا تغيّر `updatedAt`. طلب يطابق المحفوظ يعود 204 ولو كان `updatedAt` قديمًا، ومعه كلمة سر جديدة تُحفظ.
- كلمة السر هنا مؤقتة دائمًا، حتى لو عيّنها ADMIN لنفسه. تعيينها يفتح قفل الحساب.
- `permissions` بالصيغة نفسها في `/me`، ولدور CUSTOM فقط: صلاحية واحدة على الأقل. الإضافة أو التعديل دون مشاهدة تُحفظ معها المشاهدة، وصلاحية غير متاحة مثل `REPORTS:edit` تُرفض. مع الأدوار الأخرى يُهمل الحقل وتُحذف الصلاحيات المحفوظة.
- `POST /api/users/{id}/status` يستقبل `{ "active": false }` ويعيد 204. طلب الحالة الموجودة أصلًا لا يغيّر شيئًا ولا يُسجل.
- تغيير الدور أو الصلاحيات أو اسم المستخدم أو الحالة، وتعيين كلمة سر، تنهي جلسات المستخدم كلها، ولو كان هو من أرسل الطلب. تغيير الاسم وحده لا ينهيها.
- الرفض، عدا `VALIDATION_FAILED`:
  - 409 `USERNAME_TAKEN` مع `errors.username`، دون تمييز حالة الأحرف.
  - 422 `LAST_ADMIN`: إيقاف آخر ADMIN فعال أو تغيير دوره.
  - 422 `USER_LIMIT`: إضافة أو تفعيل فوق 7 مستخدمين فعالين.
  - 404 `USER_NOT_FOUND`.

## الزبائن

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `GET /api/customers?q=&active=&page=&size=` | القائمة مع المتبقي وعدد الفواتير | CUSTOMERS مشاهدة | S-13 |
| `POST /api/customers` | إضافة، مع رصيد افتتاحي اختياري لـ ADMIN | CUSTOMERS إضافة | S-13، S-25 |
| `GET /api/customers/{id}?invoicesPage=&paymentsPage=&statementPage=&size=` | الحساب: الرصيد والفواتير والدفعات وكشف الحساب | CUSTOMERS مشاهدة | S-30 |
| `PUT /api/customers/{id}` | تعديل | CUSTOMERS تعديل | S-13 |
| `POST /api/customers/{id}/status` | إيقاف أو تفعيل | CUSTOMERS تعديل | S-14 |
| `POST /api/customers/{id}/opening-balances` | دين قديم | ADMIN | S-25 |
| `GET /api/debtors?q=&late=&page=&size=` | المدينون والمجاميع | CUSTOMERS مشاهدة | S-31 |

`GET /api/customers` يعيد صفحة من الزبائن، الفعال والموقوف، من الأعلى متبقيًا ثم بالاسم:

```json
{ "items": [{ "id": 5, "fullName": "محمد العلي", "phone": "0790000101", "address": null, "active": true, "invoiceCount": 3, "remaining": "150.000", "updatedAt": "2026-12-27T08:00:00.123456Z" }], "page": 0, "size": 20, "total": 1 }
```

- `invoiceCount` دون الفواتير الملغاة والأرصدة الافتتاحية (BR-25). `remaining` هو رصيد الزبون كاملًا، ومنه الرصيد الافتتاحي.
- `q` جزء من الاسم أو الهاتف، دون تمييز حالة الأحرف. الأرقام العربية والمسافات الزائدة مقبولة، والمسافات داخل رقم الهاتف تُهمل. الرمزان `%` و`_` حرفان عاديان.
- `active` اختياري: `true` للفعال فقط، و`false` للموقوف فقط، ودونه الكل. يعمل مع `q`.
- `POST` و`PUT` يستقبلان `{ "fullName", "phone", "address", "confirmed" }`. `POST` يعيد 201 مع `{ "id": 7 }` لاختيار الزبون الجديد في الفاتورة التي أضافته، و`PUT` يعيد 204. `PUT` يستبدل كل القيم. العنوان اختياري. `POST` يقبل أيضًا `openingBalance` كما في "الدين القديم" أدناه، و`PUT` يهمله.
- `PUT` يستقبل أيضًا `updatedAt` كما وصل من القائمة، ودونه يعود 400. إذا عدّل مستخدم آخر الزبون بعدها يعود 409 `CUSTOMER_CHANGED` ولا يُحفظ شيء، و`data.current` فيها `{ "fullName", "phone", "address", "updatedAt" }` المحفوظة الآن. إرسال الطلب من جديد مع `updatedAt` الجديد يحفظه عن قصد.
- الفاتورة والدفعة والإيقاف والتفعيل لا تغيّر `updatedAt`، لأن `PUT` لا يرسل شيئًا منها فلا يمحوها. طلب يطابق المحفوظ يعود 204 دون سؤال، ولو كان `updatedAt` قديمًا، لأنه إعادة بعد انقطاع.
- الهاتف 10 أرقام يبدأ بـ 077 أو 078 أو 079. يُقبل بأرقام عربية ومسافات، ويُحفظ دونها. القواعد في `customers/CustomerRules`، وتكررها الواجهة في `customer-rules.ts`.
- هاتف زبون آخر يعيد التحذير `DUPLICATE_PHONE`، في الإضافة وفي كل تعديل يغيّر شيئًا، وبعد فحص `updatedAt`.
- `POST /api/customers/{id}/status` يستقبل `{ "active": false }` ويعيد 204. طلب الحالة الموجودة أصلًا لا يغيّر شيئًا ولا يُسجل. إيقاف زبون عليه أي مبلغ (BR-09) يعيد 422 `CUSTOMER_HAS_BALANCE`، والمبلغ مكتوب في `detail`.
- تعديل زبون غير موجود أو تغيير حالته يعيد 404 `CUSTOMER_NOT_FOUND`.

حساب الزبون وكشفه (FR-09). `GET /api/customers/{id}`:

```json
{ "id": 5, "fullName": "محمد العلي", "phone": "0790000101", "address": null, "active": true,
  "remaining": "200.000", "invoiced": "260.000", "paid": "60.000",
  "invoices": { "items": [{ "id": 12, "invoiceNo": 1042, "type": "SALE", "status": "PARTIALLY_PAID", "invoiceDate": "2026-12-01", "totalAmount": "260.000", "remaining": "200.000", "notes": null, "items": ["شاحن سريع"], "discounted": false, "voidReason": null, "replaces": null, "replacement": null }], "page": 0, "size": 20, "total": 1 },
  "payments": { "items": [{ "id": 8, "receiptNo": 2061, "paidAt": "2026-12-01", "method": "CASH", "amount": "60.000", "first": true, "allocations": [{ "invoiceId": 12, "invoiceNo": 1042, "type": "SALE", "amount": "60.000" }], "voidReason": null, "replaces": null, "replacement": null }], "page": 0, "size": 20, "total": 1 },
  "statement": { "items": [
    { "type": "SALE", "id": 12, "number": 1042, "date": "2026-12-01", "amount": "260.000", "balanceAfter": "260.000", "voidReason": null, "replaces": null, "replacement": null },
    { "type": "FIRST_PAYMENT", "id": 8, "number": 2061, "date": "2026-12-01", "amount": "60.000", "balanceAfter": "200.000", "voidReason": null, "replaces": null, "replacement": null }], "page": 0, "size": 20, "total": 2 } }
```

- كل الرد من لحظة واحدة، ولذلك الكشف مع الحساب في طلب واحد وليس في طلب منفصل. آخر `balanceAfter` في الصفحة الأخيرة يساوي `remaining` دائمًا.
- `statement` من الأقدم: بتاريخ الحركة، ثم بوقت الإدخال، ثم الفاتورة قبل الدفعة، ثم بالرقم الداخلي. الفاتورة ودفعتها الأولى لهما وقت واحد. `type` هو `SALE` أو `OPENING_BALANCE` أو `PAYMENT` أو `FIRST_PAYMENT`، و`balanceAfter` محسوب من كل الحركات قبلها، وليس من الصفحة وحدها.
- `statementPage` اختياري، ودونه تعود الصفحة الأخيرة لأن فيها رصيد اليوم. `invoices` و`payments` من الأحدث، ولكل قائمة صفحتها. `size` واحد للثلاث، 20 دون تحديد و100 على الأكثر.
- الملغاة في القوائم الثلاث ومعها `voidReason`. لا تدخل في أي مجموع، و`balanceAfter` عندها هو الرصيد الذي قبلها. `replaces` و`replacement` طرفا التصحيح، بالشكل `{ "id", "number" }`.
- `invoiced` مجموع الفواتير والديون القديمة. `items` وصف السلع وقت البيع، و`discounted` إذا كان في الفاتورة خصم (BR-20)، و`notes` للدين القديم فقط.
- القسم المغلق يعود `null`: دون مشاهدة الفواتير `invoices` و`invoiced` و`paid`، ودون مشاهدة الدفعات `payments`، ودون واحدة منهما `statement`. `remaining` يظهر دائمًا كما في قائمة الزبائن.
- الزبون الموقوف كغيره. زبون غير موجود يعيد 404 `CUSTOMER_NOT_FOUND`.

الدين القديم من الدفتر (FR-12)، لدور ADMIN فقط. `POST /api/customers/{id}/opening-balances`:

```json
{ "requestKey": "0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10", "amount": "40.000", "date": "2025-03-10", "notes": "صفحة 12 في الدفتر" }
```

- يعيد 201 مع `{ "id": 13, "invoiceNo": 1044, "totalAmount": "40.000" }`. يدخل في `remaining` ولا يدخل في `invoiceCount` (BR-25).
- مع زبون جديد يُرسل الشكل نفسه داخل `POST /api/customers` في الحقل `openingBalance`، ويُحفظ الاثنان معًا أو لا شيء. من ليس ADMIN يُرفض طلبه كله برمز 403 إذا أرسل هذا الحقل، ويضيف الزبون دونه كالعادة. التحذير `DUPLICATE_PHONE` يأتي قبل الحفظ، ويُعاد الطلب بالمفتاح نفسه.
- `amount` أكبر من صفر بثلاث منازل على الأكثر. `date` إلزامي، من سنة 1900 وحتى اليوم في عمّان (BR-15). `notes` اختياري حتى 500 حرف.
- الزبون الموقوف: تاريخ قبل اليوم يُقبل ويبقى الزبون موقوفًا، وتاريخ اليوم يُرفض (قرار صاحب المشروع، 2026-12-26). الزبون الفعال يُقبل له اليوم أيضًا.
- الرفض 422 `VALIDATION_FAILED` مع `errors` للحقل `amount` أو `date` أو `notes`، وقبله `openingBalance.` مع زبون جديد. زبون غير موجود يعيد 404 `CUSTOMER_NOT_FOUND`، وطلب دون `requestKey` يعيد 400.
- تكرار `requestKey` من المستخدم نفسه وبالمحتوى نفسه يعيد 200 والنتيجة الأولى، ولو أُوقف الزبون بعدها. مع زبون جديد يعيد رقم الزبون الأول. غير ذلك يعيد 409 `REQUEST_KEY_USED`، واسم الزبون والمبلغ المحفوظان في `detail`. مفتاح دفعة لا يصلح لدين قديم، ورقم إيصالها في `detail`.
- القواعد في `invoices/OpeningBalanceRules`، وتكررها الواجهة في `old-debt-rules.ts`.

قائمة المدينين، `GET /api/debtors`:

```json
{ "totals": { "debt": "667.750", "lateDebt": "390.000", "collectedToday": "50.000", "debtors": 5 },
  "items": [{ "id": 3, "fullName": "خالد النمر", "phone": "0790000103", "lastPayment": "2026-11-02", "late": true, "remaining": "320.000" }], "page": 0, "size": 20, "total": 5 }
```

- كل زبون رصيده أكبر من صفر، الفعال والموقوف، من الأعلى متبقيًا ثم بالاسم ثم بترتيب الإضافة. `q` بقواعد `GET /api/customers`، و`late=true` للمتأخرين فقط، ويعملان معًا.
- `totals` لكل المحل مهما كان البحث أو الفلتر. `debt` مجموع المتبقي، و`lateDebt` كل ما على الزبائن المتأخرين، و`debtors` عدد من عليهم دين.
- `collectedToday` مجموع الدفعات غير الملغاة التي تاريخها (`paid_at`) اليوم في عمّان، كما في تقرير التحصيل (BR-22). منها الدفعة الأولى، ودفعة من سدد كل دينه. دفعة سُجلت اليوم بتاريخ سابق لا تدخل فيه.
- `lastPayment` تاريخ آخر دفعة غير ملغاة، و`null` لمن لم يدفع أبدًا.
- `late` حسب BR-21، بقيمة `late_days` لحظة الطلب. القاعدة في مكان واحد، `debtors/CustomerDebts`، ومنه تقرأ كل شاشة أو تقرير يعرض "متأخر".
- من لا يملك مشاهدة الدفعات يصله `lastPayment` و`collectedToday` فارغين (`null`)، وتظهر له علامة "متأخر" والمتبقي.
- كل الرد من استعلام واحد، فالمجاميع والأسطر من لحظة واحدة.

## السلع

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `GET /api/categories` | القائمة مع عدد السلع | PRODUCTS مشاهدة | S-15 |
| `POST /api/categories` | إضافة | PRODUCTS إضافة | S-15 |
| `PUT /api/categories/{id}` | تعديل الاسم، وخيار بطاقات الشحن لتصنيف فارغ | PRODUCTS تعديل | S-15 |
| `DELETE /api/categories/{id}` | حذف الفارغ | PRODUCTS تعديل | S-15 |
| `GET /api/products?q=&categoryId=&brand=&barcode=&active=&page=&size=` | بحث وقائمة | PRODUCTS مشاهدة | S-16 |
| `POST /api/products` | إضافة | PRODUCTS إضافة | S-16 |
| `PUT /api/products/{id}` | تعديل | PRODUCTS تعديل | S-16 |
| `POST /api/products/{id}/status` | إيقاف أو تفعيل | PRODUCTS تعديل | S-16 |
| `PUT /api/products/{id}/image` | رفع الصورة | PRODUCTS تعديل | S-17 |
| `GET /api/products/{id}/image?size=thumb` | عرض الصورة | PRODUCTS مشاهدة | S-17 |
| `DELETE /api/products/{id}/image` | إزالة الصورة | PRODUCTS تعديل | S-17 |

`GET /api/categories` يعيد كل التصنيفات بترتيب إضافتها ودون صفحات. `productCount` يشمل السلع الفعالة والموقوفة:

```json
[{ "id": 2, "name": "بطاقات صوت", "card": true, "productCount": 9, "updatedAt": "2026-12-27T08:00:00.123456Z" }]
```

- `POST` و`PUT` يستقبلان `{ "name", "card" }` ويعيدان 204، وكلاهما إلزامي. `card` يعني تصنيف بطاقات شحن (BR-24). `DELETE` يعيد 204.
- `PUT` يستقبل أيضًا `updatedAt` كما وصل من القائمة، ودونه يعود 400. إذا عدّل مستخدم آخر التصنيف بعدها يعود 409 `CATEGORY_CHANGED` ولا يُحفظ شيء، و`data.current` فيها `{ "name", "card", "updatedAt" }`. الحفظ عن قصد كما في الزبون، وطلب يطابق المحفوظ يعود 204 دون تسجيل.
- الرفض، عدا `VALIDATION_FAILED`:
  - 409 `CATEGORY_NAME_TAKEN` مع `errors.name`. المقارنة بعد حذف الفراغ من الطرفين، وتميّز حالة الأحرف الإنجليزية.
  - 422 `CATEGORY_NOT_EMPTY`: حذف تصنيف فيه سلع أو تغيير `card` فيه. عدد السلع مكتوب في `detail`.
  - 404 `CATEGORY_NOT_FOUND`.

`GET /api/products` يعيد صفحة من السلع، الفعالة والموقوفة، بترتيب إضافتها:

```json
{ "items": [{ "id": 226, "name": "زين ميكس 3.25+3.25", "categoryId": 3, "categoryName": "بطاقات صوت وإنترنت", "brand": "Zain", "barcode": null, "faceValue": "6.500", "defaultPrice": "8.520", "active": true, "image": null, "updatedAt": "2026-12-27T08:00:00.123456Z" }], "page": 0, "size": 20, "total": 1, "brands": ["Apple", "Zain"] }
```

- `q` كلمات بأي ترتيب، وكل كلمة جزء من الاسم أو الشركة أو الباركود، دون تمييز حالة الأحرف. الأرقام العربية مقبولة، والرمزان `%` و`_` حرفان عاديان.
- الكلمة تجد أيضًا سلع شركة تبدأ بها كلمة من أسمائها (FR-24): `سامسونج A17` تجد Samsung، و`ايفون` تجد Apple. الأسماء من `GET /api/brand-names`، والمحفوظ منها يعمل فورًا. وسط الاسم لا يطابق، حتى لا تجد `مي` سلع ريدمي وريلمي. شركة دون أسماء تُبحث باسمها كما كُتب.
- `categoryId` و`brand` (مطابق تمامًا) و`barcode` و`active` اختيارية، وتعمل معًا. الفارغ يعني الكل.
- `barcode` لقارئ الباركود: يطابق الباركود المحفوظ كاملًا مع تمييز حالة الأحرف، بعد حذف المسافات وتحويل الأرقام العربية كما عند الحفظ. الباركود لا يتكرر، فالنتيجة سلعة واحدة أو لا شيء. جزء من الباركود، أو رقم داخل اسم سلعة أخرى، لا يطابق.
- `brands` كل الشركات المستخدمة، مهما كان البحث، لقائمة الفلترة.
- `image` يتغير مع كل صورة جديدة، و`null` لسلعة دون صورة. الواجهة تضعه في رابط الصورة (`&v=`) حتى تظهر الجديدة فورًا، والخادم لا يقرأ `v`.
- `POST` و`PUT` يستقبلان `{ "name", "categoryId", "brand", "barcode", "faceValue", "defaultPrice" }`. `POST` يعيد 201 و`PUT` يعيد 200، ومع كل منهما `{ "id", "updatedAt" }` لإرسال الصورة بعده أو تعديل آخر من النموذج نفسه. `PUT` يستبدل كل القيم. الشركة والباركود اختياريان، والفارغ يُحفظ `null`. المسافات داخل الباركود تُحذف وأرقامه العربية تُحوّل.
- `PUT` يستقبل أيضًا `updatedAt` كما وصل من القائمة، ودونه يعود 400. إذا عدّل مستخدم آخر السلعة أو سعرها بعدها يعود 409 `PRODUCT_CHANGED` ولا يُحفظ شيء، و`data.current` هي السلعة الآن بشكل القائمة. الحفظ عن قصد كما في الزبون. الصورة والإيقاف والتفعيل لا تغيّر `updatedAt`، وطلب يطابق المحفوظ يعود 200 دون تسجيل.
- `defaultPrice` أكبر من صفر وبثلاث منازل على الأكثر، ولا يُقرّب شيء.
- `faceValue` إلزامي وأكبر من صفر في تصنيف بطاقات شحن (BR-24). في غيره يُهمل ويُحفظ `null`، ومنه نقل بطاقة إلى تصنيف عادي، وتبقى القيمة القديمة في سجل العمليات.
- تصنيف غير موجود، أو حُذف للتو، يعيد 422 `VALIDATION_FAILED` مع `errors.categoryId`.
- `POST /api/products/{id}/status` يستقبل `{ "active": false }` ويعيد 204. طلب الحالة الموجودة أصلًا لا يغيّر شيئًا ولا يُسجل.
- القواعد في `products/ProductRules`، وتكررها الواجهة في `product-rules.ts`. الرفض، عدا `VALIDATION_FAILED`:
  - 409 `PRODUCT_NAME_TAKEN` مع `errors.name`، وتُميّز حالة الأحرف الإنجليزية.
  - 409 `BARCODE_TAKEN` مع `errors.barcode`.
  - 404 `PRODUCT_NOT_FOUND`.

صورة السلعة (NFR-10):

- `PUT /api/products/{id}/image` يستقبل الملف نفسه كمحتوى الطلب، وليس نموذج `multipart`، ويعيد 204. اسم الملف لا يُرسل، و`Content-Type` لا يُقرأ. الصورة الجديدة تحل محل القديمة.
- JPG أو PNG أو WebP حسب محتوى الملف، حتى 5 ميجابايت و50 مليون بكسل، وأطول ضلع 20000 بكسل. الأبعاد تُفحص قبل فتح الصورة.
- الخادم يرسم الصورة من جديد ويحفظها JPEG بأبعادها، ومعها نسخة مصغرة أطول ضلع فيها 400 بكسل. يدوّرها حسب EXIF أولًا، ثم لا يبقى أي metadata. الشفاف يصبح أبيض.
- `GET` يعيد `image/jpeg`، والمصغرة مع `size=thumb`. المتصفح يحتفظ بها ويسأل كل مرة (`ETag` و`no-cache, private`).
- `DELETE` يعيد 204، حتى لسلعة دون صورة، ولا يُسجل عندها.
- الرفض 422 مع `errors.image`، ولا تتغير الصورة السابقة:
  - `IMAGE_TOO_BIG`: أكبر من 5 ميجابايت.
  - `IMAGE_TYPE_NOT_ALLOWED`: المحتوى ليس من الأنواع الثلاثة.
  - `IMAGE_DIMENSIONS`: الأبعاد أكبر من الحد.
  - `IMAGE_BROKEN`: تالفة أو غير مكتملة.
- 404 `PRODUCT_NOT_FOUND`، أو `IMAGE_NOT_FOUND` عند العرض لسلعة دون صورة.

## الفواتير والدفعات

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `POST /api/invoices` | إنشاء، مع دفعة أولى اختيارية | INVOICES إضافة، وPAYMENTS إضافة مع دفعة أولى | S-19، S-20 |
| `GET /api/invoices/customers?q=&page=&size=` | البحث عن زبون الفاتورة | INVOICES إضافة | S-19 |
| `GET /api/invoices/products?q=&barcode=&page=&size=` | البحث عن سلعة للفاتورة | INVOICES إضافة | S-19 |
| `GET /api/invoices?q=&status=&period=&from=&to=&page=&size=` | القائمة والبحث | INVOICES مشاهدة | S-45 |
| `GET /api/invoices/{id}` | التفاصيل | INVOICES مشاهدة | S-23 |
| `GET /api/invoices/{id}/pdf` | الفاتورة أو الدين القديم ملف PDF للزبون | INVOICES مشاهدة | S-42 |
| `POST /api/invoices/{id}/void` | إلغاء مع السبب | INVOICES تعديل | S-24 |
| `POST /api/invoices/{id}/correct` | تصحيح: إلغاء وبديل معًا | INVOICES تعديل | S-24 |
| `GET /api/invoices/drafts?page=&size=` | مسودات المستخدم، وكل المسودات لـ ADMIN | INVOICES إضافة | S-44 |
| `POST /api/invoices/drafts` | حفظ مسودة أو تعديلها | INVOICES إضافة | S-44 |
| `GET /api/invoices/drafts/{id}` | فتح مسودة لإكمالها | INVOICES إضافة | S-44 |
| `DELETE /api/invoices/drafts/{id}` | حذف مسودة | INVOICES إضافة | S-44 |
| `POST /api/payments/preview` | معاينة التوزيع والرصيد والتكرار | PAYMENTS إضافة | S-28 |
| `POST /api/payments` | تسجيل | PAYMENTS إضافة | S-26، S-27 |
| `GET /api/payments/{id}` | الإيصال | PAYMENTS مشاهدة | S-26 |
| `GET /api/payments/{id}/pdf` | الإيصال ملف PDF للزبون | PAYMENTS مشاهدة | S-42 |
| `GET /api/payments/customers?q=&page=&size=` | البحث عن زبون عليه دين | PAYMENTS إضافة | S-26 |
| `GET /api/payments/customers/{id}` | اسم الزبون والمتبقي عليه | PAYMENTS إضافة | S-26 |
| `POST /api/payments/{id}/void` | إلغاء مع السبب | PAYMENTS تعديل | S-29 |
| `POST /api/payments/{id}/correct/preview` | معاينة التصحيح | PAYMENTS تعديل | S-29 |
| `POST /api/payments/{id}/correct` | تصحيح: إلغاء وبديل معًا | PAYMENTS تعديل | S-29 |

إنشاء فاتورة، `POST /api/invoices`:

```json
{ "requestKey": "0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10", "customerId": 5, "invoiceDate": null, "dueDate": "2027-01-25", "firstPayment": { "amount": "60.000", "method": "CASH" }, "items": [{ "productId": 26, "quantity": 2, "unitPrice": "199.000", "listPrice": "199.000" }], "confirmed": [] }
```

- يعيد 201 مع `{ "id": 12, "invoiceNo": 1043, "totalAmount": "398.000", "debtAmount": "338.000", "receiptNo": 1007 }`. المجموع يحسبه الخادم، وأي مجموع في الطلب يُهمل. `debtAmount` هو المجموع ناقص الدفعة الأولى، ولا يتغير بدفعات لاحقة. `receiptNo` رقم إيصال الدفعة الأولى، و`null` دونها.
- `firstPayment` اختياري، و`null` يعني أن الزبون لم يدفع. `amount` أكبر من صفر وأقل من المجموع (BR-08)، و`method`: ‏`CASH` أو `CLIQ` أو `OTHER`. وجوده يحتاج صلاحية إضافة الدفعات أيضًا، وإلا 403. تُحفظ دفعة عادية بتاريخ الفاتورة، موزعة كلها عليها، في الـ transaction نفسها.
- `invoiceDate` اختياري، ودونه أو بـ `null` التاريخ هو اليوم في عمّان عند الحفظ. "اليوم" يُقرأ بعد قفل الزبون، ومن `Clock` نفسه الذي يعطي `created_at`:
  - قبل اليوم: لـ ADMIN فقط (BR-17)، ومن سنة 1900. غيره يُرفض طلبه كله برمز 403 `ACCESS_DENIED`.
  - اليوم صراحة: مقبول من الجميع، ومثل `null` تمامًا. إذا مر منتصف الليل قبل الحفظ يصبح تاريخًا سابقًا، فيُرفض لغير ADMIN برمز 403. لذلك ترسل الواجهة `null` لليوم دائمًا، فتأخذ الفاتورة تاريخ يوم وصولها.
  - بعد اليوم: يُرفض للجميع بـ `errors.invoiceDate` (BR-15).
- الفاتورة بتاريخ سابق: لا سؤال عن السعر (BR-18)، و`list_price` فارغ فلا علامة "خصم"، والدفعة الأولى بتاريخ الفاتورة. `created_at` يبقى وقت الإدخال الفعلي. توزيع الدفعات السابقة لا يتغير (BR-16)، والسلعة الموقوفة تُرفض كالعادة (BR-13).
- الزبون الموقوف (BR-09): فاتورة بتاريخ سابق تُقبل ويبقى موقوفًا، وفاتورة اليوم تُرفض بـ `errors.customerId`.
- `dueDate` اختياري، ولا يكون قبل تاريخ الفاتورة. في فاتورة بتاريخ سابق قد يكون قبل اليوم.
- الوصف و`list_price` يُنسخان من السلعة لحظة الحفظ في فاتورة اليوم (BR-02)، و`unitPrice` من الطلب.
- `quantity` عدد صحيح من 1 إلى 2147483647، و`unitPrice` أكبر من صفر بثلاث منازل على الأكثر، والمجموع حتى 999999999.999. لا يُقرّب شيء. السلعة نفسها قد تأتي في سطرين.
- اختلاف السعر (BR-18)، في فاتورة بتاريخ اليوم: إذا اختلف `unitPrice` في أي سطر عن سعر السلعة الحالي، بالزيادة أو النقصان، يعود 409 `CONFIRMATION_REQUIRED` مع `PRICE_DIFFERS` ولا يُحفظ شيء. في `data.prices` السعر الحالي لكل سلع الفاتورة:

  ```json
  { "status": 409, "code": "CONFIRMATION_REQUIRED", "warning": "PRICE_DIFFERS", "detail": "...", "data": { "prices": [{ "productId": 26, "listPrice": "199.000" }] } }
  ```

- التأكيد هو `confirmed: ["PRICE_DIFFERS"]` ومعه في كل سطر `listPrice`، وهو السعر الأصلي الذي رآه المستخدم. التأكيد يشمل هذا السعر فقط: إذا تغيّر سعر السلعة بعده أو كان `listPrice` ناقصًا يعود 409 من جديد بالسعر الجديد. السطر الذي يساوي سعره سعر السلعة الحالي لا يحتاج تأكيدًا.
- `listPrice` في الطلب للتأكيد فقط، والمحفوظ هو سعر السلعة نفسها. السلع مقفلة أثناء الفحص والحفظ، فالسعر المؤكد هو المحفوظ.
- الرفض 422 يأتي قبل سؤال السعر.
- تكرار `requestKey` من المستخدم نفسه وبالمحتوى نفسه يعيد 200 والفاتورة الأولى، حتى لو أُوقف الزبون أو السلعة أو تغيّر سعرها بعدها، ودون سؤال جديد. محتوى مختلف أو مستخدم آخر يعيد 409 `REQUEST_KEY_USED`، ورقم الفاتورة المحفوظة في `detail`. المقارنة تشمل الزبون وتاريخ الفاتورة وتاريخ الاستحقاق والسلع بترتيبها وكمياتها وأسعارها، ومبلغ الدفعة الأولى وطريقتها. طلب دون `invoiceDate` يعني يوم الحفظ الأول، أو تاريخ الفاتورة القديمة في التصحيح، فتكراره بعد منتصف الليل يعيد 200.
- الرفض 422 `VALIDATION_FAILED`، والحقل في `errors`: ‏`customerId` (فارغ أو غير موجود أو موقوف)، و`invoiceDate`، و`items` (دون سلع، أو مجموع أكبر من الحد)، و`dueDate`، و`firstPayment.amount`، ولكل سطر حسب ترتيبه من صفر `items[0].productId` (غير موجودة أو موقوفة) و`items[0].quantity` و`items[0].unitPrice`.
- طلب دون `requestKey`، أو بدفعة أولى دون `method` معروفة، يعيد 400.
- القواعد في `invoices/InvoiceRules`، وتكررها الواجهة في `invoice-rules.ts`.

مسودات الفواتير (BR-26)، `POST /api/invoices/drafts`:

```json
{ "requestKey": "0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10", "version": null, "customerId": 5, "invoiceDate": null, "dueDate": null, "firstPayment": null, "items": [{ "productId": 26, "quantity": "2", "unitPrice": "19", "listPrice": "199.000" }] }
```

- يعيد 201 مع `{ "id": 7 }`، و200 إذا عُدلت مسودة موجودة أو تكرر الطلب نفسه.
- الكمية والسعر والدفعة الأولى نصوص كما كُتبت، ولو كانت ناقصة أو خاطئة. قواعد الفاتورة تُفحص عند `POST /api/invoices` فقط. ما يُفحص هنا: 200 سلعة على الأكثر وكل سلعة مرة واحدة، و30 حرفًا لكل نص، ووجود الزبون والسلع، وأن المسودة ليست فارغة. الرفض 422 `VALIDATION_FAILED`.
- `requestKey` هو مفتاح النموذج، وتُحفظ به الفاتورة نفسها. لكل نموذج مسودة واحدة وفاتورة واحدة. `POST /api/invoices` بالمفتاح نفسه يحذف المسودة في الـ transaction نفسها، ولا يحتاج رقمها.
- `version` من المسودة المفتوحة، و`null` لنموذج جديد. إذا تغيّرت المسودة بعد فتحها يعود 409 `DRAFT_CHANGED` ولا يُحفظ شيء. إذا كانت فاتورة هذا المفتاح محفوظة يعود 409 `DRAFT_COMPLETED` ورقمها في `detail`.
- `GET /api/invoices/drafts` يعيد `{ id, createdBy, updatedAt, customerName, itemCount, total }`، الأحدث حفظًا أولًا. `total` ‏`null` ما دامت كمية أو سعر غير مكتمل.
- `GET /api/invoices/drafts/{id}` يعيد ما كُتب، ومعه الزبون والسلع كما هي الآن: `active` لكل منها، و`seenPrice` سعر السلعة عند حفظ المسودة، و`listPrice` سعرها الآن.
- مسودة مستخدم آخر تعود 404 `DRAFT_NOT_FOUND` كأنها غير موجودة، إلا لـ ADMIN. المسودة لا تظهر في `GET /api/invoices` ولا في أي رصيد أو تقرير، ولا تُطبع: ليس لها PDF.

البحث داخل الفاتورة لمن يملك إضافة الفواتير، ولو لم يملك مشاهدة الزبائن أو السلع. الرد فيه هذه الحقول فقط:

```json
{ "items": [{ "id": 5, "fullName": "محمد العلي", "phone": "0790000101" }], "page": 0, "size": 20, "total": 1 }
{ "items": [{ "id": 26, "name": "زين ميكس 3.25+3.25", "defaultPrice": "8.520", "active": true }], "page": 0, "size": 20, "total": 1 }
```

- `q` و`barcode` بالقواعد نفسها في `GET /api/customers` و`GET /api/products`.
- الفعال فقط. الاستثناء الوحيد سلعة موقوفة طُلبت بـ `barcode`، وتعود مع `"active": false` لتظهر رسالة أنها موقوفة.
- الزبون الموقوف لفاتورة بتاريخ سابق يبحث عنه ADMIN بـ `GET /api/customers`، وهو مغلق أمام من يملك إضافة الفواتير فقط.
- الزبائن مرتبون بالاسم وليس بالمتبقي، حتى لا يكشف الترتيب من عليه دين أكبر.

قائمة الفواتير، `GET /api/invoices`، تعيد كل الفواتير والديون القديمة، ومنها الملغاة، الأحدث أولًا (`invoiceDate` ثم `invoiceNo`):

```json
{ "items": [{ "id": 12, "invoiceNo": 1036, "type": "SALE", "status": "PARTIALLY_PAID", "customerId": 5, "customerName": "محمد العلي", "invoiceDate": "2026-11-15", "totalAmount": "46.000", "paid": "20.000", "remaining": "26.000", "replacementNo": null }], "page": 0, "size": 20, "total": 1 }
```

- `type` و`status` و`paid` و`remaining` كما في صفحة الفاتورة، ومنها أن المدفوع والمتبقي فارغان (`null`) للملغاة. الشرط والحالة في `invoices/InvoiceStatus` وحده، والمبالغ من `invoice_balances`. الصفحة تعرض للملغاة "0.000" في المدفوع، لأن فاتورة عليها دفعة لا تُلغى (BR-06)، و"لا يُحسب" في المتبقي.
- `replacementNo` رقم الفاتورة البديلة، للملغاة التي أُلغيت بتصحيح، و`null` لغيرها. من `replaces_id` في البديلة.
- الفلاتر اختيارية وتعمل معًا ومع `q`. `status` قيمة واحدة. ‏`period` و`from` و`to` على تاريخ الفاتورة، بقيم التقارير وقواعدها نفسها (`common/Period`): الخادم يحدد "اليوم" في عمّان، و`from` و`to` مع `BETWEEN` فقط ويُهملان دونها. مع `BETWEEN` تاريخ ناقص أو فترة تنتهي قبل بدايتها تعيد 422 مع `errors.from` أو `errors.to`. حالة أو فترة غير معروفة أو تاريخ بصيغة خاطئة يعيد 400.
- `q` حقل واحد، ويكفي أن يطابق واحدًا مما يلي:

| المكتوب | يبحث في |
| --- | --- |
| أي نص | جزء من اسم الزبون، بقواعد `q` العامة |
| أرقام فقط، مثل `1042` | جزء من رقم الفاتورة |
| أرقام فقط، وعددها 4 أو أكثر | جزء من هاتف الزبون أيضًا، لمن يملك مشاهدة الزبائن |
| مبلغ، مثل `90` أو `90.000` أو `1,250.5` | مجموع الفاتورة أو المتبقي عليها، يساويه تمامًا |

- الأرقام العربية والمسافات بين الأرقام مقبولة. الفاصلة العشرية `.` أو `٫`. الفاصلة `,` أو `٬` أو `،` للآلاف فقط، فـ `1,250` تعني 1250. مبلغ فيه فاصلة لا يُبحث عنه في رقم الفاتورة والهاتف.
- الصفر ليس مبلغًا للبحث، لأن المتبقي صفر على كل فاتورة مسددة، ولهذا فلتر الحالة. رقم يبدأ بصفر، مثل `0790`، جزء من هاتف وليس مبلغًا.
- الترتيب مع `q`: الفاتورة التي رقمها هو المكتوب تمامًا، ثم التي مجموعها أو المتبقي عليها يساويه، ثم الباقي. وداخل كل مجموعة الأحدث أولًا.
- الهاتف لا يأتي في الرد أبدًا. من لا يملك مشاهدة الزبائن لا يبحث به، لأن المطابقة تكشف لمن هو الرقم.

صفحة الفاتورة، `GET /api/invoices/{id}`:

```json
{ "id": 12, "invoiceNo": 1036, "type": "SALE", "status": "PARTIALLY_PAID", "customerId": 5, "customerName": "محمد العلي", "invoiceDate": "2026-11-15", "dueDate": null, "notes": null, "totalAmount": "46.000", "paid": "20.000", "remaining": "26.000", "discountTotal": "4.000",
  "items": [{ "id": 31, "productId": 26, "description": "شاحن سريع", "category": "إكسسوارات", "quantity": 2, "unitPrice": "23.000", "listPrice": "25.000", "discount": "2.000", "lineTotal": "46.000" }],
  "payments": [{ "id": 8, "receiptNo": 2094, "paidAt": "2026-12-25", "method": "CASH", "amount": "20.000", "remainingAfter": "26.000", "first": false, "replacesNo": null }],
  "voidedPayments": [{ "id": 7, "receiptNo": 2090, "paidAt": "2026-12-24", "method": "CASH", "amount": "46.000", "reason": "خطأ في المبلغ", "replacementNo": null }],
  "voided": null, "replaces": null }
```

- `status`: ‏`UNPAID` أو `PARTIALLY_PAID` أو `PAID` أو `VOIDED`. الحالة والمدفوع والمتبقي والخصم تُحسب عند القراءة، وكلها من لحظة واحدة.
- `discount` للقطعة الواحدة، من سعري البند المحفوظين (BR-20)، و`null` إذا لم يكن `unitPrice` أقل من `listPrice` أو كان `listPrice` فارغًا. `discountTotal` لكل القطع، و`null` دون خصم.
- `payments` من الأقدم، ودون الملغاة. `amount` هو ما ذهب إلى هذه الفاتورة من الدفعة، و`remainingAfter` المتبقي عليها بعدها. `first` للدفعة الأولى، والطريقة في [database.md](database.md). `replacesNo` رقم الإيصال الملغى الذي صححته هذه الدفعة.
- `voidedPayments` الدفعات الملغاة التي كانت على هذه الفاتورة، من الأقدم. لا تدخل في أي مجموع. `amount` ما كان عليها من الدفعة، و`replacementNo` رقم الإيصال البديل.
- الملغاة: `paid` و`remaining` فارغان، و`voided` فيه `{ "at", "by", "reason", "replacement": { "id", "invoiceNo" } }`، و`replacement` فارغ إذا أُلغيت دون تصحيح. البديلة فيها `replaces` بالشكل `{ "id", "invoiceNo" }` للفاتورة التي حلّت محلها.
- الرصيد الافتتاحي بالشكل نفسه، و`items` فيه قائمة فارغة.
- من لا يملك مشاهدة الدفعات يصله `payments` و`voidedPayments` فارغين (`null`)، ومن لا يملك مشاهدة السلع يصله `category` فارغًا. اسم الزبون والمدفوع والمتبقي جزء من الفاتورة، فتظهر لكل من يشاهدها.
- فاتورة غير موجودة: 404 `INVOICE_NOT_FOUND`.

الطباعة للزبون، `GET /api/invoices/{id}/pdf` و`GET /api/payments/{id}/pdf`:

- الأرقام من ردّي `GET /api/invoices/{id}` و`GET /api/payments/{id}` للمستخدم نفسه، ومن لحظة الإصدار. ما هو `null` لمستخدم لا يظهر في ملفه.
- اسم الملف في `Content-Disposition` مثل `فاتورة-1042-2026-12-26.pdf` و`إيصال-R-2094-2026-12-26.pdf`.
- الملغاة لا تُطبع: 409 `INVOICE_ALREADY_VOIDED` أو `PAYMENT_ALREADY_VOIDED`. غير موجودة: 404. الدور كما في التقارير: 503 `PDF_BUSY`.
- ما يظهر على الورق في [pdf.md](pdf.md).

إلغاء فاتورة، `POST /api/invoices/{id}/void`:

```json
{ "reason": "خطأ في السعر" }
```

- يعيد 200 مع `{ "customerBalance": "40.500" }`، وهو رصيد الزبون بعد الإلغاء، و`null` لمن لا يملك مشاهدة الزبائن. تُكتب أعمدة الإلغاء فقط، ولا يتغير شيء آخر في الفاتورة أو بنودها.
- `reason` إلزامي حتى 300 حرف، وإلا 422 `VALIDATION_FAILED` مع `errors.reason`. القاعدة في `common/VoidReason`، وتكررها الواجهة في `void-reason.ts`.
- عليها دفعات فعالة (BR-06): 422 `INVOICE_HAS_PAYMENTS`، والدفعات في `data.payments` بشكل `payments` في صفحة الفاتورة. من لا يملك مشاهدة الدفعات يصله الرفض دون `data`.
- ملغاة سابقًا: 409 `INVOICE_ALREADY_VOIDED`، ويبقى السبب الأول. لذلك لا يحتاج الإلغاء `requestKey`: تكراره بعد انقطاع لا يلغي مرتين.
- الدين القديم (`OPENING_BALANCE`) يلغيه ADMIN فقط، وغيره 403.

تصحيح فاتورة، `POST /api/invoices/{id}/correct`:

```json
{ "reason": "خطأ في السعر", "replacement": { "requestKey": "6f1d3a52-8c1e-4d0b-a7a5-3f0c9f3f5a11", "customerId": 5, "dueDate": null, "items": [{ "productId": 26, "quantity": 2, "unitPrice": "189.000", "listPrice": "199.000" }], "confirmed": ["PRICE_DIFFERS"] } }
```

- `replacement` بشكل `POST /api/invoices` وقواعده، والرد مثله: 201 للبديلة، و200 لتكرار الطلب نفسه. أسماء الحقول في `errors` هي نفسها أيضًا، ومعها `reason`.
- تُلغى القديمة وتُحفظ البديلة مع `replaces_id` في transaction واحدة، أو لا يتغير شيء.
- البديلة تأخذ تاريخ الفاتورة القديمة، ولا ترسل الواجهة `invoiceDate` مع التصحيح. إرسال التاريخ نفسه مقبول، وتاريخ آخر يعيد 422 مع `errors.invoiceDate`، ولا تُلغى القديمة. إذا كان قبل اليوم فالتصحيح لـ ADMIN فقط (BR-17)، وغيره 403. وصف السلعة وسعرها الأصلي عندها من القديمة إن كانت السلعة فيها، وإلا فـ `listPrice` فارغ.
- سؤال اختلاف السعر (BR-18) لبديلة بتاريخ اليوم فقط، كما في الإنشاء، ولا تُلغى القديمة قبل التأكيد. بديلة بتاريخ سابق لا تُقارن بسعر السلعة الحالي.
- لا تُقبل `firstPayment` مع التصحيح (422). الدفعات الملغاة تُسجل من جديد بعده (BR-07).
- الزبون لا يتغير: زبون آخر يعيد 422 مع `errors.customerId`. الزبون الموقوف يُقبل له تصحيح فاتورة قبل اليوم فقط.
- السلعة الموقوفة مرفوضة ولو كانت في الفاتورة القديمة (BR-13).
- الرفض بسبب الدفعات أو الإلغاء السابق كما في الإلغاء. الدين القديم يعيد 422 `OPENING_BALANCE_NOT_CORRECTABLE`.
- المقارنة عند تكرار `requestKey` تشمل السبب ورقم الفاتورة القديمة. مفتاح فاتورة جديدة لا يصلح لتصحيح، ولا العكس (`REQUEST_KEY_USED`).
- دون `replacement` أو دون `requestKey` يعود 400.

تسجيل دفعة خطوتان بالطلب نفسه: معاينة ثم حفظ. المعاينة، `POST /api/payments/preview`:

```json
{ "requestKey": "0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10", "customerId": 5, "amount": "70.000", "method": "CASH", "paidAt": null, "invoiceIds": null }
```

تعيد 200 مع ما سيحدث لو حُفظت الآن، بالحساب نفسه الذي يستخدمه الحفظ:

```json
{ "customerName": "محمد العلي", "amount": "70.000", "paidAt": "2026-12-26", "balanceBefore": "150.000", "balanceAfter": "80.000",
  "allocations": [{ "invoiceId": 12, "invoiceNo": 1036, "type": "SALE", "amount": "40.000" }, { "invoiceId": 15, "invoiceNo": 1042, "type": "SALE", "amount": "30.000" }],
  "similarPayment": { "receiptNo": 2094, "minutesAgo": 3 } }
```

- لا تحفظ شيئًا، ولا تكتب في سجل العمليات، ولا تقفل شيئًا. ترفض كل ما يرفضه الحفظ وبالردود نفسها.
- `allocations` فارغ (`null`) لمن لا يملك مشاهدة الفواتير. الباقي تعرضه له صفحة الدفعة أصلًا.
- `similarPayment` آخر دفعة غير ملغاة بالمبلغ نفسه للزبون نفسه، مر على إدخالها (`created_at`) 5 دقائق أو أقل (BR-11)، أو `null`. من أي مستخدم وبأي طريقة دفع، ومنها الدفعة الأولى مع فاتورة. لا يُذكر من سجلها. الدفعة الأولى في فاتورة جديدة لا تُسأل عن دفعة قبلها.
- مفتاح محفوظ سابقًا يعيد 409 `REQUEST_KEY_USED` ورقم الإيصال في `detail`، ولو كان المحتوى نفسه.

الحفظ، `POST /api/payments`، هو الطلب نفسه ومعه ما رآه المستخدم في المعاينة:

```json
{ "requestKey": "0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10", "customerId": 5, "amount": "70.000", "method": "CASH", "paidAt": null, "invoiceIds": null,
  "reviewed": { "paidAt": "2026-12-26", "balance": "150.000", "allocations": [{ "invoiceId": 12, "amount": "40.000" }, { "invoiceId": 15, "amount": "30.000" }], "similarReceiptNo": 2094 },
  "confirmed": ["SIMILAR_PAYMENT"] }
```

- بعد قفل الزبون يُحسب كل شيء من جديد ويُقارن بـ `reviewed`: يوم الدفعة، والرصيد قبلها، وحصة كل فاتورة بالترتيب. أي فرق، أو `reviewed` ناقص، يعيد 409 `REVIEW_OUTDATED` ولا يُحفظ شيء. المعاينة الجديدة في `data.preview`، والواجهة تعرضها وتطلب التأكيد من جديد. من لا يملك مشاهدة الفواتير لا تُقارن له الحصص، لأنه لم يرها، ولا يُقال له إنها تغيّرت.
- دفعة مشابهة دون تأكيد تعيد 409 `CONFIRMATION_REQUIRED` مع `SIMILAR_PAYMENT` و`data.preview`. التأكيد لإيصال `similarReceiptNo` فقط: دفعة مشابهة أحدث منه تعيد السؤال.
- الترتيب: الرفض 422 أولًا، ثم `REVIEW_OUTDATED`، ثم الدفعة المشابهة. دفعتان متطابقتان في اللحظة نفسها: تُحفظ واحدة، والثانية يعود لها `REVIEW_OUTDATED` وفيه الرصيد الجديد والدفعة المشابهة معًا.

يعيد 201 مع الإيصال، وهو رد `GET /api/payments/{id}` نفسه:

```json
{ "id": 8, "receiptNo": 2096, "customerId": 5, "customerName": "محمد العلي", "amount": "70.000", "method": "CASH", "paidAt": "2026-12-26", "createdAt": "2026-12-26T09:30:00Z", "createdBy": "سارة", "customerBalance": "80.000",
  "allocations": [{ "invoiceId": 12, "invoiceNo": 1036, "type": "SALE", "amount": "40.000" }, { "invoiceId": 15, "invoiceNo": 1042, "type": "SALE", "amount": "30.000" }],
  "voided": null, "replaces": null }
```

- الخادم يوزع المبلغ من الأقدم: `invoiceDate` ثم `invoiceNo`، والدين القديم في مكانه بتاريخه، دون الفواتير الملغاة والمسددة. مجموع `allocations` يساوي `amount` تمامًا. الخوارزمية في `payments/PaymentDistribution`.
- `customerBalance` رصيد الزبون الآن، وليس وقت الدفعة. `null` لمن لا يملك إضافة الدفعات ولا تعديلها ولا مشاهدة الزبائن. `voided` للدفعة الملغاة: `{ "at", "by", "reason", "replacement" }`. `replacement` للملغاة بتصحيح، و`replaces` في البديلة، بالشكل `{ "id", "receiptNo" }`.
- الزبون الموقوف يدفع مثل غيره، ويبقى موقوفًا.
- `amount` أكبر من صفر بثلاث منازل على الأكثر. أكبر من المتبقي على الزبون يعيد 422 `AMOUNT_EXCEEDS_BALANCE`، والمتبقي في `errors.amount`، ولا يُحفظ شيء. الخادم لا يغيّر المبلغ أبدًا: "سداد كامل" في الواجهة يعبّئ الحقل فقط، ويُرسل المبلغ الظاهر.
- `invoiceIds` أرقام صفوف الفواتير المختارة (BR-19)، و`null` يعني كل المفتوحة. التوزيع على المختارة فقط ومن أقدمها، مهما كان ترتيبها في الطلب. مبلغ أكبر من المتبقي عليها معًا يعيد `AMOUNT_EXCEEDS_BALANCE` ولو كان دين الزبون أكبر.
- تُرفض الدفعة كلها 422 مع `errors.invoiceIds` إذا كانت القائمة فارغة، أو تكررت فيها فاتورة، أو كانت فيها فاتورة ملغاة أو مسددة أو لزبون آخر أو غير موجودة. الفحص بعد قفل الزبون. آخر حالتين لهما الرسالة نفسها، فلا يُعرف منها وجود فاتورة لزبون آخر.
- الاختيار يحتاج صلاحية مشاهدة الفواتير أيضًا، وإلا 403، لأن الرفض يذكر رقم الفاتورة وحالتها.
- `paidAt` اختياري، و`null` يعني اليوم في عمّان عند الحفظ. يوم سابق لـ ADMIN فقط (BR-17)، وغيره 403.
- الرفض 422 `VALIDATION_FAILED` مع `errors` للحقل `customerId` أو `amount` أو `paidAt`. ‏`paidAt` يُرفض في المستقبل، وقبل تاريخ أي فاتورة يصل إليها المبلغ (BR-16). الفاتورة الأحدث لا تُتجاوز، ورقمها وتاريخها في الرسالة.
- طلب دون `requestKey` أو دون `method` معروفة يعيد 400.
- تكرار `requestKey` من المستخدم نفسه وبالمحتوى نفسه يعيد 200 والإيصال الأول دون أي سؤال، ولو انتهى اليوم بينهما. `reviewed` و`confirmed` ليسا من المحتوى. الفواتير المختارة من المحتوى، دون ترتيبها، وتُقرأ من سجل الدفعة لأن `allocations` لا تُظهر مختارة لم يصلها المبلغ. محتوى مختلف أو مستخدم آخر يعيد 409 `REQUEST_KEY_USED`، ورقم الإيصال المحفوظ في `detail`. مفتاح فاتورة أو دين قديم لا يصلح لدفعة، ولا مفتاح دفعة لفاتورة، حتى لو كان للفاتورة دفعة أولى بالمبلغ نفسه.
- دفعة غير موجودة: 404 `PAYMENT_NOT_FOUND`.
- القواعد في `payments/PaymentRules`، وتكررها الواجهة في `payment-rules.ts`.

إلغاء دفعة، `POST /api/payments/{id}/void`:

```json
{ "reason": "خطأ في المبلغ" }
```

- يعيد 200 مع الإيصال ملغى، و`customerBalance` فيه الرصيد بعد الإلغاء. تُكتب أعمدة الإلغاء فقط. يعود المبلغ دينًا على كل فاتورة وصل إليها، ولا يتغير توزيع الدفعات الأخرى.
- `reason` كما في إلغاء الفاتورة. ملغاة سابقًا: 409 `PAYMENT_ALREADY_VOIDED`، ويبقى السبب الأول، فلا يحتاج الإلغاء `requestKey`.
- كل من يملك تعديل الدفعات يلغي دفعة بأي تاريخ، ومنها الدفعة الأولى ودفعة زبون موقوف. بعد إلغاء كل دفعات الفاتورة يمكن إلغاؤها (BR-06).

تصحيح دفعة خطوتان مثل التسجيل: `POST /api/payments/{id}/correct/preview` ثم `POST /api/payments/{id}/correct` مع `reviewed` و`confirmed`:

```json
{ "requestKey": "6f1d3a52-8c1e-4d0b-a7a5-3f0c9f3f5a11", "amount": "5.000", "reason": "خطأ في المبلغ",
  "reviewed": { "paidAt": "2026-12-25", "balance": "150.000", "allocations": [{ "invoiceId": 12, "amount": "5.000" }], "similarReceiptNo": null }, "confirmed": [] }
```

- المعاينة بشكل معاينة الدفعة. `balanceBefore` الرصيد الآن والدفعة الخاطئة محسوبة، و`balanceAfter` بعد التصحيح. الحفظ يعيد 201 مع إيصال البديلة، و200 لتكرار الطلب نفسه.
- تُلغى القديمة وتُحفظ البديلة مع `replaces_id` في transaction واحدة، أو لا يتغير شيء.
- يتغير المبلغ فقط. الزبون والتاريخ وطريقة الدفع من الدفعة القديمة، وليست في الطلب. إذا كان التاريخ قبل اليوم فالتصحيح لـ ADMIN فقط (BR-17)، وغيره 403.
- التوزيع والمتبقي يُحسبان كأن الدفعة القديمة ملغاة. إذا اختار المستخدم فواتيرها (BR-19) تبقى البديلة عليها وحدها، والدفعة الأولى تبقى على فاتورتها. غير ذلك من الأقدم.
- مبلغ أكبر من المتاح: 422 `AMOUNT_EXCEEDS_BALANCE`، والمتاح في `errors.amount`، وتبقى القديمة فعالة. مبلغ يصل إلى فاتورة بعد تاريخ الدفعة (BR-16): 422 `VALIDATION_FAILED` مع `errors.amount`.
- `REVIEW_OUTDATED` والدفعة المشابهة (BR-11) كما في التسجيل. الدفعة التي تُصحح لا تُحسب مشابهة.
- المقارنة عند تكرار `requestKey` تشمل المبلغ والسبب والدفعة القديمة والمستخدم. مفتاح دفعة جديدة لا يصلح لتصحيح، ولا العكس.

زبون الدفعة، لمن يملك إضافة الدفعات ولو لم يملك مشاهدة الزبائن:

```json
{ "items": [{ "id": 5, "fullName": "محمد العلي", "phone": "0790000101" }], "page": 0, "size": 20, "total": 1 }
{ "id": 5, "fullName": "محمد العلي", "remaining": "150.000",
  "invoices": [{ "id": 12, "invoiceNo": 1036, "type": "SALE", "invoiceDate": "2026-11-15", "remaining": "40.000" }] }
```

- البحث بقواعد `GET /api/customers` نفسها، ويعيد من عليه دين فقط، الفعال والموقوف، مرتبين بالاسم ودون المبلغ.
- `invoices` الفواتير والديون القديمة المفتوحة، الأقدم أولًا، ومجموعها `remaining`. `null` لمن لا يملك مشاهدة الفواتير.
- المتبقي في الرد عن زبون واحد، لأن الدفعة لا تُسجل دونه. زبون غير موجود يعيد 404 `CUSTOMER_NOT_FOUND`.

## المتابعة والإدارة

| الطلب | الوصف | الصلاحية | Story |
| --- | --- | --- | --- |
| `GET /api/reports/customers?period=&from=&to=&count=&amount=&basis=&status=&page=&size=` | تقرير الزبائن | REPORTS مشاهدة، وCUSTOMERS مشاهدة | S-34 |
| `GET /api/reports/invoices?period=&from=&to=&customerId=&amount=&basis=&status=&page=&size=` | تقرير الفواتير | REPORTS مشاهدة، وINVOICES مشاهدة | S-34 |
| `GET /api/reports/collection?period=&from=&to=&customerId=&amount=&method=&page=&size=` | تقرير التحصيل | REPORTS مشاهدة، وPAYMENTS مشاهدة | S-34 |
| `GET /api/reports/ageing?customerId=&amount=&page=&size=` | أعمار الديون حتى اليوم | REPORTS مشاهدة، وCUSTOMERS مشاهدة | S-35 |
| `GET /api/reports/customer-details?customerId=&period=&from=&to=&page=&size=` | فواتير زبون واحد مع سلعها ودفعاتها | REPORTS مشاهدة، وCUSTOMERS مشاهدة، وINVOICES مشاهدة | S-35 |
| `GET /api/reports/{type}.pdf` | التقرير نفسه ملف PDF، بالفلاتر نفسها دون `page` و`size` | صلاحيات التقرير نفسه | S-36 |
| `GET /api/audit-logs?q=&userId=&action=&day=&page=&size=` | السجل | AUDIT_LOGS مشاهدة | S-32 |
| `GET /api/audit-logs/users` | أسماء المستخدمين لفلتر السجل | AUDIT_LOGS مشاهدة | S-32 |
| `GET /api/settings` | الإعدادات | ADMIN | S-33 |
| `PUT /api/settings` | تعديل | ADMIN | S-33 |
| `GET /api/brand-names` | أسماء البحث لكل شركة | ADMIN | #84 |
| `PUT /api/brand-names` | تعديلها | ADMIN | #84 |
| `GET /api/backups` | قائمة النسخ وحالتها | ADMIN | S-37 |
| `GET /api/backups/status` | الحالة وحدها، للتحذير في كل صفحة | ADMIN | S-37 |
| `GET /api/checks` | فحص الحسابات اليومي وساعة جهاز المحل، للتحذير في كل صفحة | ADMIN | #147 |
| `POST /api/backups` | نسخة الآن | ADMIN | S-37 |
| `GET /api/backups/{id}/file` | تنزيل | ADMIN | S-37 |
| `GET /api/google-drive` | الربط مع Google Drive وآخر رفع | ADMIN | S-46 |
| `POST /api/google-drive/connection` | بدء الربط، ويعيد الرمز | ADMIN | S-46 |
| `POST /api/google-drive/connection/check` | هل وافق صاحب الحساب؟ | ADMIN | S-46 |
| `POST /api/google-drive/connection/confirm` | حُفظت كلمة السر، ويكتمل الربط | ADMIN | S-46 |
| `DELETE /api/google-drive/connection` | إلغاء ربط لم يكتمل، أو فصل | ADMIN | S-46 |
| `POST /api/google-drive/upload` | رفع أحدث نسخة الآن | ADMIN | S-46 |

التقارير الخمسة بالشكل نفسه، والمحتوى والفلاتر في [reports.md](../02-requirements/reports.md):

```json
{ "filters": ["من 01/11/2026 إلى 30/11/2026", "المتبقي أكثر من 100 د.أ"], "customer": null,
  "totals": { "invoiceCount": 3, "totalAmount": "385.000", "paid": "235.000", "remaining": "150.000" },
  "items": [{ "id": 5, "fullName": "محمد العلي", "phone": "0790000101", "invoiceCount": 3, "totalAmount": "385.000", "paid": "235.000", "remaining": "150.000", "lastPayment": "2026-12-25", "late": false }], "page": 0, "size": 20, "total": 1 }
```

- `totals` للتقرير كله وليس للصفحة، ومن استعلام الأسطر نفسه. `filters` الفلاتر المستخدمة كنص، والفترة أولها (وفي أعمار الديون "حتى اليوم"). الحساب والنص في `reports/ReportSearch` وحده، ومنه تأخذ الشاشة والـ PDF.
- الفواتير: `totals` فيها `{ invoiceCount, totalAmount, discount, paid, remaining }`، والسطر `{ id, invoiceNo, type, invoiceDate, customerId, customerName, discount, totalAmount, paid, remaining }`.
- التحصيل: `totals` فيها `{ amount, cash, cliq, other }`، والسطر `{ id, receiptNo, paidAt, customerId, customerName, invoices, method, amount }`. ‏`invoices` كل ما وُزعت عليه الدفعة من الأقدم، بالشكل `{ id, invoiceNo, type }`.
- أعمار الديون: `totals` فيها `{ upTo30, from31To60, over60, remaining }`، والسطر `{ id, fullName, phone, upTo30, from31To60, over60, remaining, late }`، لكل زبون عليه دين، فعالًا أو موقوفًا. العمر أيام من تاريخ الفاتورة أو الدين القديم حتى اليوم في عمّان، على المتبقي منها فقط: حتى 30، ومن 31 إلى 60، وأكثر من 60. ‏`remaining` من استعلام الصفحة الرئيسية نفسه، والأعمار الثلاثة مجموعها يساويه.
- تفاصيل زبون: `totals` كتقرير الفواتير، والسطر `{ invoice, items, payments }`. ‏`invoice` هو سطر تقرير الفواتير نفسه، و`items` بالشكل `{ id, description, quantity, unitPrice, lineTotal }`، وفارغة `[]` للدين القديم. `payments` بالشكل `{ id, receiptNo, method, paidAt, amount }` من الأقدم، و`amount` حصة هذه الفاتورة من الدفعة، فالدفعة على أكثر من فاتورة تظهر تحت كل واحدة بحصتها. ‏`payments` فارغة (`null`) لمن لا يملك مشاهدة الدفعات. `customerId` إلزامي (422)، ويقبل الزبون الموقوف.
- الدين القديم سطر في تقرير الفواتير مع `type: "OPENING_BALANCE"`. يدخل في المبالغ ولا يدخل في `invoiceCount` (BR-25)، فمجموع المتبقي في تقارير الزبائن والفواتير وأعمار الديون دون فلاتر يساوي `totals.debt` في `GET /api/debtors`.
- `period`: ‏`ALL` (الافتراضي) أو `TODAY` أو `MONTH` أو `YEAR` أو `BETWEEN`. الخادم يحدد "اليوم" في عمّان. `from` و`to` مع `BETWEEN` فقط، والطرفان مشمولان (BR-22).
- `count` و`amount` تعني أكثر من القيمة تمامًا (BR-23)، والفارغ يعني بلا حد. `amount` في الزبائن والفواتير على `basis`: ‏`REMAINING` (الافتراضي) أو `TOTAL`، وفي التحصيل على قيمة الدفعة، وفي أعمار الديون على المتبقي كله. في تقرير الزبائن تُقاس على مجموع الزبون في الفترة.
- `status`: ‏`OPEN` عليها متبقٍ، و`LATE` عليها متبقٍ والزبون متأخر حسب BR-21، و`DISCOUNTED` فيها خصم حسب BR-20. `method`: ‏`CASH` أو `CLIQ` أو `OTHER`.
- `late` و`lastPayment` للزبون الآن، مهما كانت الفترة. `lastPayment` فارغ (`null`) لمن لم يدفع، ولمن لا يملك مشاهدة الدفعات.
- الـ PDF فيه كل الأسطر، والدفعات مخفية فيه عمن لا يراها في الشاشة. اسم الملف في `Content-Disposition` مثل `تقرير-الزبائن-2026-12-25.pdf`. الرفض 422 `REPORT_EMPTY` بلا نتائج، و422 `REPORT_TOO_LONG` فوق 5,000 سطر، و503 `PDF_BUSY` إذا طال انتظار ملف آخر. التفاصيل في [pdf.md](pdf.md).
- `customerId` يحتاج CUSTOMERS مشاهدة أيضًا، وإلا 403، لأن `customer` في الرد فيه `{ id, fullName, phone }`.
- الرفض 422 `VALIDATION_FAILED` مع `errors` للحقل `from` أو `to` أو `count` أو `amount` أو `customerId`. قيمة غير معروفة في اختيار، أو تاريخ بصيغة خاطئة، تعيد 400. فلتر ليس في التقرير يُهمل.

`GET /api/audit-logs` يعيد صفحة من السجل، الأحدث أولًا. للقراءة فقط: لا نقطة تضيف إليه أو تغيّره (BR-12).

```json
{ "id": 91, "createdAt": "2026-12-25T11:10:00Z", "user": { "id": 1, "fullName": "صاحب المحل" }, "action": "UPDATE", "entityType": "PRODUCT", "entityId": 7,
  "subject": { "number": null, "name": "شاحن سريع", "username": null, "invoiceType": null },
  "oldValues": { "defaultPrice": "23.000" }, "newValues": { "defaultPrice": "25.000" } }
```

- الفلاتر كلها اختيارية وتعمل معًا، والفارغ يعني الكل. `action` من [audit.md](audit.md)، وقيمة غير معروفة فيه أو يوم غير صحيح يعيدان 400.
- `day` يوم واحد بتوقيت `Asia/Amman`، من منتصف الليل إلى منتصف الليل.
- `q` جزء من رقم الفاتورة أو الإيصال (`2094` أو `R-2094`)، أو اسم الزبون أو السلعة أو التصنيف أو المستخدم. يبحث في الاسم الحالي وفي الأسماء داخل القيم، فيجد الاسم القديم أيضًا. لا يبحث في المبالغ والهواتف والتواريخ.
- `subject` ما تخصه العملية باسمه الحالي، لأن سطر تغيير السعر مثلًا ليس فيه اسم السلعة. `number` لرقم الفاتورة أو الإيصال، و`name` معه اسم الزبون. التصنيف المحذوف يأخذ اسمه من سطر حذفه.
- `user` فارغ (`null`) عندما لا يوجد مستخدم داخل. `oldValues` و`newValues` كما في [audit.md](audit.md)، ودون أي كلمة سر أو hash حتى لو وُجد في السطر.
- مستخدم CUSTOM لا تصله أسطر قسم لا يملك مشاهدته: الزبائن، والسلع والتصنيفات، والفواتير، والدفعات. باقي الأسطر، ومنها المستخدمون والدخول، تظهر لكل من يملك السجل.
- `GET /api/audit-logs/users` يعيد `[{ "id", "fullName" }]` لكل المستخدمين، ومنهم الموقوف. قائمة `GET /api/users` تبقى لـ ADMIN.

`GET /api/brand-names` يعيد كل شركة لها سلع، بترتيب أسمائها، ثم الشركات التي بقيت لها أسماء دون سلع:

```json
[{ "brand": "Samsung", "names": "سامسونج، جالكسي", "version": 1, "used": true }, { "brand": "OnePlus", "names": "", "version": 0, "used": true }]
```

- `samsung` و`Samsung` شركة واحدة، وتظهر بالكتابة الأكثر استخدامًا في سلعها. شركة جديدة في سلعة تظهر وحدها، و`version` لها 0.
- شركة لم تعد لها سلع تظهر و`used` فيها `false` ما دامت لها أسماء. لا تُحذف أسماؤها وحدها، وتعمل من جديد إذا عادت الشركة. مسحها يزيلها من القائمة.
- `PUT` يستقبل `{ "brands": [{ "brand", "names", "version" }] }` للشركات التي تغيّرت فقط، ويحفظها كلها أو لا شيء، ويعيد 200 والقائمة كما حُفظت.
- `names` نص بين أسمائه فاصلة (`،` أو `,` أو `؛` أو `;`)، والفارغ يمسحها. المكرر حسب قاعدة البحث، مثل `ابل، أبل`، يُحفظ مرة واحدة. الاسم الواحد مسموح لأكثر من شركة، والبحث به يجدها كلها.
- حتى 10 أسماء لكل شركة، وكل اسم 50 حرفًا. الرفض 422 `VALIDATION_FAILED` مع `errors["brands[0].names"]`، والرقم هو ترتيب الشركة في الطلب.
- `version` من القائمة التي رآها المستخدم. إذا تغيّرت الأسماء بعدها، أو لم تعد الشركة موجودة، يعود 409 `BRAND_NAMES_CHANGED` ولا يُحفظ شيء. دون `version` يعود 400.

`GET /api/settings` يعيد بيانات المحل ومدة التأخير وإعدادات النسخ:

```json
{ "shopName": "الجزيرة موبيل", "shopPhone": null, "shopAddress": null, "lateDays": 30, "backupTime": "23:00", "backupKeep": 30, "updatedAt": "2026-12-25T09:30:00.123456Z" }
```

- `PUT` يستقبل الشكل نفسه ويستبدل كل الحقول، ويعيد 200 والإعدادات كما حُفظت. الصفحة فيها نموذجان، وكل واحد يرسل حقول الآخر كما حُفظت آخر مرة.
- `shopName` إلزامي حتى 100 حرف. `shopAddress` اختياري حتى 200 حرف. `shopPhone` اختياري، من 9 أو 10 أرقام تبدأ بصفر، فيُقبل الهاتف الأرضي. `lateDays` عدد صحيح أكبر من صفر، ويُقبل نصًا، والكسر يُرفض ولا يُقرّب، و`backupKeep` مثله. `backupTime` بشكل `HH:mm`. القواعد في `settings/SettingsRules`، وتكررها الواجهة في `settings-rules.ts`.
- `updatedAt` هو وقت الإعدادات التي رآها المستخدم، ويُرسل كما وصل. إذا حفظ مستخدم آخر بعدها يعود 409 `SETTINGS_CHANGED` ولا يُحفظ شيء، حتى لا تعود قيمه القديمة دون علم أحد. دون `updatedAt` يعود 400.
- حفظ لا يغيّر شيئًا يعيد 200 دائمًا، ولا يُسجل ولا يغيّر `updatedAt`. لذلك تكرار الطلب بعد انقطاع آمن.

`GET /api/checks` (#147):

```json
{ "books": { "checkedAt": "2026-12-27T06:00:00Z", "failed": false,
             "differences": [{ "kind": "PAYMENT_ALLOCATIONS", "count": 1, "first": [{ "id": 8, "number": 1003, "customerId": 5, "customerName": "محمد العلي" }] }] },
  "clock": { "now": "2026-12-27T09:00:00Z", "lastOperationAt": "2026-12-27T08:59:00Z", "behind": false } }
```

- الفحص قراءة فقط: لا يصلح شيئًا، ولا يأخذ قفلًا ينتظره بيع. يعمل مرة كل يوم بتوقيت `Asia/Amman`، تلقائيًا أو مع أول طلب من ADMIN في اليوم. النتيجة في الذاكرة، فتُحسب من جديد بعد إعادة التشغيل. إذا فشل أو وجد فرقًا يُعاد بعد دقيقة.
- `failed` تعني أن الفحص لم يكتمل (خطأ، أو تجاوز مهلة 20 ثانية)، ولا تعني أن المبالغ سليمة.
- `first` أقدم 10، و`count` العدد كله. `number` رقم الفاتورة أو الإيصال، و`null` للزبون.

| `kind` | الفرق |
| --- | --- |
| `INVOICE_ITEMS` | مجموع فاتورة بيع لا يساوي سلعها، ولو كانت ملغاة |
| `PAYMENT_ALLOCATIONS` | توزيع دفعة لا يساوي مبلغها، ولو كانت ملغاة (BR-03) |
| `INVOICE_OVERPAID` | المدفوع أكبر من مجموع الفاتورة (BR-04) |
| `PAYMENT_ON_VOIDED_INVOICE` | دفعة فعالة موزعة على فاتورة ملغاة (BR-06) |
| `PAYMENT_OF_OTHER_CUSTOMER` | دفعة موزعة على فاتورة زبون آخر (BR-03) |
| `CUSTOMER_BALANCE` | فواتير الزبون ناقص دفعاته (BR-01) لا يساوي مجموع المتبقي على فواتيره |

- `behind`: الساعة الآن أقدم من آخر عملية في سجل العمليات بأكثر من 5 دقائق. تاريخ الفاتورة أو الدفعة قد يكون في الماضي (BR-15)، فلا يدخل في هذا.
- الواجهة تقارن `now` بساعة الجهاز الذي يعرض الصفحة، وتحذر إذا زاد الفرق على 10 دقائق، دون أن تحدد أي الساعتين خطأ.

`GET /api/backups` يعيد النسخ، الأحدث أولًا. الاستعادة ليس لها نقطة، وأثناءها يعيد كل طلب غير `GET` و`HEAD` إلى أي نقطة 503 `RESTORING` ولا يُحفظ شيء. `GET /api/backups/status` يعيد `status` وحده:

```json
{ "status": { "lastSuccessAt": "2026-12-25T20:00:00Z", "problem": "LAST_FAILED", "reason": "القرص ممتلئ" },
  "backups": [{ "id": 12, "createdAt": "2026-12-26T20:00:00Z", "kind": "AUTO", "status": "FAILED", "sizeBytes": null, "error": "القرص ممتلئ" }] }
```

- `kind`: ‏`AUTO` أو `MANUAL`. `status`: ‏`RUNNING` أو `DONE` أو `FAILED` أو `DAMAGED`، والأخيرة نسخة نجحت ثم نقص ملفها أو اختفى. النسخ الفاشلة تظهر 30 يومًا.
- `problem`: ‏`null` أو `LAST_FAILED` أو `TOO_OLD` أو `NOT_COPIED` أو `DRIVE_ENDED` أو `DRIVE_FULL` أو `DRIVE_LATE`. واحد فقط في كل رد، والمعنى في [backup.md](backup.md).
- `POST /api/backups` ينتظر حتى تكتمل النسخة، ويعيد 201 وشكل `GET` نفسه. أثناء نسخة أخرى 409 `BACKUP_RUNNING`. إذا فشلت 500 `BACKUP_FAILED` والسبب في `detail`. لا يحتاج `requestKey`، لأن نسخة زائدة لا تضر.
- `GET /api/backups/{id}/file` يفحص الملف كاملًا ثم يرسله، مع `Cache-Control: no-store`. رقم غير موجود 404 `BACKUP_NOT_FOUND`، وملف ناقص أو مفقود 409 `BACKUP_DAMAGED`. الواجهة ترسل `HEAD` أولًا لتعرض الخطأ في الصفحة.

كل طلبات `/api/google-drive` تعيد الشكل نفسه:

```json
{ "state": "CONNECTED", "account": "shop@example.com", "connectedAt": "2026-12-26T20:00:00Z",
  "uploadedAt": "2026-12-26T20:01:00Z", "uploadedBackupAt": "2026-12-26T20:00:00Z", "uploading": false,
  "problem": null, "failure": null, "code": null, "password": null }
```

- `state`: ‏`NONE`، ثم `CODE` ومعها `code` ‏(`userCode` و`address` و`expiresAt`)، ثم `PASSWORD`، ثم `CONNECTED`. الربط الذي لم يكتمل يراه من بدأه فقط، ويضيع مع إعادة تشغيل النظام.
- `problem` أحد `DRIVE_ENDED` و`DRIVE_FULL` و`DRIVE_LATE`. ‏`failure` سبب فشل آخر رفع بالعربية، ولو كان مبكرًا على التحذير.
- `connection` يستقبل `clientId` و`clientSecret`، أو `{}` للربط من جديد بالمحفوظين. الخطأ في شكلهما 422 `VALIDATION_FAILED`، ورفض Google لهما 409 `GOOGLE_CLIENT_REFUSED`.
- `check` يسأل Google مرة واحدة. قبل الموافقة يعيد 200 و`state` تبقى `CODE`. `password` تأتي في هذا الرد وحده وفي أول ربط فقط، ولا تعود في أي رد بعده. الربط من جديد يكتمل هنا بكلمة السر السابقة.
- الرفض 409: ‏`GOOGLE_REFUSED` (رفض صاحب الحساب أو لم يسمح بالملفات)، و`GOOGLE_CODE_OVER` (انتهى الرمز أو بدأ غيره)، و`GOOGLE_DRIVE_OFF` (الـ Drive API غير مفعلة). إذا لم ترد Google ‏502 `GOOGLE_UNAVAILABLE`، ويمكن إعادة `check` بالرمز نفسه.
- `upload` يرد عند انتهاء الرفع، أو بعد دقيقة و`uploading` فيها `true` والرفع مستمر. فشل الرفع يعود 200 مع `failure`. دون ربط 409 `GOOGLE_NOT_CONNECTED`، ودون نسخة ناجحة 409 `NO_BACKUP`.
- لا يعيد أي رد الـ client secret أو إذن Google أو مفتاح التشفير.
