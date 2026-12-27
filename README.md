<p align="center"><img src="design/brand/logo-color.png" alt="الجزيرة موبيل" width="360"></p>

# نظام ديون الجزيرة موبيل

تطبيق ويب لتسجيل البيع بالدين وتحصيل الدفعات ومعرفة المتبقي على كل زبون. يعمل محليًا على جهاز المحل، ومن الكمبيوتر حتى الموبايل.

**الحالة:** التصميم مكتمل، وانتهى Sprint 6. انتهى بناء Sprint 7، وبقي التثبيت على جهاز المحل نفسه (S-41) وتجربة استرجاع نسخة من Google Drive (S-46).

![قائمة المدينين](design/screens/desktop/Main.png)

## المراحل

| المرحلة | الحالة | المحتوى |
| --- | --- | --- |
| [1. التخطيط](docs/01-planning/README.md) | مكتملة | النطاق والقرارات والمخاطر والأسئلة المفتوحة |
| [2. المتطلبات](docs/02-requirements/README.md) | مكتملة | 21 متطلبًا وظيفيًا، 10 غير وظيفية، 25 قاعدة عمل، 12 حالة استخدام |
| [3. تصميم النظام](docs/03-system-design/README.md) | مكتملة | قاعدة البيانات والـ API والتسلسل والأمان |
| [4. تصميم الواجهة](docs/04-ui-design/README.md) | مكتملة | 17 شاشة بثلاثة أحجام، والهوية، ونماذج PDF |
| [5. التنفيذ](docs/05-implementation/README.md) | جارية | 43 story على 8 sprints |
| [6. الاختبار](docs/06-testing/README.md) | مسودة | 38 حالة اختبار، والحالات الحدّية للنقاش |
| [7. النشر](docs/07-deployment/README.md) | جاهزة، ولم تُجرّب على جهاز المحل | [تثبيت المحل](docs/07-deployment/shop-installation.md)، وDocker على جهازك، والـ [pipeline](docs/07-deployment/pipeline.md) |
| [8. الصيانة](docs/08-maintenance/README.md) | مسودة | [النسخة الاحتياطية واستيرادها](docs/08-maintenance/backup-and-import.md)، والتحديث والتحسينات |

## الملفات

| المجلد | المحتوى |
| --- | --- |
| `CLAUDE.md` | تعليمات Claude CLI، يقرؤها تلقائيًا |
| `CONTRIBUTING.md` | الفروع والـ commits والدمج والإصدارات |
| `docs/` | README لكل مرحلة |
| `stories/` | الـ stories التي تصبح issues |
| `design/` | صور الشاشات ومصدرها والألوان واللوجو ونماذج PDF |
| `backend/src/main/resources/db/migration/` | الـ migrations، ومنها 210 هواتف و40 بطاقة شحن |
| `database/checks.sql` | فحص قيود قاعدة البيانات |
| `scripts/github-setup.sh` | ينشئ الـ labels والـ milestones والـ issues |
| `.github/workflows/` | الفحوص والاختبارات والـ Docker image وإغلاق الـ story |
| `Dockerfile`، `compose.yaml` | بناء التطبيق وتشغيله |
| `scripts/deploy-local.sh` | النشر على جهازك مع نسخة احتياطية ورجوع |
| `scripts/update-shop.sh`، `shop-network.sh`، `copy-backup.sh`، `import-backup.sh` | أوامر [جهاز المحل](docs/07-deployment/shop-installation.md): التحديث، والشبكة، والنسخة على فلاشة، والاستيراد |
| `.claude/commands/` | الأوامر `/story` و`/bug` |

## البداية

المستودع: [A7madSwalhi/aljazeera-mobile-debts](https://github.com/A7madSwalhi/aljazeera-mobile-debts). هذه الخطوات مرة واحدة فقط.

تحتاج: Git، وDocker، وClaude Code، و[GitHub CLI](https://cli.github.com) بعد:

```bash
gh auth login
gh auth refresh -s workflow
```

وحساب Docker Hub مع repository خاص وtoken: الخطوات في [دليل النشر](docs/07-deployment/README.md). جهّزها قبل دمج S-01.

```bash
# في المجلد الذي فيه aljazeera-mobile-debts.zip
git clone https://github.com/A7madSwalhi/aljazeera-mobile-debts.git
unzip -o aljazeera-mobile-debts.zip       # يضع الملفات داخل المستودع نفسه
cd aljazeera-mobile-debts
git add -A
git commit -m "docs: add project design package"
git push
git switch -c develop
git push -u origin develop
bash scripts/github-setup.sh --dry-run   # معاينة
bash scripts/github-setup.sh             # إنشاء الـ issues وإعداد المستودع
claude
```

ثم داخل Claude:

```
/story S-01
```

لوحة العمل: من تبويب Projects في GitHub أنشئ Board، وأضف issues المستودع إليها.

## التشغيل

يحتاج Docker فقط:

```bash
cp .env.example .env          # اكتب DB_PASSWORD
docker compose up -d --build  # ثم افتح http://localhost:8080
```

`bash scripts/deploy-local.sh build` يعمل الشيء نفسه مع نسخة احتياطية ورجوع. التفاصيل في [دليل النشر](docs/07-deployment/README.md).

## التطوير

يحتاج Java 25 وNode 24 وDocker:

```bash
(cd backend && ./mvnw spring-boot:test-run)      # الخادم على 8080 مع PostgreSQL مؤقتة
(cd frontend && npm ci && npm run dev)           # الواجهة على 5173، وتحوّل /api إلى الخادم
```

الفحوص قبل كل PR:

```bash
(cd backend && ./mvnw verify)
(cd frontend && npm run lint && npm run typecheck && npm run test:ci)
```

## تنبيهات على البيانات الأولية

- أسعار السلع تقديرية. راجعها قبل الاستخدام.
- 87 هاتفًا من الموديلات الأقدم مضافة كموقوفة، وتُفعّل من صفحة السلع.
