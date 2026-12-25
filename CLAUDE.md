# الجزيرة موبيل: نظام الديون

تطبيق ويب عربي RTL لمتابعة ديون زبائن محل موبايلات في الأردن. حتى 7 مستخدمين، ويعمل محليًا على Windows دون إنترنت.

تكلم مع صاحب المشروع بالعربية. الكود والـ commits بالإنجليزية، ونصوص الواجهة بالعربية.

## قبل أي عمل

- العمل حسب `stories/` فقط، وبترتيب `docs/05-implementation/README.md`. اقرأ الـ story ومراجعها قبل الكود.
- طريقة الفروع والـ commits والدمج في `CONTRIBUTING.md`. اتبعها حرفيًا.
- إذا تعارض ملفان أو كان هناك غموض يغيّر السلوك، اسأل. لا تخترع قاعدة عمل.

| تحتاج | الملف |
| --- | --- |
| قواعد العمل | `docs/02-requirements/business-rules.md` |
| الصلاحيات | `docs/02-requirements/permissions.md` |
| قاعدة البيانات | `docs/03-system-design/database.md` |
| الـ API | `docs/03-system-design/api.md` |
| الألوان والمكونات | `docs/04-ui-design/design-system.md` |
| أحجام الشاشات | `docs/04-ui-design/responsive.md` |
| الـ pipeline والنشر | `docs/07-deployment/` |
| شكل كل شاشة | `design/screens/` |
| نصوص الشاشة ومنطق التحقق | `design/prototype/` |

## التقنيات

Java وSpring Boot (REST، تطبيق واحد)، PostgreSQL، Flyway، Spring Security بجلسات، React وTypeScript وVite، Tailwind CSS، Docker Compose. لا microservices ولا Kubernetes ولا Redis ولا JWT. مكتبة جديدة كبيرة تحتاج موافقة.

## قواعد لا تُكسر

1. الرصيد يُحسب من الحركات، ولا يُخزن في عمود.
2. المبالغ `BigDecimal` و`numeric(12,3)`، وفي الـ JSON نص. لا float أو double في أي مكان.
3. لا حذف أو تعديل مبلغ لفاتورة أو دفعة. إلغاء بسبب، أو تصحيح يربط البديل.
4. كل عملية مالية في transaction واحدة تقفل صف الزبون أولًا.
5. كل إنشاء مالي يحمل `requestKey`، وتكراره لا ينشئ عملية ثانية.
6. سجل العمليات يُكتب في الـ transaction نفسها، ولا يُعدّل ولا يُحذف.
7. كل نقطة API لها فحص صلاحية في الخادم.
8. "اليوم" حسب `Asia/Amman` ومن `Clock` واحد يمكن تثبيته في الاختبار.
9. الـ migration المدموجة لا تُعدّل. أضف واحدة جديدة.
10. لا خطوط أو سكربتات من الإنترنت وقت التشغيل.
11. لا أسرار في Git، ولا كلمات سر أو جلسات في الـ logs.

## الواجهة

- كل شاشة تعمل من 360 بكسل حتى 1920 دون سحب أفقي للصفحة.
- أعد بناء الشاشات كمكونات React. لا تنسخ ملفات `design/prototype` كما هي.
- الألوان من الـ tokens فقط. استخدم الخصائص المنطقية (`ms`, `me`) بدل اليمين واليسار.

## متى تنتهي الـ story

- كل معايير القبول محققة ومجرّبة، وليست مكتوبة فقط.
- الاختبارات تغطيها، ومنها الرفض والتكرار والتزامن حيث ينطبق، والـ CI أخضر.
- الشاشة مقارنة بالصورة عند 360 و820 و1280.
- الوثائق محدثة إذا تغيّر شيء فيها.

لا تعطّل اختبارًا ولا تخفف شرطًا حتى ينجح الـ CI. إذا لم تقدر على إكمال شيء، قل ذلك بوضوح في الـ PR.

## يحتاج موافقة صاحب المشروع

- الدمج في `master`، والإصدارات، وبدء sprint جديد
- تغيير قاعدة عمل أو قيد في قاعدة البيانات أو التصميم
- أي شيء يمس بيانات حقيقية، أو يحذفها
- كل ما في `docs/01-planning/open-questions.md`، والـ stories التي عليها `status: needs-decision`

## الـ pipeline

- التفاصيل في `docs/07-deployment/pipeline.md`. لا تتجاوز فحصًا بـ `--no-verify` ولا تعدّل `scripts/ci/` أو الـ workflows حتى ينجح PR.
- لا تدمج وأي فحص أحمر، حتى لو سمح GitHub.
- الـ tag ينشئه الـ pipeline بعد دمج `release/x.y.z` في `master`. لا تنشئه يدويًا.
- المستودع عام: لا ترفع بيانات زبائن حقيقية أو نسخًا احتياطية أو صورًا منها، ولا تضعها في issue أو PR.
- الـ story يغلقها الـ pipeline وليس أنت.

## الأوامر

```bash
(cd backend && ./mvnw verify)                                          # format + unit + integration + coverage
(cd frontend && npm run lint && npm run typecheck && npm run test:ci)
bash scripts/deploy-local.sh build                                     # تشغيل محلي
```
