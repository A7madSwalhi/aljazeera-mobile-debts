# فحص الصلاحيات

كيف تعلن نقطة API أو صفحة أو زر الصلاحية المطلوبة. من يملك ماذا مكتوب في [permissions.md](../02-requirements/permissions.md)، وعمود "الصلاحية" في [api.md](api.md).

## نقطة API جديدة

1. اكتب `@Access` على كل method في الـ controller:

```java
@PostMapping("/api/customers")
@Access(Permission.CUSTOMERS_CREATE)
void create(@RequestBody NewCustomer customer, @AuthenticationPrincipal CurrentUser user) {
```

2. أضف سطرها في قائمة `ENDPOINTS` في `AccessIT`، والاختبار يجربها بكل دور دون تشغيل الـ controller:

```
POST /api/customers CUSTOMERS_CREATE
```

| القيمة (`auth/Permission`) | لمن |
| --- | --- |
| `PUBLIC` | دون دخول. يُكتب العنوان في `SecurityConfiguration` أيضًا |
| `ANY_USER` | أي مستخدم داخل |
| `ADMIN` | المستخدمون، والإعدادات، والنسخ، والأرصدة الافتتاحية |
| `CUSTOMERS_VIEW` و`CUSTOMERS_CREATE` و`CUSTOMERS_EDIT`، ومثلها PRODUCTS وINVOICES وPAYMENTS | ADMIN، وCUSTOM حسب اختياره، وVIEWER للمشاهدة فقط |
| `REPORTS_VIEW` و`AUDIT_LOGS_VIEW` | مثلها، وهي مشاهدة فقط |

نقطة دون `@Access` تفشل في `AccessIT`، وتُرفض وقت التشغيل لكل المستخدمين حتى ADMIN. الفحص في `auth/AccessCheck` قبل قراءة محتوى الطلب، والرد 403 مع `ACCESS_DENIED`.

## صلاحية تعتمد على محتوى الطلب

الدفعة الأولى مع الفاتورة، والتاريخ السابق، والرصيد الافتتاحي مع زبون جديد. افحصها قبل أي حفظ:

```java
if (invoice.date().isBefore(today)) {
  user.require(Permission.ADMIN);
}
```

`user.can(...)` يعيد true أو false دون رفض.

## الواجهة

الصيغة نفسها الموجودة في `/api/auth/me`، مثل `CUSTOMERS:create`، أو `ADMIN`. الأنواع في `src/permissions.ts`.

- **قسم في القائمة:** الحقل `access` في `sections.ts`. القسم غير المسموح لا يظهر، ورابطه يعرض "لا تملك صلاحية".
- **الصفحة الأولى `/`:** من لا يملك مشاهدتها ينتقل إلى أول قسم مسموح في `sections.ts` (‏`layout/FirstSection.tsx`)، فترتيب القائمة هو الذي يحدد.
- **صفحة ليست في القائمة:** لفّها في `routes.tsx` بـ `<RequireAccess access="INVOICES:view">`.
- **زر أو رابط:**

```tsx
const canAdd = usePermission('CUSTOMERS:create')
return <>{canAdd && <Button onClick={add}>إضافة زبون</Button>}</>
```

الزر غير المسموح يُخفى ولا يُعطّل. الإخفاء للتسهيل فقط، والخادم هو من يرفض.

الدور والصلاحيات تُقرأ من قاعدة البيانات مع كل طلب، والواجهة تحدّثها عند كل انتقال بين الصفحات.
