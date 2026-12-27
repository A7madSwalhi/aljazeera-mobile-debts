# كل TC واختبارها

لكل حالة في [جدول الحالات](README.md#حالات-الاختبار) اختبار واحد على الأقل، معروف الاسم ويعمل في الـ CI. إذا غيّرت اسم اختبار هنا، غيّره في هذا الملف. وإذا أضفت TC، أضف سطرها.

- **الخادم**: صنف JUnit ثم اسم الدالة، في `backend/src/test/java`. يعمل على كل PR.
- **الواجهة**: ملف في `frontend/src`. يعمل على كل PR.
- **E2E**: ملف في `frontend/e2e`، واسم الاختبار يبدأ برقم الحالة. يعمل على PR إلى `master`، بعرض 1280 و360، و`screens.spec.ts` بكل المقاسات.

| الرقم | الاختبار الأساسي | E2E |
| --- | --- | --- |
| TC-01 | `routes.test.tsx`: `%s leads to %s without a session` | `first-setup.ts` |
| TC-02 | `InvoiceIT.aLaterChangeOfTheProductDoesNotReachTheInvoice` | `refusals.spec.ts` |
| TC-03 | `FirstPaymentIT.thePaymentIsSavedWithTheInvoice` | `main-path.spec.ts` |
| TC-04 | `FirstPaymentIT.whenThePaymentFailsThereIsNoInvoice` | |
| TC-05 | `PaymentIT.moreThanWhatRemainsIsRefused` | `refusals.spec.ts` |
| TC-06 | `PaymentIT.theWholeDebtCanBePaid` | `main-path.spec.ts` |
| TC-07 | `PaymentIT.thePaymentGoesToTheOldestInvoiceFirst` | |
| TC-08 | `PaymentIT.theSameRequestAgainReturnsTheSameReceipt` | `repeats.spec.ts` |
| TC-09 | `PaymentIT.ofTwoPaymentsThatTogetherExceedTheDebtOneIsSaved` | |
| TC-10 | `PaymentVoidIT.aVoidedPaymentStaysAndAllItsInvoicesAreOwedAgain` | `main-path.spec.ts` |
| TC-11 | `InvoiceVoidIT.anInvoiceWithPaymentsIsRefusedWithTheListOfThem` | `main-path.spec.ts` |
| TC-12 | `RestoreIT.allTheDataComesBackAndTheWayBackWorksToo` | |
| TC-13 | `InvoiceIT.anInvoiceIsSavedWithItsItemsAndItsLog` | |
| TC-14 | `InvoiceIT.theSameRequestAgainReturnsTheFirstInvoice` | `repeats.spec.ts` |
| TC-15 | `PaymentVoidIT.aCorrectionVoidsTheWrongPaymentAndSavesTheRightOne` | `main-path.spec.ts` |
| TC-16 | `PaymentVoidIT.aFailureInTheMiddleKeepsTheWrongPayment`، وللفاتورة `InvoiceVoidIT.aFailureInTheMiddleKeepsTheWrongInvoice` | |
| TC-17 | الجدول التالي | `main-path.spec.ts` |
| TC-18 | `AccessIT.everyRoleAgainstEveryEndpoint` للرفض | `permissions.spec.ts`، ومعه الرصيد |
| TC-19 | `UserManagementIT.theLastActiveAdminStays` | |
| TC-20 | `InvoiceIT.aStoppedOrUnknownProductIsRefusedInItsLine` | |
| TC-21 | `AccessIT.everyRoleAgainstEveryEndpoint` | `permissions.spec.ts` |
| TC-22 | `ProductImageIT.aFileThatIsNotAPhotoIsRefusedAndTheOldPhotoStays` | |
| TC-23 | `PastInvoiceIT.aPastInvoiceKeepsItsDateTheMomentOfEntryAndNoListPrice` للحفظ، و`CustomerAccountIT.aPastDateHasItsOldPlace` للكشف | `refusals.spec.ts` |
| TC-24 | `PaymentIT.aDayBeforeAPaidInvoiceIsRefused` للدفعة، و`PastInvoiceIT.aFutureDateIsRefusedOnBothSidesOfMidnight` للفاتورة | `refusals.spec.ts` للفاتورة |
| TC-25 | `PastInvoiceIT.aPastDateIsForAnAdminOnly` | `permissions.spec.ts` |
| TC-26 | `InvoiceIT.anotherPriceIsSavedOnlyAfterAConfirmation` | `refusals.spec.ts` |
| TC-27 | `PaymentIT.onlyTheChosenInvoiceIsPaid` | `refusals.spec.ts` |
| TC-28 | `PaymentIT.moreThanWhatRemainsOnTheChosenIsRefused` | `refusals.spec.ts` |
| TC-29 | `SetupIT.itIsRefusedOnceAUserExists`، و`routes.test.tsx`: `is closed and leads to the login once there is an account` | `first-setup.ts` |
| TC-30 | `InvoiceIT.theDiscountStaysAfterThePriceOfTheProductChanges` | `refusals.spec.ts` |
| TC-31 | `DebtorsIT.lateByTheLastPayment` | |
| TC-32 | `ReportsIT.moreInvoicesThanTheNumber` | |
| TC-33 | `ReportsIT.withoutFiltersTheDebtIsThatOfTheHomePage` | `main-path.spec.ts` |
| TC-34 | `ReportPdfIT.twoHundredLines` | |
| TC-35 | `OpeningBalanceIT.anOldDebtRaisesTheBalanceAndNotTheNumberOfInvoices` | `refusals.spec.ts` |
| TC-36 | `ProductIT.aCardWithoutItsFaceValueIsRefused` | |
| TC-37 | لا يُقاس دون متصفح | `screens.spec.ts`، و`first-setup.ts` لصفحتي الإعداد والدخول |
| TC-38 | `ReportPdfIT.theSamePermissionsAsThePage` | `permissions.spec.ts` |
| TC-39 | `routes.test.tsx`: `of %s is the first allowed section` و`shows only the allowed sections with %s, and refuses the others` | `permissions.spec.ts` |
| TC-40 | `PasswordChangeIT.theFifthWrongPasswordLocksWhereverItIsTyped`، وبالترتيب المذكور تمامًا `ResetAdminIT.afterALockFromTheChangePageTheTemporaryPasswordWorksThereToo` | |
| TC-45 | `ResetAdminIT.theTemporaryPasswordOpensALockedAccount` و`ResetAdminIT.anotherAccountIsRefused` | |
| TC-46 | `InvoiceSearchIT.theOrderIsTheNumberThenTheAmountThenTheRest` | |
| TC-47 | `InvoiceSearchIT.aPhoneFindsNothingForAReaderWhoMayNotSeeCustomers` | |
| TC-54 | `BrandNamesIT.aBrandOfANewProductAppearsByItselfAndItsNameWorksAtOnce` | `brand-names.spec.ts` |
| TC-55 | `GoogleDriveIT.eachAutomaticBackupIsUploadedOnceAndRestoresTheSameFile` و`EncryptedBackupTest` | |
| TC-56 | `GoogleDriveIT.anInterruptedUploadGoesOnAndEndsWithOneGoodCopy` و`GoogleDriveIT.aFullAccountAndAnEndedPermissionAreSaidAtOnce` و`GoogleDriveIT.aSlowUploadHoldsNothing` | |

## TC-17: سجل كل عملية

`AuditServiceIT.everyOperationInTheCoverageTableIsRecordedOnce` يفحص خدمة السجل نفسها لكل عملية. أما أن الشاشة تستدعيها بالقيم الصحيحة قبل وبعد، فتفحصه الاختبارات التالية.

| النوع | العملية | الاختبار |
| --- | --- | --- |
| CUSTOMER | إضافة | `CustomerManagementIT.aNewCustomerIsSavedCleanAndLogged` |
| CUSTOMER | تعديل | `CustomerManagementIT.anEditLogsOnlyWhatChanged` |
| CUSTOMER | إيقاف وتفعيل | `CustomerManagementIT.aCustomerIsDeactivatedAndActivatedAgain` |
| PRODUCT | إضافة | `ProductIT.aNewProductIsSavedAndLogged` |
| PRODUCT | تعديل السعر | `ProductIT.aNewPriceIsLoggedAloneAndOnce` |
| PRODUCT | إيقاف وتفعيل | `ProductIT.aProductIsStoppedAndActivatedAgainAndLoggedOnce` |
| PRODUCT | الصورة | `ProductImageIT.aNewPhotoReplacesTheFilesOfTheOldOne` و`ProductImageIT.aRemovedPhotoLeavesNothingAndIsLoggedOnce` |
| CATEGORY | إضافة | `CategoryIT.aNewCategoryIsSavedAndLogged` |
| CATEGORY | تعديل | `CategoryIT.aCategoryWithProductsIsRenamedAndLogged` |
| CATEGORY | حذف | `CategoryIT.anEmptyCategoryIsDeletedAndLogged` |
| INVOICE | إضافة | `InvoiceIT.anInvoiceIsSavedWithItsItemsAndItsLog` |
| INVOICE | دين قديم | `OpeningBalanceIT.anOldDebtIsLoggedWithItsType` |
| INVOICE | إلغاء | `InvoiceVoidIT.aVoidedInvoiceStaysAndNoLongerCounts` |
| INVOICE | تصحيح | `InvoiceVoidIT.theLogOfACorrectionHasBothSidesAndTheReason` |
| PAYMENT | إضافة | `PaymentIT.thePaymentGoesToTheOldestInvoiceFirst`، والدفعة الأولى `FirstPaymentIT.thePaymentIsSavedWithTheInvoice` |
| PAYMENT | إلغاء | `PaymentVoidIT.aVoidedPaymentStaysAndAllItsInvoicesAreOwedAgain` |
| PAYMENT | تصحيح | `PaymentVoidIT.aCorrectionVoidsTheWrongPaymentAndSavesTheRightOne` |
| USER | الإعداد الأول | `SetupIT.theAccountIsRecordedInTheAuditLogWithoutThePassword` |
| USER | إضافة | `UserManagementIT.aNewUserSignsInWithATemporaryPassword` |
| USER | الدور والصلاحيات | `UserManagementIT.theLogShowsTheRightsBeforeAndAfter` |
| USER | إيقاف وتفعيل | `UserManagementIT.aDeactivatedUserIsOutAtOnceAndComesBackWithTheSameRights` |
| USER | دخول | `LoginIT.aCorrectPasswordOpensASessionInTheDatabase` |
| USER | دخول فاشل وقفل | `LoginIT.theFifthWrongPasswordLocksForFifteenMinutes`، ومن صفحة تغيير كلمة السر `PasswordChangeIT.theFifthWrongPasswordLocksWhereverItIsTyped` |
| USER | كلمة السر | `PasswordChangeIT.theNewPasswordReplacesTheTemporaryOne`، والمؤقتة `UserManagementIT.aTemporaryPasswordOpensTheLockAndEndsTheSessions` و`ResetAdminIT.itIsRecordedWithoutThePassword` |
| SETTINGS | تعديل | `SettingsIT.aChangeIsCleanedSavedAndLogged` |
| BACKUP | نسخة ناجحة | `BackupIT.theListShowsTheNewestFirst` |
| BACKUP | حذف نسخة قديمة | `BackupIT.onlyOldCopiesOfOursAreDeletedAndOnlyAfterANewGoodOne` |
| BACKUP | استعادة | `RestoreIT.allTheDataComesBackAndTheWayBackWorksToo` |
| GOOGLE_DRIVE | ربط | `GoogleDriveIT.theConnectionIsCompleteOnlyAfterThePasswordIsSaved` |
| GOOGLE_DRIVE | فصل | `GoogleDriveIT.disconnectingForgetsTheKeysAndLeavesTheCopies` |
