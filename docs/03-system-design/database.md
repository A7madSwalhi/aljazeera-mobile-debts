# قاعدة البيانات

الـ migrations في `backend/src/main/resources/db/migration`: `V1` إلى `V7`، ويشغّلها Flyway عند تشغيل التطبيق. فحص القيود في `database/checks.sql`، ويعمل ضمن اختبارات الـ backend وفي الـ pipeline.

```mermaid
erDiagram
  categories ||--o{ products : ""
  customers ||--o{ invoices : ""
  customers ||--o{ payments : ""
  users ||--o{ invoices : ""
  users ||--o{ payments : ""
  users ||--o{ audit_logs : ""
  users ||--o{ invoice_drafts : ""
  users ||--o{ user_permissions : ""
  users ||--o{ backups : ""
  invoices ||--o{ invoice_items : ""
  products ||--o{ invoice_items : ""
  payments ||--o{ payment_allocations : ""
  invoices ||--o{ payment_allocations : ""
  users {
    bigint id PK
    varchar username UK
    varchar password_hash
    varchar full_name
    varchar role
    boolean is_active
    boolean must_change_password
    integer failed_attempts
    timestamptz locked_until
    timestamptz created_at
    timestamptz updated_at
  }
  user_permissions {
    bigint id PK
    bigint user_id FK
    varchar resource
    boolean can_view
    boolean can_create
    boolean can_edit
  }
  customers {
    bigint id PK
    varchar full_name
    varchar phone
    varchar address
    varchar notes
    boolean is_active
    timestamptz created_at
    timestamptz updated_at
  }
  categories {
    bigint id PK
    varchar name UK
    boolean is_card
    timestamptz updated_at
  }
  products {
    bigint id PK
    bigint category_id FK
    varchar name UK
    varchar brand
    varchar barcode UK
    numeric face_value
    numeric default_price
    varchar image_path
    boolean is_active
    timestamptz created_at
    timestamptz updated_at
  }
  brand_names {
    bigint id PK
    varchar brand UK
    varchar names
    integer version
  }
  invoices {
    bigint id PK
    bigint invoice_no UK
    uuid request_key UK
    bigint customer_id FK
    varchar type
    date invoice_date
    date due_date
    numeric total_amount
    varchar notes
    bigint created_by FK
    timestamptz created_at
    timestamptz voided_at
    bigint voided_by FK
    varchar void_reason
    bigint replaces_id FK
  }
  invoice_items {
    bigint id PK
    bigint invoice_id FK
    bigint product_id FK
    varchar description
    varchar serial_no
    integer quantity
    numeric unit_price
    numeric list_price
    numeric line_total
  }
  invoice_drafts {
    bigint id PK
    uuid request_key UK
    jsonb content
    integer version
    bigint created_by FK
    timestamptz created_at
    timestamptz updated_at
  }
  payments {
    bigint id PK
    bigint receipt_no UK
    uuid request_key UK
    bigint customer_id FK
    numeric amount
    varchar method
    date paid_at
    varchar notes
    bigint created_by FK
    timestamptz created_at
    timestamptz voided_at
    bigint voided_by FK
    varchar void_reason
    bigint replaces_id FK
  }
  payment_allocations {
    bigint id PK
    bigint payment_id FK
    bigint invoice_id FK
    numeric amount
  }
  audit_logs {
    bigint id PK
    bigint user_id FK
    varchar action
    varchar entity_type
    bigint entity_id
    jsonb old_values
    jsonb new_values
    timestamptz created_at
  }
  settings {
    smallint id PK
    varchar shop_name
    varchar shop_phone
    varchar shop_address
    integer late_days
    time backup_time
    integer backup_keep
    timestamptz updated_at
  }
  backups {
    bigint id PK
    varchar file_name
    varchar kind
    varchar status
    bigint size_bytes
    varchar error
    bigint created_by FK
    timestamptz created_at
  }
```

العمود `voided_by` في invoices وpayments يشير أيضًا إلى users، وهو غير مرسوم لتبقى الرسمة واضحة.

## دور كل جدول

