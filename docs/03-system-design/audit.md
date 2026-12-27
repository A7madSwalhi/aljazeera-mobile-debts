# خدمة سجل العمليات

`AuditService` في حزمة `audit` هي الطريق الوحيد للكتابة في `audit_logs`. كل story تغيّر بيانات تستدعيها داخل الـ transaction نفسها.

## الاستدعاء

```java
@Transactional
public void changePrice(Long actorId, Long productId, BigDecimal newPrice) {
  Product product = ...;
  AuditValues before = AuditValues.of("defaultPrice", product.getDefaultPrice());
  // التعديل
  auditService.record(
      AuditActor.user(actorId),
      AuditAction.UPDATE,
      AuditEntityType.PRODUCT,
      productId,
      before,
      AuditValues.of("defaultPrice", newPrice));
}
```

- خذ قيم `before` قبل التعديل. أسماء الحقول camelCase مثل الـ API، ويترجمها S-32 إلى العربية.
- مرّر كل الحقول القابلة للتعديل، والخدمة تحفظ ما تغيّر منها فقط. `with(field, value)` يضيف حقلًا ويقبل `null`.
- الإضافة: `before` هو `AuditValues.none()`. الحذف: `after` هو `AuditValues.none()`.
- الإلغاء والتصحيح: السبب والبديل يُكتبان في `after`.
- `UPDATE` لم يغيّر شيئًا لا يُسجل. باقي العمليات تُسجل دائمًا، ولو دون قيم.

## ما تضمنه الخدمة

- ترفض العمل دون transaction مفتوحة (`MANDATORY`). إذا فشلت كتابة السجل يُلغى التغيير، حتى لو أخفى الكود الخطأ.
- المبلغ (`BigDecimal`) يُحفظ نصًا بثلاث منازل، و`5` تساوي `5.000`. أكثر من ثلاث منازل يُرفض.
- الأنواع المقبولة: نص، وboolean، وعدد صحيح، و`BigDecimal`، وenum، وUUID، و`LocalDate` و`LocalTime` و`Instant`، وقائمة أو map أو `AuditValues` منها. غير ذلك يُرفض، ومنه double وأي entity كاملة.
- في الـ map المتداخلة تُحفظ الحقول المتغيرة فقط. القائمة تُحفظ كاملة إذا تغيّر أي عنصر فيها.
- أي حقل يدل اسمه على كلمة سر أو hash أو token أو جلسة أو cookie يُحذف، على أي عمق، إلا إذا كانت قيمته boolean مثل `mustChangePassword`. وأي نص فيه BCrypt hash يُحذف مهما كان اسمه.

الخدمة لا تستطيع معرفة كلمة سر مكتوبة كنص عادي في حقل باسم بريء مثل `notes`، فلا تمرّرها.

## من قام بالعملية

| الحالة | القيمة |
| --- | --- |
| مستخدم داخل، أو دخول ناجح أو فاشل أو قفل لحساب موجود | `AuditActor.user(id)` |
| دخول باسم غير موجود، والإعداد الأول، وأمر `reset-admin`، والنسخ التلقائي، وحذف النسخ القديمة، والاستعادة | `AuditActor.none()` |

الخدمة لا تعرف Spring Security. خذ الـ id في الـ controller من `@AuthenticationPrincipal CurrentUser user` ومرّره. الدخول الفاشل يُسجل ثم تنتهي الـ transaction بـ commit، ويُرمى الخطأ بعدها.

