-- وقت آخر تعديل لبيانات الحساب وصلاحياته، أو التصنيف، فلا يمحو مستخدم ما حفظه غيره (#151).
-- لا يتغير مع الدخول أو كلمة السر أو الإيقاف. الصفوف الموجودة تأخذ وقت الترقية.
ALTER TABLE users ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE categories ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
