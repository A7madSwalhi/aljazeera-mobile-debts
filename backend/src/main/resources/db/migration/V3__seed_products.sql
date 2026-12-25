-- بيانات أولية للسلع: الجزيرة موبيل
-- PostgreSQL. يشغّله Flyway مرة واحدة. إعادة تشغيله لا تكرر السلع ولا تغيّر أسعارًا عدّلتها.
-- الأجهزة: أسعار متاجر أردنية وقت البحث (25/12/2026)، وليست أسعارًا رسمية من الشركات المصنّعة. المصدر مكتوب فوق كل مجموعة.
-- الأجهزة النافدة والموديلات الأقدم مضافة موقوفة (is_active = false). فعّل ما تبيعه منها من شاشة السلع.
-- البطاقات: السعر = قيمة الرصيد × الضريبة. صوت 1.4616، صوت وإنترنت مناصفة 1.3108، إنترنت 1.16. مقرّب لأقرب قرش.



INSERT INTO categories (name, is_card) VALUES ('أجهزة خلوية', false), ('بطاقات صوت', true), ('بطاقات صوت وإنترنت', true), ('بطاقات إنترنت', true)
ON CONFLICT (name) DO NOTHING;

CREATE TEMP TABLE seed (name text, brand text, category text, face_value numeric(12,3), price numeric(12,3), is_active boolean) ON COMMIT DROP;


-- Apple، المصدر: eStore، موزع Apple معتمد estorejo.com
INSERT INTO seed VALUES
  ('Apple iPhone 18 Pro Max 256GB', 'Apple', 'أجهزة خلوية', NULL, 1299.000, true),
  ('Apple iPhone 18 Pro 256GB', 'Apple', 'أجهزة خلوية', NULL, 1199.000, true),
  ('Apple iPhone Air 256GB', 'Apple', 'أجهزة خلوية', NULL, 949.000, true),
  ('Apple iPhone Duo 256GB', 'Apple', 'أجهزة خلوية', NULL, 2099.000, true),
  ('Apple iPhone 17 256GB', 'Apple', 'أجهزة خلوية', NULL, 889.000, true),
  ('Apple iPhone 16 Plus 128GB', 'Apple', 'أجهزة خلوية', NULL, 899.000, true),
  ('Apple iPhone 16 128GB', 'Apple', 'أجهزة خلوية', NULL, 789.000, true),
  ('Apple iPhone 16e 128GB', 'Apple', 'أجهزة خلوية', NULL, 599.000, true),
  ('Apple iPhone 15 128GB', 'Apple', 'أجهزة خلوية', NULL, 689.000, true);

-- Apple، المصدر: DNA dna.jo
INSERT INTO seed VALUES
  ('Apple iPhone 18 Pro Max 512GB', 'Apple', 'أجهزة خلوية', NULL, 1499.000, true),
  ('Apple iPhone 18 Pro 512GB', 'Apple', 'أجهزة خلوية', NULL, 1399.000, true),
  ('Apple iPhone 17 Pro Max 256GB', 'Apple', 'أجهزة خلوية', NULL, 1119.000, true);

