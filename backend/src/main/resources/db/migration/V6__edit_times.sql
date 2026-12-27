-- وقت آخر تعديل لبيانات الزبون أو السلعة، فلا يمحو مستخدم ما حفظه غيره (#145).
-- لا يتغير مع فاتورة أو دفعة أو صورة أو إيقاف. الصفوف الموجودة تأخذ وقت الترقية.
ALTER TABLE customers ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE products ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
