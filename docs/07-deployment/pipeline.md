# الـ pipeline على GitHub Actions

```mermaid
flowchart TD
  A[PR من فرع الـ story] --> B[Rules: العنوان والـ commits والتعديلات]
  A --> C[Database]
  A --> D[Backend: unit + integration]
  A --> E[Frontend: lint + types + unit]
  C --> F[Docker image: بناء وتشغيل وفحص]
  D --> F
  E --> F
  B --> G[squash إلى develop]
  F --> G
  G --> H[الفحوص مرة ثانية على develop]
  H --> I[رفع الصورة إلى Docker Hub]
  I --> J[إغلاق الـ story]
```

أي خطوة تفشل توقف ما بعدها، والـ story تبقى مفتوحة.

## المراحل

| Workflow | Job | يفحص |
| --- | --- | --- |
| `rules.yml` | Commits and changes | العنوان والفرع والـ story والـ commits والملفات |
| `pipeline.yml` | Scope | يحدد ما يلزم. تعديل الوثائق وحدها لا يشغّل الاختبارات |
| | Database | كل الـ migrations على قاعدة فارغة، ثم `database/checks.sql` |
| | Backend tests | الـ format، وunit، وintegration على PostgreSQL حقيقي، وحد التغطية |
| | Frontend tests | lint وtypes وunit |
| | Docker image | يبني الصورة، ويشغّلها مع قاعدة فارغة، ويفحصها، ويعيد تشغيلها، ثم يرفع الصورة نفسها |
| | Close story | يغلق الـ issue ويكتب رابط الـ PR والصورة والفحص |
| `release.yml` | Release | عند الدمج في `master`: صورة بالنسخة، ثم tag وRelease وملف للتثبيت دون إنترنت |

مسارات E2E تعمل على PR إلى `master` فقط، أو يدويًا من Actions، ثم Pipeline، ثم Run workflow.

## قواعد الـ commit

```
type(scope): subject (#issue)
feat(payments): allocate payment to oldest invoices (#26)
```

| القاعدة | القيمة |
| --- | --- |
| type | feat, fix, perf, refactor, test, docs, chore, ci, build, revert |
| scope (اختياري) | auth, users, customers, products, invoices, payments, reports, audit, settings, backup, ui, db, api, ci, deps, docker, docs |
| الوصف | بالإنجليزية، يبدأ بحرف صغير، بلا نقطة، وواضح (ليس wip أو fix bug) |
| الطول | حتى 72 حرفًا دون الأرقام |
| الرقم | رقم الـ issue إلزامي |

الفحص يعمل مرتين: على جهازك قبل الـ commit (`.githooks/`)، ثم على GitHub.

## قواعد الـ PR والتعديلات

- الفرع مثل `feature/26-payment-allocation`، والـ issue موجودة ومفتوحة، ورقمها هو نفسه في العنوان.
- نوع العنوان يطابق الفرع: feature مع feat، وbugfix وhotfix مع fix.
- كود جديد في backend أو frontend دون ملف اختبار: رفض.
- `@Disabled` أو `.skip` أو `.only`: رفض.
- تعديل migration مدموجة أو رقم مكرر: رفض.
- `.env` أو مفتاح أو token أو ملف أكبر من 5 ميجابايت: رفض.

هذا فحص آلي للشكل والقواعد. لا يحكم إن كان المنطق صحيحًا: هذا دور الاختبارات والمراجعة.

## متى تُغلق الـ story

1. الـ PR دخل `develop`، وكل الفحوص نجحت مرة ثانية عليه، والصورة رُفعت.
2. كل مربعات معايير القبول والمهام في الـ issue معلّمة.

إذا بقي مربع فارغ، يكتب الـ pipeline تعليقًا بالبنود الناقصة ويترك الـ story مفتوحة. علّمها ثم أعد تشغيل job باسم Close story.

لا تكتب `Closes #26` في الـ PR، لأن GitHub سيغلقها عند الدمج قبل نجاح الفحص. اكتب `Story: #26`.

## ما يجب أن يوفره المشروع (S-01 وS-02)

| الجزء | المطلوب |
| --- | --- |
| Backend | `backend/mvnw`، و`verify` يشغّل: format check، و`*Test` بـ Surefire، و`*IT` بـ Failsafe مع Testcontainers، وJaCoCo |
| Frontend | `package-lock.json` والأوامر: `lint` (oxlint ثم فحص الـ format)، `typecheck`، `test:ci` (نتيجة JUnit في `reports/`)، `build` (الناتج في `dist/`) |
| E2E | `playwright.config.ts` يقرأ `BASE_URL`، والأمر `e2e` بثلاثة مشاريع: كمبيوتر، وموبايل، وفحص الشاشات بكل المقاسات |
| التطبيق | `/actuator/health` مفتوح دون دخول، وباقي actuator مغلق، والمنفذ 8080 |

حد التغطية المعتمد: 80% من أسطر الـ backend، و90% من فروع حزم `invoices` و`payments`. الحد يشمل unit وintegration معًا، ويطبَّق على الحزمتين تلقائيًا عند إنشائهما. التقرير في `backend/target/site/jacoco/index.html`.

الـ format: ‏google-java-format عبر Spotless للـ backend، وPrettier للـ frontend. إذا فشل الفحص، صحّحه آليًا:

```bash
(cd backend && ./mvnw spotless:apply)
(cd frontend && npm run format)
```

## حدود الحساب المجاني

| الحد | ما فعلناه |
| --- | --- |
| الدقائق: مجانية للمستودع العام. إذا أصبح خاصًا: نحو 2,000 دقيقة شهريًا | Linux فقط، وcache، وإلغاء التشغيل القديم عند push جديد، وتخطي الاختبارات للوثائق، وE2E عند الإصدار فقط |
| 500 ميجابايت للـ artifacts | تقارير الاختبارات تُرفع عند الفشل فقط ولمدة 3 أيام. الصورة على Docker Hub ولا تُحسب منها |
| Docker Hub المجاني: repository خاص واحد، و200 عملية pull كل 6 ساعات | نستخدم repository واحدًا لكل النسخ |
| حماية الفروع: مجانية للمستودع العام فقط | `github-setup.sh` يفعّلها على `master` و`develop`. إذا أصبح المستودع خاصًا، GitHub لا يمنع دمج PR فحصه أحمر |

إذا أصبح خاصًا وانتهى الرصيد دون وسيلة دفع، تتوقف الـ workflows حتى الشهر التالي. الاستهلاك في Settings، ثم Billing.

المصادر: [GitHub plans](https://docs.github.com/en/get-started/learning-about-github/githubs-plans)، [Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions)، [Docker Hub limits](https://docs.docker.com/docker-hub/usage/).

## جرّب الفحوص على جهازك

```bash
bash scripts/ci/check-commits.sh range origin/develop HEAD
bash scripts/ci/check-changes.sh origin/develop HEAD "feat(ui): add sidebar layout (#5)"
(cd backend && ./mvnw verify)
(cd frontend && npm run lint && npm run typecheck && npm run test:ci)
docker build -t aljazeera-mobile-debts:test . && bash scripts/ci/smoke-test.sh aljazeera-mobile-debts:test
```