-- Samsung، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Samsung Galaxy S26 Ultra 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 999.000, true),
  ('Samsung Galaxy S26 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 649.000, true),
  ('Samsung Galaxy S25 Ultra 512GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 879.000, true),
  ('Samsung Galaxy S25 Ultra 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 699.000, true),
  ('Samsung Galaxy A57 512GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 560.000, true),
  ('Samsung Galaxy A57 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 459.000, true),
  ('Samsung Galaxy A57 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 409.000, true),
  ('Samsung Galaxy A37 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 415.000, true),
  ('Samsung Galaxy A37 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 365.000, true),
  ('Samsung Galaxy A37 128GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 315.000, true),
  ('Samsung Galaxy A37 128GB / 6GB', 'Samsung', 'أجهزة خلوية', NULL, 259.000, true),
  ('Samsung Galaxy A27 5G 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 315.000, true),
  ('Samsung Galaxy A27 5G 128GB / 6GB', 'Samsung', 'أجهزة خلوية', NULL, 239.000, true),
  ('Samsung Galaxy A17 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 199.000, true),
  ('Samsung Galaxy A17 128GB / 4GB', 'Samsung', 'أجهزة خلوية', NULL, 125.000, true),
  ('Samsung Galaxy A16 128GB / 4GB', 'Samsung', 'أجهزة خلوية', NULL, 135.000, true),
  ('Samsung Galaxy A07 128GB / 6GB', 'Samsung', 'أجهزة خلوية', NULL, 129.000, true),
  ('Samsung Galaxy A07 128GB / 4GB', 'Samsung', 'أجهزة خلوية', NULL, 119.000, true);

-- Samsung، المصدر: jo-cell.com
INSERT INTO seed VALUES
  ('Samsung Galaxy S26+ 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 849.000, true);

-- Samsung، المصدر: action.jo
INSERT INTO seed VALUES
  ('Samsung Galaxy Z Fold7', 'Samsung', 'أجهزة خلوية', NULL, 1399.000, true),
  ('Samsung Galaxy Z Flip7', 'Samsung', 'أجهزة خلوية', NULL, 799.000, true),
  ('Samsung Galaxy A26', 'Samsung', 'أجهزة خلوية', NULL, 155.000, true);

-- Xiaomi، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Xiaomi Redmi Note 17 Pro Max 5G 512GB / 8GB', 'Xiaomi', 'أجهزة خلوية', NULL, 445.000, true),
  ('Xiaomi Redmi Note 17 Pro Max 5G 256GB / 8GB', 'Xiaomi', 'أجهزة خلوية', NULL, 389.000, true),
  ('Xiaomi Redmi Note 17 Pro 5G 256GB / 12GB', 'Xiaomi', 'أجهزة خلوية', NULL, 325.000, true),
  ('Xiaomi Redmi Note 17 Pro 5G 256GB / 6GB', 'Xiaomi', 'أجهزة خلوية', NULL, 279.000, true),
  ('Xiaomi Redmi Note 17 5G 256GB / 8GB', 'Xiaomi', 'أجهزة خلوية', NULL, 244.000, true),
  ('Xiaomi Redmi Note 15 Pro Plus 5G 512GB / 12GB', 'Xiaomi', 'أجهزة خلوية', NULL, 379.000, true),
  ('Xiaomi Redmi Note 15 Pro 5G 256GB / 8GB', 'Xiaomi', 'أجهزة خلوية', NULL, 269.000, true),
  ('Xiaomi Redmi Note 15 Pro 4G 512GB / 12GB', 'Xiaomi', 'أجهزة خلوية', NULL, 249.000, true),
  ('Xiaomi Redmi 17 5G 128GB / 4GB', 'Xiaomi', 'أجهزة خلوية', NULL, 149.000, true),
  ('Xiaomi Redmi 17 4G 128GB / 6GB', 'Xiaomi', 'أجهزة خلوية', NULL, 149.000, true),
  ('Xiaomi Redmi 17 128GB / 4GB', 'Xiaomi', 'أجهزة خلوية', NULL, 135.000, true),
  ('Xiaomi Redmi 15C 4G 256GB / 8GB', 'Xiaomi', 'أجهزة خلوية', NULL, 145.000, true),
  ('Xiaomi Redmi 15C 5G 128GB / 4GB', 'Xiaomi', 'أجهزة خلوية', NULL, 119.000, true),
  ('Xiaomi Redmi A7 Pro 64GB / 4GB', 'Xiaomi', 'أجهزة خلوية', NULL, 85.000, true);

-- Honor، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Honor 600 Pro 5G 512GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 539.000, true),
  ('Honor 600 5G 256GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 359.000, true),
  ('Honor 600 5G 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 315.000, true),
  ('Honor 600 Lite 5G 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 199.000, true),
  ('Honor X9e Pro 5G 256GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 349.000, true),
  ('Honor X9d 256GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 259.000, true),
  ('Honor X9d 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 239.000, true),
  ('Honor X8d 512GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 179.000, true),
  ('Honor X8d 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 169.000, true),
  ('Honor X7e Plus 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 179.000, true),
  ('Honor X7e Plus 128GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 159.000, true),
  ('Honor X7e 256GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 139.000, true),
  ('Honor X7e 128GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 129.000, true),
  ('Honor X7d 5G 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 165.000, true),
  ('Honor X7d 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 155.000, true),
  ('Honor X5c 64GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 83.000, true),
  ('Honor Play 20A 128GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 87.000, true),
  ('Honor Play 20A 64GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 74.000, true),
  ('Honor Choice T10 64GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 64.000, true);

-- Oppo، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Oppo Reno 16 Pro 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 539.000, true),
  ('Oppo Reno 16 5G 256GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 439.000, true),
  ('Oppo Reno 16F 5G 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 339.000, true),
  ('Oppo Reno 15F 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 330.000, true),
  ('Oppo A6 Pro 4G 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 260.000, true),
  ('Oppo A6 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 179.000, true),
  ('Oppo A6K 256GB / 6GB', 'Oppo', 'أجهزة خلوية', NULL, 165.000, true),
  ('Oppo A6X 256GB / 4GB', 'Oppo', 'أجهزة خلوية', NULL, 150.000, true),
  ('Oppo A6X 128GB / 4GB', 'Oppo', 'أجهزة خلوية', NULL, 125.000, true),
  ('Oppo A6c 4G 128GB / 4GB', 'Oppo', 'أجهزة خلوية', NULL, 125.000, true);

-- Realme، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Realme 16 Pro 512GB / 8GB', 'Realme', 'أجهزة خلوية', NULL, 349.000, true),
  ('Realme 15 Pro 512GB / 12GB', 'Realme', 'أجهزة خلوية', NULL, 339.000, true),
  ('Realme 14 Pro 256GB / 12GB', 'Realme', 'أجهزة خلوية', NULL, 259.000, true),
  ('Realme 15T 512GB / 12GB', 'Realme', 'أجهزة خلوية', NULL, 225.000, true),
  ('Realme 15T 256GB / 12GB', 'Realme', 'أجهزة خلوية', NULL, 209.000, true),
  ('Realme C85 Pro 256GB / 8GB', 'Realme', 'أجهزة خلوية', NULL, 209.000, true),
  ('Realme C100 256GB / 8GB', 'Realme', 'أجهزة خلوية', NULL, 189.000, true),
  ('Realme C100X 256GB / 6GB', 'Realme', 'أجهزة خلوية', NULL, 170.000, true),
  ('Realme C100i 128GB / 4GB', 'Realme', 'أجهزة خلوية', NULL, 115.000, true),
  ('Realme C100i 64GB / 4GB', 'Realme', 'أجهزة خلوية', NULL, 95.000, true);

-- Tecno، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Tecno Pova 8 Pro 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 339.000, true),
  ('Tecno Camon 50 Ultra 256GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 319.000, true),
  ('Tecno Camon 50 Pro 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 285.000, true),
  ('Tecno Pova 8 5G 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 259.000, true),
  ('Tecno Camon 40 Pro 5G', 'Tecno', 'أجهزة خلوية', NULL, 235.000, true),
  ('Tecno Pova Curve 2 5G 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 229.000, true),
  ('Tecno Spark 50 Pro 256GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 169.000, true),
  ('Tecno Spark 50 256GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 149.000, true),
  ('Tecno Spark 50C 128GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 129.000, true),
  ('Tecno Pop 20C 128GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 105.000, true),
  ('Tecno Pop 20C 64GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 89.000, true),
  ('Tecno Spark Go 3 128GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 99.000, true),
  ('Tecno Spark Go 3 64GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 89.000, true);

-- Infinix، المصدر: متجر هاواي للاتصالات h4mjo.com
INSERT INTO seed VALUES
  ('Infinix Note 60 Pro 256GB / 12GB', 'Infinix', 'أجهزة خلوية', NULL, 356.000, true),
  ('Infinix Note 60 Pro 256GB / 8GB', 'Infinix', 'أجهزة خلوية', NULL, 319.000, true),
  ('Infinix Note Edge 5G 256GB', 'Infinix', 'أجهزة خلوية', NULL, 209.000, true),
  ('Infinix Hot 70 256GB / 6GB', 'Infinix', 'أجهزة خلوية', NULL, 159.000, true),
  ('Infinix Smart 20 256GB / 4GB', 'Infinix', 'أجهزة خلوية', NULL, 129.000, true),
  ('Infinix Smart 20 128GB / 4GB', 'Infinix', 'أجهزة خلوية', NULL, 109.000, true),
  ('Infinix Smart 20 64GB / 4GB', 'Infinix', 'أجهزة خلوية', NULL, 89.000, true);

-- Samsung، المصدر: كرمة للتقنية karmahtech.com
INSERT INTO seed VALUES
  ('Samsung Galaxy S26 FE 5G 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 450.000, true),
  ('Samsung Galaxy A56 5G 256GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 370.000, true),
  ('Samsung Galaxy A56 5G 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 330.000, true),
  ('Samsung Galaxy A56 5G 128GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 300.000, true),
  ('Samsung Galaxy A36 5G 128GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 250.000, true),
  ('Samsung Galaxy A17 128GB / 6GB', 'Samsung', 'أجهزة خلوية', NULL, 145.000, true),
  ('Samsung Galaxy A08 128GB / 6GB', 'Samsung', 'أجهزة خلوية', NULL, 139.000, true),
  ('Samsung Galaxy A08 128GB / 4GB', 'Samsung', 'أجهزة خلوية', NULL, 129.000, true),
  ('Samsung Galaxy A08 64GB / 4GB', 'Samsung', 'أجهزة خلوية', NULL, 99.000, true);

-- Samsung، المصدر: iService iservicejo.com
INSERT INTO seed VALUES
  ('Samsung Galaxy A18 4G', 'Samsung', 'أجهزة خلوية', NULL, 145.000, true),
  ('Samsung Galaxy A17 5G', 'Samsung', 'أجهزة خلوية', NULL, 152.000, true);

-- Honor، المصدر: jo-cell.com
INSERT INTO seed VALUES
  ('Honor Magic V3', 'Honor', 'أجهزة خلوية', NULL, 1299.000, true),
  ('Honor Magic8 Pro', 'Honor', 'أجهزة خلوية', NULL, 799.000, true),
  ('Honor Magic7 Pro', 'Honor', 'أجهزة خلوية', NULL, 759.000, true);

-- Honor، المصدر: action.jo
INSERT INTO seed VALUES
  ('Honor X9e Pro', 'Honor', 'أجهزة خلوية', NULL, 285.000, true);

-- Tecno، المصدر: كرمة للتقنية karmahtech.com
INSERT INTO seed VALUES
  ('Tecno Spark 50 128GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 119.000, true);

-- Samsung، المصدر: iService iservicejo.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Samsung Galaxy S25 FE', 'Samsung', 'أجهزة خلوية', NULL, 299.000, false);

-- Samsung، المصدر: labeb.com jo.labeb.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Samsung Galaxy S25 512GB / 12GB', 'Samsung', 'أجهزة خلوية', NULL, 566.000, false),
  ('Samsung Galaxy S24 FE 256GB / 8GB', 'Samsung', 'أجهزة خلوية', NULL, 349.000, false);

-- Samsung، المصدر: phonesjo.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Samsung Galaxy A06 64GB', 'Samsung', 'أجهزة خلوية', NULL, 110.000, false);

-- Samsung، المصدر: إعلان بيع محلي، راجع السعر (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Samsung Galaxy Z Flip7 FE 256GB', 'Samsung', 'أجهزة خلوية', NULL, 385.000, false);

-- Honor، المصدر: أورنج الأردن eshop.orange.jo (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Honor X6c 256GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 95.000, false),
  ('Honor X5c Plus 128GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 79.000, false);

-- Honor، المصدر: jo-cell.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Honor Magic V5 512GB / 16GB', 'Honor', 'أجهزة خلوية', NULL, 1309.000, false),
  ('Honor Magic V2 512GB / 16GB', 'Honor', 'أجهزة خلوية', NULL, 809.000, false),
  ('Honor Magic6 Pro 512GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 759.000, false),
  ('Honor Magic5 Pro 5G 512GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 859.000, false),
  ('Honor 400 Pro', 'Honor', 'أجهزة خلوية', NULL, 469.000, false),
  ('Honor 400', 'Honor', 'أجهزة خلوية', NULL, 279.000, false),
  ('Honor 400 Lite 256GB', 'Honor', 'أجهزة خلوية', NULL, 179.000, false),
  ('Honor 200 Pro', 'Honor', 'أجهزة خلوية', NULL, 469.000, false),
  ('Honor 200', 'Honor', 'أجهزة خلوية', NULL, 299.000, false),
  ('Honor 90 512GB / 12GB', 'Honor', 'أجهزة خلوية', NULL, 369.000, false),
  ('Honor 90 Lite 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 189.000, false),
  ('Honor 50 5G', 'Honor', 'أجهزة خلوية', NULL, 394.000, false),
  ('Honor 50 Lite', 'Honor', 'أجهزة خلوية', NULL, 209.000, false),
  ('Honor X9c', 'Honor', 'أجهزة خلوية', NULL, 229.000, false),
  ('Honor X9c Smart', 'Honor', 'أجهزة خلوية', NULL, 189.000, false),
  ('Honor X9b', 'Honor', 'أجهزة خلوية', NULL, 229.000, false),
  ('Honor X9a 256GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 239.000, false),
  ('Honor X8c', 'Honor', 'أجهزة خلوية', NULL, 149.000, false),
  ('Honor X8b', 'Honor', 'أجهزة خلوية', NULL, 195.000, false),
  ('Honor X8a 128GB / 8GB', 'Honor', 'أجهزة خلوية', NULL, 169.000, false),
  ('Honor X8a 128GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 149.000, false),
  ('Honor X7c', 'Honor', 'أجهزة خلوية', NULL, 115.000, false),
  ('Honor X7b 256GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 135.000, false),
  ('Honor X7a 128GB / 6GB', 'Honor', 'أجهزة خلوية', NULL, 125.000, false),
  ('Honor X7a 128GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 119.000, false),
  ('Honor X6b', 'Honor', 'أجهزة خلوية', NULL, 69.000, false),
  ('Honor X6a 128GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 89.000, false),
  ('Honor X6 128GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 109.000, false),
  ('Honor X5b Plus', 'Honor', 'أجهزة خلوية', NULL, 56.000, false),
  ('Honor X5b', 'Honor', 'أجهزة خلوية', NULL, 49.000, false),
  ('Honor X5 Plus 64GB / 4GB', 'Honor', 'أجهزة خلوية', NULL, 80.000, false);

-- Oppo، المصدر: jo-cell.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Oppo Reno 14 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 439.000, false),
  ('Oppo Reno 13 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 429.000, false),
  ('Oppo Reno 13F 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 299.000, false),
  ('Oppo Reno 12 5G 512GB', 'Oppo', 'أجهزة خلوية', NULL, 339.000, false),
  ('Oppo Reno 12F 5G 256GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 255.000, false),
  ('Oppo Reno 12F 4G 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 205.000, false),
  ('Oppo A5 Pro 256GB', 'Oppo', 'أجهزة خلوية', NULL, 165.000, false),
  ('Oppo A5 128GB / 6GB', 'Oppo', 'أجهزة خلوية', NULL, 125.000, false),
  ('Oppo A60 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 155.000, false),
  ('Oppo A40m 256GB / 8GB', 'Oppo', 'أجهزة خلوية', NULL, 129.000, false),
  ('Oppo A3 128GB', 'Oppo', 'أجهزة خلوية', NULL, 115.000, false),
  ('Oppo A3x 128GB / 4GB', 'Oppo', 'أجهزة خلوية', NULL, 85.000, false);

-- Oppo، المصدر: action.jo (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Oppo Reno 13 Pro 5G 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 482.000, false);

-- Oppo، المصدر: سعر تقديري phones7.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Oppo Find X9 Pro 512GB / 16GB', 'Oppo', 'أجهزة خلوية', NULL, 1030.000, false),
  ('Oppo Reno 15 Pro 512GB / 12GB', 'Oppo', 'أجهزة خلوية', NULL, 549.000, false);

-- Oppo، المصدر: إعلان بيع محلي، راجع السعر (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Oppo Find X9 Ultra', 'Oppo', 'أجهزة خلوية', NULL, 1300.000, false),
  ('Oppo A5 Pro 5G', 'Oppo', 'أجهزة خلوية', NULL, 160.000, false);

-- Tecno، المصدر: iService iservicejo.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Tecno Phantom V Fold2 5G', 'Tecno', 'أجهزة خلوية', NULL, 899.000, false),
  ('Tecno Spark 40 5G', 'Tecno', 'أجهزة خلوية', NULL, 125.000, false),
  ('Tecno Spark 40C', 'Tecno', 'أجهزة خلوية', NULL, 110.000, false),
  ('Tecno Spark 30C 5G', 'Tecno', 'أجهزة خلوية', NULL, 88.000, false);

-- Tecno، المصدر: كرمة للتقنية karmahtech.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Tecno Spark Slim 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 145.000, false);

-- Tecno، المصدر: jo-cell.com (نافد أو موديل أقدم، مضاف موقوفًا)
INSERT INTO seed VALUES
  ('Tecno Phantom V Fold 512GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 899.000, false),
  ('Tecno Phantom V Flip2 5G', 'Tecno', 'أجهزة خلوية', NULL, 499.000, false),
  ('Tecno Phantom V Flip 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 499.000, false),
  ('Tecno Phantom X2 Pro 5G', 'Tecno', 'أجهزة خلوية', NULL, 349.000, false),
  ('Tecno Camon 40 Pro', 'Tecno', 'أجهزة خلوية', NULL, 179.000, false),
  ('Tecno Camon 30 Premier 5G 512GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 379.000, false),
  ('Tecno Camon 30 5G 512GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 239.000, false),
  ('Tecno Camon 30S Pro 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 179.000, false),
  ('Tecno Camon 20 Premier 5G 512GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 239.000, false),
  ('Tecno Camon 20 Pro 5G 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 179.000, false),
  ('Tecno Camon 19 Pro 5G', 'Tecno', 'أجهزة خلوية', NULL, 299.000, false),
  ('Tecno Camon 19 Pro', 'Tecno', 'أجهزة خلوية', NULL, 199.000, false),
  ('Tecno Pova 7 Ultra 5G 256GB / 12GB', 'Tecno', 'أجهزة خلوية', NULL, 289.000, false),
  ('Tecno Pova 7 5G 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 169.000, false),
  ('Tecno Pova 5 Pro 5G', 'Tecno', 'أجهزة خلوية', NULL, 139.000, false),
  ('Tecno Pova 4 Pro', 'Tecno', 'أجهزة خلوية', NULL, 179.000, false),
  ('Tecno Pova 4 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 159.000, false),
  ('Tecno Spark 30 Pro', 'Tecno', 'أجهزة خلوية', NULL, 129.000, false),
  ('Tecno Spark 30 5G', 'Tecno', 'أجهزة خلوية', NULL, 120.000, false),
  ('Tecno Spark 30C', 'Tecno', 'أجهزة خلوية', NULL, 76.000, false),
  ('Tecno Spark 20 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 99.000, false),
  ('Tecno Spark 10 Pro 256GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 108.000, false),
  ('Tecno Spark 10 5G 128GB / 8GB', 'Tecno', 'أجهزة خلوية', NULL, 119.000, false),
  ('Tecno Spark 10C', 'Tecno', 'أجهزة خلوية', NULL, 77.000, false),
  ('Tecno Spark Go 2', 'Tecno', 'أجهزة خلوية', NULL, 59.000, false),
  ('Tecno Spark Go 2023 64GB / 4GB', 'Tecno', 'أجهزة خلوية', NULL, 72.000, false),
  ('Tecno Spark Go 2023 64GB / 3GB', 'Tecno', 'أجهزة خلوية', NULL, 61.000, false);

-- Zain، بطاقات صوت
INSERT INTO seed VALUES
  ('زين فويس 0.5 دينار', 'Zain', 'بطاقات صوت', 0.500, 0.730, true),
  ('زين فويس 1 دينار', 'Zain', 'بطاقات صوت', 1.000, 1.460, true),
  ('زين فويس 3 دينار', 'Zain', 'بطاقات صوت', 3.000, 4.380, true),
  ('زين فويس 5 دينار', 'Zain', 'بطاقات صوت', 5.000, 7.310, true),
  ('زين فويس 12 دينار', 'Zain', 'بطاقات صوت', 12.000, 17.540, true);

-- Zain، بطاقات صوت وإنترنت
INSERT INTO seed VALUES
  ('زين ميكس 3.25+3.25', 'Zain', 'بطاقات صوت وإنترنت', 6.500, 8.520, true),
  ('زين ميكس 3.75+3.75', 'Zain', 'بطاقات صوت وإنترنت', 7.500, 9.830, true),
  ('زين ميكس 4+4', 'Zain', 'بطاقات صوت وإنترنت', 8.000, 10.490, true),
  ('زين ميكس 4.25+4.25', 'Zain', 'بطاقات صوت وإنترنت', 8.500, 11.140, true),
  ('زين ميكس 4.5+4.5', 'Zain', 'بطاقات صوت وإنترنت', 9.000, 11.800, true),
  ('زين ميكس 5.5+5.5', 'Zain', 'بطاقات صوت وإنترنت', 11.000, 14.420, true),
  ('زين ميكس 6+6', 'Zain', 'بطاقات صوت وإنترنت', 12.000, 15.730, true);

-- Orange، بطاقات صوت
INSERT INTO seed VALUES
  ('أورنج عادي 5 دينار', 'Orange', 'بطاقات صوت', 5.000, 7.310, true),
  ('أورنج عادي 12 دينار', 'Orange', 'بطاقات صوت', 12.000, 17.540, true),
  ('أورنج عادي 22 دينار', 'Orange', 'بطاقات صوت', 22.000, 32.160, true),
  ('أورنج عادي 32 دينار', 'Orange', 'بطاقات صوت', 32.000, 46.770, true);

-- Orange، بطاقات صوت وإنترنت
INSERT INTO seed VALUES
  ('أورنج نص بنص 1 دينار', 'Orange', 'بطاقات صوت وإنترنت', 1.000, 1.310, true),
  ('أورنج نص بنص 2 دينار', 'Orange', 'بطاقات صوت وإنترنت', 2.000, 2.620, true),
  ('أورنج نص بنص 3 دينار', 'Orange', 'بطاقات صوت وإنترنت', 3.000, 3.930, true),
  ('أورنج نص بنص 5 دينار', 'Orange', 'بطاقات صوت وإنترنت', 5.000, 6.550, true),
  ('أورنج نص بنص 6 دينار', 'Orange', 'بطاقات صوت وإنترنت', 6.000, 7.860, true),
  ('أورنج نص بنص 7 دينار', 'Orange', 'بطاقات صوت وإنترنت', 7.000, 9.180, true),
  ('أورنج نص بنص 8 دينار', 'Orange', 'بطاقات صوت وإنترنت', 8.000, 10.490, true),
  ('أورنج نص بنص 9 دينار', 'Orange', 'بطاقات صوت وإنترنت', 9.000, 11.800, true),
  ('أورنج نص بنص 10 دينار', 'Orange', 'بطاقات صوت وإنترنت', 10.000, 13.110, true),
  ('أورنج نص بنص 11 دينار', 'Orange', 'بطاقات صوت وإنترنت', 11.000, 14.420, true),
  ('أورنج نص بنص 12 دينار', 'Orange', 'بطاقات صوت وإنترنت', 12.000, 15.730, true),
  ('أورنج نص بنص 13 دينار', 'Orange', 'بطاقات صوت وإنترنت', 13.000, 17.040, true);

-- Orange، بطاقات إنترنت
INSERT INTO seed VALUES
  ('أورنج إنترنت 10 دينار', 'Orange', 'بطاقات إنترنت', 10.000, 11.600, true),
  ('أورنج إنترنت 12 دينار', 'Orange', 'بطاقات إنترنت', 12.000, 13.920, true),
  ('أورنج إنترنت 15 دينار', 'Orange', 'بطاقات إنترنت', 15.000, 17.400, true);

-- Umniah، بطاقات صوت وإنترنت
INSERT INTO seed VALUES
  ('أمنية سمارت 1 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 1.000, 1.310, true),
  ('أمنية سمارت 3 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 3.000, 3.930, true),
  ('أمنية سمارت 5 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 5.000, 6.550, true),
  ('أمنية سمارت 6.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 6.850, 8.980, true),
  ('أمنية سمارت 7.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 7.850, 10.290, true),
  ('أمنية سمارت 8.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 8.850, 11.600, true),
  ('أمنية سمارت 9.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 9.850, 12.910, true),
  ('أمنية سمارت 10.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 10.850, 14.220, true),
  ('أمنية سمارت 13.85 دينار', 'Umniah', 'بطاقات صوت وإنترنت', 13.850, 18.150, true);

INSERT INTO products (category_id, name, brand, face_value, default_price, is_active)
SELECT c.id, s.name, s.brand, s.face_value, s.price, s.is_active
FROM seed s JOIN categories c ON c.name = s.category
WHERE NOT EXISTS (SELECT 1 FROM products p WHERE p.name = s.name);

