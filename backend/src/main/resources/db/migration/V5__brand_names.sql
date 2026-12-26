-- أسماء البحث لكل شركة (FR-24): "سامسونج" تجد سلع Samsung. يديرها ADMIN من الإعدادات.
-- products.brand يبقى نصًا كما كُتب، والربط به دون تمييز حالة الأحرف. لذلك لا مفتاح خارجي،
-- وتبقى أسماء شركة لم تعد لها سلع.
CREATE TABLE brand_names (
  id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  brand   varchar(50)  NOT NULL CHECK (btrim(brand) <> ''),
  -- كما كُتبت وبينها "، ". حتى 10 أسماء، كل منها 50 حرفًا
  names   varchar(518) NOT NULL,
  -- يزيد مع كل تعديل، فلا يمحو مستخدم ما حفظه غيره
  version integer      NOT NULL DEFAULT 1 CHECK (version > 0)
);

CREATE UNIQUE INDEX uq_brand_names_brand ON brand_names (lower(brand));

INSERT INTO brand_names (brand, names) VALUES
  ('Apple', 'ابل، ايفون'),
  ('Samsung', 'سامسونج، جالكسي'),
  ('Xiaomi', 'شاومي، ريدمي'),
  ('Honor', 'هونر'),
  ('Oppo', 'اوبو'),
  ('Realme', 'ريلمي'),
  ('Tecno', 'تكنو'),
  ('Infinix', 'انفنكس'),
  ('Zain', 'زين'),
  ('Orange', 'اورنج، أورانج'),
  ('Umniah', 'امنية');
