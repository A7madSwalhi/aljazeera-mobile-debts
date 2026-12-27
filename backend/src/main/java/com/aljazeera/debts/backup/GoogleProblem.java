package com.aljazeera.debts.backup;

/** Why Google did not do what was asked. The text is for the ADMIN. */
enum GoogleProblem {
  /** The permission or the client ID was taken away, or expired. Only connecting again helps. */
  ENDED("انتهى الربط مع Google Drive"),
  FULL("مساحة حساب Google ممتلئة"),
  UNREACHABLE("تعذر الاتصال بـ Google. تأكد من الإنترنت"),
  /** Too many requests, or an error of its own. */
  BUSY("خدمة Google لا تعمل الآن"),
  /** The project of the client ID may not use Drive yet. */
  DRIVE_OFF("خدمة Google Drive API غير مفعلة في مشروعك على Google"),
  INCOMPLETE("وصل الملف إلى Google Drive ناقصًا"),
  REFUSED("رفضت Google الطلب"),
  /** The disk or the backup file, and not Google. */
  LOCAL("تعذر تجهيز الملف المشفر على هذا الجهاز. راجع المساحة الفارغة وحالة النسخة");

  private final String text;

  GoogleProblem(String text) {
    this.text = text;
  }

  String text() {
    return text;
  }
}