| الجدول | الدور |
| --- | --- |
| users | حسابات المستخدمين ودور كل واحد منهم |
| customers | الزبائن. يُوقف الزبون ولا يُحذف. الموقوف قد يكون عليه رصيد من دين قديم أُضيف بعد إيقافه (قرار صاحب المشروع، 2026-12-26) |
| categories | تصنيفات السلع |
| products | السلع وسعرها الافتراضي الحالي |
| brand_names | أسماء البحث لكل شركة (FR-24). دون مفتاح خارجي، لأن الشركة نص في `products`. لا تُحذف إذا لم تعد للشركة سلع |
| invoices | رأس الفاتورة، أو الرصيد الافتتاحي لدين قديم |
| invoice_items | سلع الفاتورة بسعرها ووصفها وقت البيع |
| invoice_drafts | فواتير لم تكتمل (BR-26). ليست ديونًا، ولا يقرأها أي رصيد أو تقرير. تُحذف عند حفظ فاتورتها |
| payments | كل مبلغ استلمه المحل، ومنه الدفعة الأولى |
| payment_allocations | كم ذهب من كل دفعة إلى كل فاتورة |
| audit_logs | كل تغيير في النظام: من ومتى والقيم قبله وبعده. إضافة فقط، دون تعديل أو حذف |
| user_permissions | صلاحيات مستخدم CUSTOM في كل قسم |
| settings | صف واحد: بيانات المحل، مدة التأخير، إعدادات النسخ |
| backups | سجل النسخ الاحتياطية وحالتها |
| SPRING_SESSION وملحقه | جلسات الدخول، يديرها Spring Session |

## الأعمدة المهمة

المفاتيح الأساسية أرقام متسلسلة، والمبالغ كلها decimal(12,3).

