# المرحلة 3: تصميم النظام

| الملف | المحتوى |
| --- | --- |
| [database.md](database.md) | الجداول والعلاقات والقيود |
| [api.md](api.md) | نقاط الـ REST API |
| [sequences.md](sequences.md) | تسلسل العمليات المالية والدخول |
| [audit.md](audit.md) | خدمة سجل العمليات: طريقة الاستدعاء، وقائمة العمليات والأنواع |
| [access.md](access.md) | فحص الصلاحيات: كيف تعلنها نقطة API أو صفحة أو زر |
| [pdf.md](pdf.md) | ملفات الـ PDF: مقارنة المحركات، والخطوط، والحدود |
| [backup.md](backup.md) | النسخ الاحتياطي: شكل الملف، والوقت، وما يبقى وما يُحذف |
| [security.md](security.md) | الدخول والجلسات وحماية البيانات |

## التقنيات المعتمدة

تطبيق backend واحد، دون microservices أو Kubernetes، لأن الحد الأقصى 7 مستخدمين.

| الجزء | التقنية | السبب |
| --- | --- | --- |
| Backend | Java Spring Boot، بواجهة REST API | خبرة المطور، ودعم قوي للـ transactions |
| قاعدة البيانات | PostgreSQL | ACID وقفل الصفوف وdecimal دقيق وJSON لسجل العمليات |
| الواجهة | React مع TypeScript | تدعم RTL، وتخدم الويب ثم الموبايل |
| Migrations | Flyway | ملفات SQL مرقمة |
| ملفات PDF | Apache PDFBox | يرسم خطوطنا العربية ويبقى النص قابلًا للنسخ والبحث، دون إنترنت |
| التشغيل | Docker Compose | الإعداد نفسه على الجهاز المحلي وعلى السيرفر |

الموبايل يأتي على مراحل: واجهة متجاوبة من البداية، ثم PWA بعد النشر مع HTTPS، ثم تغليف الواجهة نفسها بـ Capacitor إذا احتاج المحل تطبيقًا في المتاجر.

الإضافات: Tailwind CSS للتنسيق، Spring Security للدخول، Spring Session JDBC لحفظ الجلسات.

## البنية

تطبيق واحد. الـ backend يخدم الـ API تحت `/api` وملفات الواجهة المبنية من المنفذ نفسه، فلا نحتاج CORS. روابط الصفحات مثل `/customers` تعيد `index.html`، أما `/actuator` والملفات غير الموجودة فتبقى 404، و`/api` لا يعيد الصفحة أبدًا.

```
backend/    Spring Boot، الحزم حسب الميزة: auth, users, customers, products, invoices, payments, reports, audit, settings, backup, printing, pdf, common
frontend/   React + TypeScript + Vite، المجلدات حسب الميزة، ومكونات مشتركة في src/components
database/   checks.sql لفحص القيود. الـ migrations في backend/src/main/resources/db/migration
compose.yaml
```

## قرارات تصميم لا تتغير دون موافقة

1. الرصيد يُحسب ولا يُخزن.
2. لا حذف للفواتير والدفعات. إلغاء أو تصحيح فقط.
3. كل عملية مالية في transaction واحدة، وتقفل صف الزبون أولًا (`SELECT … FOR UPDATE`).
4. كل كتابة مالية تحمل `request_key`، وتكرارها يعيد النتيجة الأولى.
5. سجل العمليات يُكتب داخل الـ transaction نفسها.
6. الصلاحيات تُفحص في الخادم.
