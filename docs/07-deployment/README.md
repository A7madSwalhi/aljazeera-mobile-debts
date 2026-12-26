# المرحلة 7: النشر

حاليًا: تشغيل محلي بـ Docker على جهازك. الناتج من كل دمج هو **Docker image** جاهزة على Docker Hub. النشر على جهاز المحل أو سيرفر يُقرر لاحقًا (Q-05)، ويستخدم الصورة نفسها.

| الملف | المحتوى |
| --- | --- |
| هذا الملف | التشغيل والتحديث والرجوع والاستعادة |
| [pipeline.md](pipeline.md) | مراحل GitHub Actions وقواعد الـ commits وإغلاق الـ story |

> تعمل هذه الأوامر بعد S-01، لأن الصورة تحتاج `backend/` و`frontend/`. التجربة محليًا بـ Docker على جهاز المطور.

## من أين تأتي الصورة

| متى | الصورة |
| --- | --- |
| كل دمج في `develop` | `<dockerhub-user>/aljazeera-mobile-debts:develop` و`:sha-1a2b3c4` |
| كل إصدار ناجح يُدمج في `master` | `:1.0.0` و`:latest`، وtag باسم `v1.0.0`، وملف `.tar.gz` في صفحة Releases على GitHub |

لا حاجة لرفع الصورة يدويًا: الـ pipeline يرفعها بعد نجاح كل الفحوص. احذف tags القديمة من نوع `sha-` من Docker Hub بين فترة وأخرى.

## إعداد Docker Hub مرة واحدة

1. من Docker Hub أنشئ repository باسم `aljazeera-mobile-debts` ونوعه **Private**. الحساب المجاني يعطيك واحدًا خاصًا فقط. ويمكن أن يكون Public ما دام مستودع GitHub عامًا.
2. من Account settings، ثم Personal access tokens، أنشئ token بصلاحية **Read & Write**.
3. أضفهما إلى مستودع GitHub. الأمر الثاني يطلب الـ token دون أن يظهر:

```bash
gh variable set DOCKERHUB_USERNAME --body "اسم حسابك"
gh secret set DOCKERHUB_TOKEN
```

لا تكتب الـ token في ملف أو محادثة. الـ pipeline يرفض الرفع إذا كان الـ repository غير موجود، أو كان عامًا ومستودع GitHub خاص.

## أول مرة على جهازك

```bash
cp .env.example .env          # اكتب DB_PASSWORD وDOCKERHUB_USERNAME
docker login -u <اسم حسابك>    # كلمة السر هي الـ token
```

لا تغيّر `DB_PASSWORD` في `.env` بعد أول تشغيل، لأن قاعدة البيانات تحفظها عند إنشائها.

## التشغيل والتحديث

```bash
bash scripts/deploy-local.sh develop    # آخر نسخة ناجحة من develop
bash scripts/deploy-local.sh 1.0.0      # إصدار محدد
bash scripts/deploy-local.sh build      # بناء من الكود الموجود عندك
```

ثم افتح `http://localhost:8080`. السكربت بالترتيب:

1. يجهّز الصورة الجديدة، والنظام الحالي ما زال يعمل.
2. يأخذ نسخة من قاعدة البيانات في `backups/`. إذا فشلت يتوقف دون تغيير.
3. يشغّل النسخة الجديدة وينتظر حتى تصبح سليمة. الـ migrations تعمل تلقائيًا.
4. إذا لم تعمل، يعرض السجلات ويعيد الصورة السابقة.

النسخة في الخطوة 2 لقاعدة البيانات فقط، دون صور السلع، وتبقى في مجلد `backups/` بجانب المشروع. النسخة الكاملة اليومية يأخذها التطبيق نفسه في volume اسمه `backups`، وتُنزّل من صفحة الإعدادات. التفاصيل في [backup.md](../03-system-design/backup.md).

## أوامر مفيدة

```bash
docker compose ps                    # الحالة
docker compose logs -f app           # السجلات
docker compose exec app reset-admin ahmad   # كلمة سر مؤقتة لحساب ADMIN اسمه ahmad
docker compose stop                  # إيقاف مع بقاء البيانات
docker compose up -d --no-build      # تشغيل النسخة الحالية
docker image prune -a                # حذف الصور غير المستخدمة
```

شرح `reset-admin` في [دليل الصيانة](../08-maintenance/README.md).

**لا تستخدم `docker compose down -v`**، لأنه يحذف قاعدة البيانات والصور والنسخ الاحتياطية معًا.

## الرجوع إلى نسخة سابقة

إذا كانت المشكلة في الكود فقط:

```bash
bash scripts/deploy-local.sh sha-1a2b3c4
```

إذا تغيّرت البيانات أو لم تعمل النسخة القديمة مع القاعدة الجديدة، استعد النسخة أيضًا. **كل ما سُجل بعد النسخة يضيع.**

```bash
docker compose stop app
docker compose exec -T db pg_dump -U debts -Fc debts > backups/current.dump
docker compose exec -T db dropdb -U debts --maintenance-db=postgres --force debts
docker compose exec -T db createdb -U debts --maintenance-db=postgres debts
docker compose exec -T db pg_restore -U debts -d debts --exit-on-error < backups/before-YYYYMMDD-HHMMSS.dump
bash scripts/deploy-local.sh <tag القديم>
```

بعدها طابق مجموع الديون مع آخر تقرير قبل المشكلة. هذا لملفات `before-…dump` من السكربت. أما ملفات `debts-….zip` من صفحة الإعدادات فلها أمر أسهل في [دليل الصيانة](../08-maintenance/README.md).

## التثبيت دون إنترنت

من صفحة Releases نزّل `aljazeera-mobile-debts-1.0.0.tar.gz` و`compose.yaml` و`default.env.example`. الأخير هو `.env.example`، لأن GitHub يغيّر اسم الملف الذي يبدأ بنقطة. انسخه إلى `.env` واكتب `DB_PASSWORD`:

```bash
docker load -i aljazeera-mobile-debts-1.0.0.tar.gz
# في .env:  APP_IMAGE=<dockerhub-user>/aljazeera-mobile-debts:1.0.0
docker compose up -d --no-build
```

الجهاز يحتاج صورة `postgres:18-alpine` أيضًا: نزّلها مرة على جهاز متصل، وانقلها بـ `docker save` و`docker load`.

## إصدار نسخة

1. فرع `release/1.0.0` من `develop`، ثم PR إلى `master`. هنا تعمل اختبارات E2E أيضًا.
2. موافقتك، ثم **merge commit** وليس squash.
3. الـ pipeline يتأكد أن كل فحوص الـ PR نجحت، ويبني الصورة ويشغّلها ويرفعها، ثم ينشئ الـ tag `v1.0.0` والـ Release. إذا فشلت أي خطوة لا يوجد tag.
4. فرع `release/1.0.0-sync` من `master`، وPR إلى `develop` بـ merge commit.

الـ hotfix مثلها: دمجه في `master` يرفع آخر رقم تلقائيًا، مثل `v1.0.1`، ثم تُغلق الـ story.

## الأمان

- التطبيق يُفتح من الجهاز نفسه فقط (`127.0.0.1`)، وقاعدة البيانات بلا منفذ خارجي.
- التطبيق داخل الصورة يعمل بمستخدم عادي وليس root.
- `.env` و`backups/` لا يُرفعان إلى Git. النسخ تحتوي بيانات الزبائن.

## يُقرر لاحقًا

- جهاز المحل أم سيرفر، ومتى
- فتح النظام من الموبايل: عنوان ثابت وHTTPS، وعندها يتغير `APP_BIND`
- مكان النسخة خارج الجهاز