| العمود | النوع | القيد أو المعنى |
| --- | --- | --- |
| customers.phone | varchar(20) | إلزامي ومفهرس، وليس فريدًا لأن العائلة قد تتشارك رقمًا |
| products.barcode | varchar(50) | اختياري، وفريد إن وُجد |
| brand_names.brand | varchar(50) | فريد دون تمييز حالة الأحرف. يقابل `products.brand` بـ `lower()` |
| brand_names.names | varchar(518) | الأسماء وبينها `، `. البحث يعتمد على الفراغ قبل كل اسم. فارغ = لا أسماء |
| brand_names.version | integer | يزيد مع كل تعديل، فلا يمحو مستخدم ما حفظه غيره |
| products.default_price | decimal(12,3) | ≥ 0 |
| invoices.type | varchar(20) | SALE أو OPENING_BALANCE |
| invoices.total_amount | decimal(12,3) | > 0، ويساوي مجموع البنود في فواتير SALE |
| invoices.due_date | date | اختياري، ≥ invoice_date |
| invoices.voided_at | timestamp | فارغ = فعالة. إذا عُبئ يصبح voided_by وvoid_reason إلزاميين |
| invoice_items.description | varchar(200) | نسخة من اسم السلعة وقت البيع |
| invoice_items.serial_no | varchar(50) | اختياري، لرقم IMEI أو رقم البطاقة التسلسلي |
| invoice_items.quantity | integer | > 0 |
| invoice_items.line_total | decimal(12,3) | quantity × unit_price |
| invoice_drafts.request_key | uuid | مفتاح النموذج، وتُحفظ به الفاتورة. فريد، فلكل نموذج مسودة واحدة |
| invoice_drafts.content | jsonb | ما كتبه المستخدم كنص، ومنه مبالغ ناقصة، ولهذا ليس numeric. حتى 65536 بايت. المبالغ تصبح `numeric(12,3)` عند حفظ الفاتورة |
| invoice_drafts.version | integer | يزيد مع كل تعديل، فلا يمحو تبويب قديم ما حُفظ في غيره |
| payments.amount | decimal(12,3) | > 0 |
| payments.method | varchar(20) | CASH أو CLIQ أو OTHER |
| payments.voided_at | timestamp | نفس قاعدة الفواتير |
| request_key | uuid | إلزامي وفريد، تنشئه الواجهة عند فتح النموذج وتعيد إرساله نفسه عند إعادة المحاولة. الدفعة الأولى تأخذ مفتاح فاتورتها نفسه، فلا تتكرر إحداهما دون الأخرى |
| payment_allocations.amount | decimal(12,3) | > 0، والزوج (payment_id, invoice_id) فريد |
| replaces_id | مثل id | اختياري وفريد، في invoices وpayments. يشير إلى العملية الملغاة التي حلّت هذه محلها |
| audit_logs.action وentity_type | varchar(30) | القيم المسموحة في [audit.md](audit.md) |
| audit_logs.old_values وnew_values | JSON | الحقول التي تغيّرت فقط. old_values فارغ عند الإضافة |
| audit_logs.user_id | مثل users.id | فارغ فقط عندما لا يوجد مستخدم داخل: دخول باسم غير موجود، والإعداد الأول، وأمر على جهاز المحل، ونسخة تلقائية |
| users.role | varchar(20) | إلزامي: ADMIN أو VIEWER أو CUSTOM |
| user_permissions.resource | varchar(30) | CUSTOMERS أو PRODUCTS أو INVOICES أو PAYMENTS أو REPORTS أو AUDIT_LOGS. الزوج (user_id, resource) فريد |
| can_view, can_create, can_edit | boolean | إذا كان can_create أو can_edit صحيحًا فيجب أن يكون can_view صحيحًا |
| products.image_path | varchar(255) | اختياري. الصورة ملف على القرص في `APP_IMAGES_DIR`، والقاعدة تحفظ اسمه فقط. الاسم من الخادم، والمصغرة بجانبه بالاسم نفسه و`-thumb` |
| invoices.invoice_date | date | تاريخ البيع الفعلي، ≤ تاريخ اليوم. كشف الحساب والتوزيع من الأقدم يعتمدان عليه |
| payments.paid_at | date | تاريخ الدفع الفعلي، ≤ تاريخ اليوم |
| invoice_items.list_price | decimal(12,3) | سعر السلعة الأصلي وقت البيع، والفرق عن unit_price هو الخصم أو الزيادة. فارغ في الفواتير بتاريخ سابق، إلا بديلة فاتورة سُجل فيها عند البيع |
| users.must_change_password | boolean | صحيح عند إنشاء الحساب أو إعادة تعيين كلمة السر، ويصبح خطأ بعد تغييرها |
| products.brand | varchar(50) | اختياري. الشركة المصنّعة للجهاز أو شركة الاتصالات للبطاقة |
| products.face_value | decimal(12,3) | قيمة الرصيد في بطاقات الشحن، وفارغ لغيرها. سعر البيع يبقى في default_price |
| categories.is_card | boolean | صحيح لتصنيفات بطاقات الشحن، فتصبح `face_value` إلزامية لسلعها |
| settings.late_days | integer | > 0، لحساب المتأخرين (BR-21). الكود يقرأ الإعدادات بـ `SettingsRepository.current()` في كل مرة، ولا يحتفظ بنسخة منها |
| settings.backup_time | time | وقت النسخة اليومية بتوقيت `Asia/Amman` |
| settings.backup_keep | integer | > 0. عدد الأيام التي تبقى نسختها التلقائية، ومعها 12 نسخة شهرية. التفاصيل في [backup.md](backup.md) |
| backups.file_name | varchar(200) | اسم الملف فقط، في `APP_BACKUPS_DIR`. الاسم من الخادم |
| backups.error | varchar(500) | سبب الفشل بالعربية، من نصوصنا وليس رسالة الخطأ |
| customers.updated_at, products.updated_at | timestamptz | وقت آخر تعديل لحقول النموذج (الاسم والهاتف والعنوان، أو بيانات السلعة وسعرها). الحفظ يقارنه بما رآه المستخدم، كالإعدادات. لا يتغير مع فاتورة أو دفعة أو صورة أو إيقاف أو تفعيل. الصفوف السابقة لـ `V6` أخذت وقت الترقية، وكذلك صفوف نسخة احتياطية أقدم عند استرجاعها |
| users.updated_at, categories.updated_at | timestamptz | مثلهما، منذ `V7`: لاسم الحساب واسم المستخدم والدور والصلاحيات (في `user_permissions`)، ولاسم التصنيف وخيار بطاقات الشحن. لا يتغير مع الدخول أو كلمة السر أو الإيقاف أو التفعيل |
| settings.updated_at | timestamptz | وقت آخر تعديل. الحفظ يقارنه بما رآه المستخدم، فلا يمحو تعديل مستخدم آخر |

## رقم الفاتورة ورقم الإيصال