- تغيير صورة السلعة أو إزالتها `UPDATE` وفيه `image` فقط: اسم الملف قبل وبعد، و`null` يعني دون صورة. الملف القديم نفسه يُحذف.
- إنشاء فاتورة `CREATE` وفيه `invoiceNo` و`type` و`customerId` و`customerName` و`invoiceDate` و`dueDate` و`totalAmount` و`items`. كل سطر في `items` فيه `productId` و`description` و`quantity` و`unitPrice` و`listPrice` و`lineTotal`، فيظهر سعر البيع والسعر الأصلي معًا. في فاتورة بتاريخ سابق `listPrice` فارغ، ووقت السجل هو وقت الإدخال. إعادة الطلب بالمفتاح نفسه لا تُسجل.
- الدين القديم `CREATE` على `INVOICE` وفيه `type` بقيمة `OPENING_BALANCE`، و`invoiceNo` و`customerId` و`customerName` و`invoiceDate` و`totalAmount` و`notes`، ودون `dueDate` و`items`. مع زبون جديد يُسجل سطران: الزبون ثم الدين.
- تسجيل دفعة `CREATE` وفيه `receiptNo` و`customerId` و`customerName` و`amount` و`method` و`paidAt` و`allocations`. كل سطر في `allocations` فيه `invoiceId` و`invoiceNo` و`amount`. إذا اختار المستخدم الفواتير (BR-19) فمعها `chosenInvoices`، وفي كل سطر `invoiceId` و`invoiceNo`. لا تغيّر اسمه: تكرار `requestKey` يُقارن به. الدفعة الأولى لها سجلها هذا بعد سجل فاتورتها.
- المسودة `INVOICE_DRAFT`: ‏`CREATE` و`UPDATE` و`DELETE` وفيها `customerId` و`customerName` و`invoiceDate` و`dueDate` و`firstPayment` و`items`، والمبالغ نص كما كُتبت. عند حفظ فاتورتها يُسجل `DELETE` ومعه `invoiceNo`. إذا فعلها ADMIN بمسودة غيره فمعها `ownerName`. أسطرها يراها من قام بها وADMIN فقط، لأن كل مستخدم يرى مسوداته فقط.
- إلغاء فاتورة أو دين قديم `VOID` وفيه `status` من `UNPAID` إلى `VOIDED`، و`remaining` من المجموع إلى `null`، و`reason`.
- تصحيح فاتورة يكتب سطرين. `CORRECT` على القديمة، وفيه ما تغيّر من حقول الفاتورة وبنودها قبل وبعد، و`replacementId` و`replacementNo` و`reason`. ثم `CREATE` على البديلة كأي فاتورة، ومعه `replacesId` و`replacesNo`.
- إلغاء دفعة `VOID` وفيه `status` من `ACTIVE` إلى `VOIDED`، و`amount` من قيمتها إلى `null`، و`reason`.
- تصحيح دفعة يكتب سطرين مثل الفاتورة: `CORRECT` على القديمة وفيه `amount` و`allocations` قبل وبعد، و`replacementId` و`replacementNo` و`reason`، و`CREATE` على البديلة ومعه `replacesId` و`replacesNo`. إذا كانت البديلة محصورة بفواتير القديمة، ومنها فاتورة الدفعة الأولى، فهي في `chosenInvoices`.
- أسماء الشركة `UPDATE` على `BRAND`، وفيه `searchNames` فقط قبل وبعد، و`null` يعني دون أسماء. أول أسماء لشركة `UPDATE` أيضًا. يراها من يملك مشاهدة السلع.
- `LOGIN` و`LOGIN_FAILED` دون قيم. المحاولة أثناء القفل أو لمستخدم موقوف تُسجل `LOGIN_FAILED` أيضًا.
- تعديل مستخدم يُسجل `UPDATE` وفيه `username` و`fullName` و`role` و`permissions`، والمتغير منها فقط. كلمة السر المؤقتة تُسجل وحدها `PASSWORD_CHANGE`، ويظهر أن ADMIN عيّنها لأن من قام بالعملية ليس صاحب الحساب.
- تعديل الإعدادات `UPDATE` على الصف 1، وفيه المتغير فقط من `shopName` و`shopPhone` و`shopAddress` و`lateDays` و`backupTime` و`backupKeep`.
- نسخة احتياطية ناجحة `CREATE` وفيه `fileName` و`kind`، وحذف نسخة قديمة `DELETE` بالحقلين نفسيهما ودون مستخدم. النسخة الفاشلة في جدول `backups` فقط، والتنزيل لا يُسجل.
- استعادة نسخة `RESTORE` دون مستخدم، وفيه `fileName` و`backupCreatedAt` و`previousFileName`، وهو ملف البيانات التي استُبدلت. يكتبه `RestoreService` بـ SQL مباشرة في القاعدة المستعادة قبل أن تصبح الحالية، لأن `AuditService` يكتب في الحالية فقط.
- ربط Google Drive `CONNECT` على `GOOGLE_DRIVE` وفيه `googleAccount`، ومنه تجديد الربط. الفصل `DISCONNECT` والحساب في القيم القديمة. دون `entity_id`، لأن الربط ليس صفًا في القاعدة. لا يُكتب الإذن ولا كلمة سر التشفير، ولا يُسجل رمز لم يكتمل ربطه. هذه الأسطر يراها ADMIN فقط، لأن فيها بريد صاحب المحل. قرار صاحب المشروع في 27/12/2026.
- المحاولة الخامسة تُسجل `LOGIN_FAILED` ثم `LOCK` مع `lockedUntil`.
- كلمة السر الحالية الخاطئة في صفحة تغييرها لا تُسجل وحدها، لأنها ليست دخولًا. إذا قفلت الحساب يُسجل `LOCK` فقط، فقد يظهر القفل وقبله أقل من خمس `LOGIN_FAILED`.
- الدخول باسم غير موجود يُسجل دون الاسم المكتوب ودون `entity_id`، لأن البعض يكتب كلمة سره في خانة الاسم بالخطأ.

