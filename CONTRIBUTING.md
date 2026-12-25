# طريقة العمل على Git وGitHub

## الفروع

| الفرع | الاستخدام | من | إلى |
| --- | --- | --- | --- |
| `master` | النسخة المستقرة. كل إصدار ناجح يأخذ tag تلقائيًا | | |
| `develop` | تجميع العمل، وهو الفرع الافتراضي | `master` | |
| `feature/12-login` | ميزة جديدة | `develop` | `develop` |
| `bugfix/57-late-filter` | خطأ في `develop` | `develop` | `develop` |
| `enhancement/63-faster-search` | تحسين على موجود | `develop` | `develop` |
| `chore/2-ci` | بنية وأدوات | `develop` | `develop` |
| `docs/70-restore-guide` | وثائق فقط | `develop` | `develop` |
| `release/1.0.0` | تجهيز إصدار: إصلاحات ووثائق فقط | `develop` | `master` |
| `hotfix/81-wrong-total` | خطأ عاجل في النسخة المستخدمة | `master` | `master` |

الرقم هو رقم الـ issue على GitHub، وليس رقم الـ story.

## دورة الـ story

1. فرع واحد وPR واحد لكل story. إذا كبرت، تُقسم إلى stories.
2. الـ issue تأخذ `status: in-progress`، ثم `status: in-review` عند فتح الـ PR، ويُزال الـ label عند الإغلاق.
3. الـ PR فيه `Story: #12` وليس `Closes`. الدمج **squash** بعد نجاح كل الفحوص، ثم يُحذف الفرع. فروع `release/` و`hotfix/` إلى `master` تُدمج بـ merge commit.
4. الـ pipeline يغلق الـ story بعد نجاح الفحوص على `develop` ورفع الصورة، إذا كانت كل مربعاتها معلّمة.
5. لا push مباشر إلى `master` أو `develop`، ولا force push عليهما.

## الدمج

| إلى | من يقرر |
| --- | --- |
| `develop` | Claude، بعد نجاح الـ CI وتحقق كل معايير القبول |
| `master` | صاحب المشروع فقط، بعد تجربة الـ sprint |

`scripts/github-setup.sh` يحمي `master` و`develop`: لا push مباشر، ولا دمج قبل نجاح الفحوص. الحماية مجانية لأن المستودع عام. إذا أصبح خاصًا تتوقف في الحساب المجاني، ويبقى `gh pr checks --watch` قبل كل دمج إلزاميًا.

بعد كل إصدار أو hotfix، أعد `master` إلى `develop` بفرع اسمه `release/x.y.z-sync` من `master`، وبـ merge commit.

## رسائل الـ commit

بالإنجليزية وبصيغة Conventional Commits، ومعها رقم الـ issue:

```
feat(payments): allocate payment to oldest invoices (#26)
fix(reports): include last day of the period (#57)
```

تُفحص آليًا قبل الـ commit وعلى GitHub. القواعد الكاملة في [pipeline.md](docs/07-deployment/pipeline.md). فعّل الفحص المحلي مرة واحدة بعد كل clone:

```bash
git config core.hooksPath .githooks
```

كل commit صغير ومتماسك، والمشروع يعمل عنده.

عنوان الـ PR بالصيغة نفسها، لأنه يصبح رسالة الـ squash.

## الإصدارات

`MAJOR.MINOR.PATCH`: كل sprint مقبول يرفع MINOR، وكل hotfix يرفع PATCH. النسخة `1.0.0` هي أول نسخة تُستخدم في المحل. الـ pipeline ينشئ الـ tag والـ GitHub Release بعد نجاح الفحص ورفع الصورة. لا تنشئ tag يدويًا. ملخص كل إصدار بالعربية في `CHANGELOG.md`.

## خطأ أم تحسين؟

- **Bug:** السلوك يخالف المتطلبات أو التصميم. له اختبار يفشل قبل الإصلاح.
- **Enhancement:** السلوك صحيح ونريده أفضل. يدخل sprint لاحقًا حسب الأولوية.
- **طلب جديد:** يُضاف إلى المتطلبات أولًا، ثم story جديدة برقم يلي آخر رقم.