يأتيان من sequence ويبدآن من 1001. رقم الإيصال يُعرض مع البادئة `R-`. قد تظهر فجوات بين الأرقام إذا فشلت عملية، وهذا مقبول.

## المتبقي والرصيد

الـ view `invoice_balances` يعطي المدفوع والمتبقي لكل فاتورة غير ملغاة. رصيد الزبون هو مجموع `remaining`.

من عليه دين، ومتى دفع آخر مرة، وهل هو متأخر (BR-21): استعلام واحد في `debtors/CustomerDebts`، يُحسب عند كل قراءة ولا يُخزن. مع 5,000 زبون و50,000 فاتورة يقرأ كل الحركات في نحو 0.1 ثانية، ولا يحتاج index جديدًا. القياس: `scripts/measure-speed.sh`، وبياناته في `database/big-data.sql`.

التقارير الخمسة في `reports/ReportSearch` وحده، وتأخذ "متأخر" من `CustomerDebts`. على البيانات نفسها يحتاج أبطأ تقرير نحو 0.4 ثانية، دون index جديد.

الدفعة الأولى لا يميّزها عمود. تعرفها صفحة الفاتورة من أن `created_at` فيها يساوي `created_at` في الفاتورة، لأن الاثنتين تُحفظان في transaction واحدة وبلحظة واحدة من `Clock`. أما `request_key` المشترك بينهما فلمقارنة الطلب المكرر فقط.

## قواعد لا تكفي لها قيود الأعمدة

قيود الأعمدة وحدها لا تكفي لهذه القواعد، لأنها تقارن بين عدة صفوف:

- مجموع توزيع الدفعة يساوي payments.amount.
- مجموع المدفوع على الفاتورة لا يتجاوز total_amount.
- الدفعة والفاتورة المرتبطتان تخصان الزبون نفسه.
- يُقفل سجل الزبون قبل الدفع أو الإلغاء، فلا تتعارض عمليتان على رصيده.
- إيقاف زبون يقفل صفه ثم يحسب رصيده (BR-09). إنشاء فاتورة يقفل الصف أولًا بـ `CustomerRepository.findByIdForUpdate`، ثم يتأكد أن الزبون فعال أو أن تاريخ الفاتورة قبل اليوم، ثم يحفظ. فحص الحالة قبل القفل لا يكفي. القفل `FOR UPDATE` وليس `PESSIMISTIC_WRITE` من Hibernate، لأنه `FOR NO KEY UPDATE` ولا يوقف إضافة فاتورة للزبون.
- إضافة دين قديم لزبون موجود تقفل صفه ثم `requestKey`، ثم تقرأ حالته و"اليوم". الموقوف يُقبل له تاريخ قبل اليوم فقط.
- إضافة زبون مع دين قديم تقفل `requestKey` أولًا، ثم جدول `customers` لفحص الهاتف. لا صف زبون فيها لقفله، ولا قفل بعد الجدول، فلا تتعطل مع التعديل أو الفواتير.
- الأقدم أولًا يعني `invoice_date` ثم `invoice_no`، والرصيد الافتتاحي يأخذ مكانه بتاريخه. ورقمه من `invoice_no_seq` نفسه، فتظهر فجوات في أرقام فواتير البيع، وهذا مقبول (قرار صاحب المشروع، 2026-12-26).
- إنشاء فاتورة يقفل دائمًا بهذا الترتيب: صف الزبون، ثم `requestKey` بـ `pg_advisory_xact_lock` (`InvoiceRepository.lockRequestKey`) لأن المفتاح الجديد ليس له صف، ثم صفوف السلع بترتيب أرقامها بـ `FOR SHARE` (`ProductRepository.findAllByIdForShare`). هكذا لا تتغير حالة السلعة أو سعرها أثناء الحفظ، ولا ينتظر بيع بيعًا آخر للسلعة نفسها.
- المسودة لا تقفل زبونًا. حفظها يقفل `requestKey` ثم صفها، وحذفها يقفل صفها فقط. الفاتورة تقفل صف مسودتها أخيرًا، بعد السلع. الترتيب واحد فلا يتعطل الاثنان معًا، ومن تبويبين يكملان المسودة نفسها تُحفظ فاتورة واحدة.
- المسودة تذكر أرقام الزبون والسلع داخل `content` دون مفتاح خارجي. الاثنان يُوقفان ولا يُحذفان، والمفتاح الخارجي كان سيقفل صف الزبون.
- كل دفعة تُحفظ عن طريق `payments/PaymentRecorder` وحده: الدفعة وتوزيعها وسجلها داخل transaction مفتوحة. يرفض توزيعًا لا يساوي المبلغ (BR-03) أو فاتورة لزبون آخر. القفل وفحص المتبقي (BR-04) على من يستدعيه.
- الإلغاء والتصحيح يقفلان صف الزبون قبل قراءة الفاتورة ودفعاتها. دفعة وإلغاء معًا لا ينجحان معًا، والثاني يرى ما فعله الأول. التصحيح يكمل بترتيب إنشاء الفاتورة نفسه، ولزبون واحد فقط، فلا يقفل صفّي زبونين.
- تسجيل دفعة يقفل صف الزبون ثم `requestKey`، ثم يقرأ المتبقي على كل فاتورة ويوزع، ويقارن النتيجة بما راجعه المستخدم ويبحث عن دفعة مشابهة (BR-11). المعاينة تقرأ دون قفل، بـ `REPEATABLE READ`. كل ما يغيّر الرصيد يقفل الصف نفسه أولًا، فلا يتغير المتبقي بين الفحص والحفظ. صفوف الفواتير لا تحتاج قفلًا.
- إلغاء دفعة وتصحيحها يقفلان صف الزبون أولًا، والتصحيح يقفل `requestKey` بعده. المتاح للبديلة هو المتبقي على كل فاتورة زائد حصة الدفعة القديمة منها، بالحساب نفسه في المعاينة والحفظ، ثم تُلغى القديمة وتُحفظ البديلة.
- المفتاح لعملية واحدة: تسجيل دفعة يرفض مفتاحًا في `invoices`، وإنشاء فاتورة أو دين قديم يرفض مفتاحًا في `payments`، لأن الدفعة الأولى تحمل مفتاح فاتورتها.
- تاريخ الفاتورة أو الدفعة لا يكون في المستقبل حسب توقيت `Asia/Amman`.
- مجموع البنود يساوي `total_amount` في فواتير SALE.
- حذف تصنيف أو تغيير `is_card` فيه يقفل صفه بـ `FOR UPDATE` ثم يعد سلعه، فتنتظر أي سلعة تُضاف إليه. إضافة سلعة أو نقلها تقفل صف التصنيف قبل قراءة `is_card`.
- كل تغيير على السلع يقفل جدول `products` أولًا، ثم صف التصنيف بـ `FOR SHARE`، فيبقى الاسم والباركود متاحين بعد فحصهما. القراءة والبيع لا ينتظران. تغيير التصنيف لا ينتظر سلعة أبدًا، فلا يتعطل الاثنان معًا.
- تعديل أسماء الشركات يقفل جدول `brand_names` وحده، لأن شركة جديدة ليس لها صف يُقفل. البحث لا ينتظر.

## ما يغطيه سجل العمليات

| الجزء | العمليات المسجلة |
| --- | --- |
| الزبائن | إضافة، تعديل، إيقاف، إعادة تفعيل |
| السلع والتصنيفات | إضافة، تعديل، تغيير السعر، تغيير الصورة، إيقاف، إعادة تفعيل، حذف تصنيف فارغ، تعديل أسماء الشركات |
| الفواتير والأرصدة الافتتاحية | إنشاء مع البنود، إلغاء، تصحيح |
| مسودات الفواتير | إضافة، تعديل، حذف، ومنه الحذف عند حفظ الفاتورة |
| الدفعات | تسجيل مع التوزيع، إلغاء، تصحيح |
| المستخدم والدخول | دخول ناجح، دخول فاشل، قفل الحساب، تغيير كلمة السر، إضافة مستخدم، تغيير دوره أو صلاحياته، إيقافه |
| الإعدادات والنسخ الاحتياطي | تعديل الإعدادات، إنشاء نسخة، حذف نسخة قديمة، استعادة نسخة، ربط Google Drive، فصله |

طريقة الكتابة من الكود واسم كل عملية في [audit.md](audit.md).

لا تُكتب كلمة السر ولا الـ hash في السجل. عملية الاستعادة تُسجل في البيانات المستعادة بعد اكتمال فحصها، لأن الاستعادة تستبدل السجل نفسه بنسخته القديمة.