## العمليات (`AuditAction`)

| القيمة | المعنى | تُستخدم مع |
| --- | --- | --- |
| CREATE | إضافة | كل الأنواع عدا SETTINGS وBRAND وGOOGLE_DRIVE |
| UPDATE | تعديل، ومنه السعر والصورة والدور والصلاحيات | CUSTOMER, CATEGORY, PRODUCT, BRAND, INVOICE_DRAFT, USER, SETTINGS |
| DEACTIVATE | إيقاف | CUSTOMER, PRODUCT, USER |
| ACTIVATE | إعادة تفعيل | CUSTOMER, PRODUCT, USER |
| DELETE | حذف تصنيف فارغ أو نسخة احتياطية قديمة أو مسودة | CATEGORY, BACKUP, INVOICE_DRAFT |
| VOID | إلغاء | INVOICE, PAYMENT |
| CORRECT | تصحيح، ويُسجل على العملية القديمة | INVOICE, PAYMENT |
| LOGIN | دخول ناجح | USER |
| LOGIN_FAILED | دخول فاشل | USER |
| LOCK | قفل الحساب | USER |
| PASSWORD_CHANGE | تغيير كلمة السر أو تعيين كلمة مؤقتة | USER |
| RESTORE | استعادة نسخة | BACKUP |
| CONNECT | ربط، أو ربط من جديد | GOOGLE_DRIVE |
| DISCONNECT | فصل | GOOGLE_DRIVE |

## الأنواع (`AuditEntityType`)

CUSTOMER وCATEGORY وPRODUCT وBRAND وINVOICE وINVOICE_DRAFT وPAYMENT وUSER وSETTINGS وBACKUP وGOOGLE_DRIVE. الرصيد الافتتاحي نوعه INVOICE، ويميّزه الحقل `type`.

القيم مخزنة كنص في سجل لا يُعدّل، فلا يُغيّر اسم قيمة مستخدمة. قيمة جديدة تُضاف في الـ enum وفي هذا الملف.

## الوقت

`Clock` واحد في `common/ClockConfiguration` بتوقيت `Asia/Amman`. احقنه في أي خدمة: `LocalDate.now(clock)` هو "اليوم"، و`clock.instant()` لوقت الإنشاء. دقته ميكروثانية مثل PostgreSQL، فالوقت في رد الحفظ هو نفسه عند قراءته لاحقًا. لا تستخدم `Instant.now()` أو `LocalDate.now()` دون `clock`. في الاختبار:

```java
@TestBean private Clock clock;

static Clock clock() {
  return Clock.fixed(Instant.parse("2026-12-25T09:30:00Z"), ClockConfiguration.ZONE);
}
```

## القراءة والعرض

- `AuditLogSearch` يقرأ السجل لصفحته، والعقد في [api.md](api.md). هو SQL مباشر لأن القيم JSON، وحتى لا تعتمد حزمة `audit` على الحزم التي تكتب فيها.
- الأسماء العربية للعمليات والحقول وترتيب ظهورها في `frontend/src/audit-log.ts`. **story تضيف حقلًا أو عملية تضيف اسمها هناك.** ما ليس له اسم يظهر كما هو مخزن ولا يعطل الصفحة.
- أرقام الصفوف مثل `customerId` لا تظهر، لأن الاسم أو الرقم المعروف بجانبها. اسم ملف الصورة لا يظهر، بل وجودها فقط.
- حقل جديد فيه اسم أو رقم فاتورة أو إيصال يُضاف أيضًا إلى `SEARCHED_FIELDS` في `AuditLogSearch` حتى يجده البحث.
- البحث يقرأ كل الأسطر التي تتركها الفلاتر، دون فهرس خاص. مع 200,000 سطر و50,000 فاتورة و40,000 دفعة يأخذ نحو 0.7 ثانية، والصفحات والفلاتر دون بحث نحو 0.1 ثانية. إذا كبر السجل أكثر، الحل عمود محسوب للنص الذي يُبحث فيه.
