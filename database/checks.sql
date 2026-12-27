-- فحص سريع للقيود. شغّله على قاعدة فارغة بعد الـ migrations. ينتهي بـ ROLLBACK.
BEGIN;
INSERT INTO users (username, password_hash, full_name, role) VALUES ('owner', 'x', 'صاحب المحل', 'ADMIN');
INSERT INTO customers (full_name, phone) VALUES ('محمد العلي', '0790000101');
INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
  SELECT gen_random_uuid(), c.id, 'SALE', d, t, u.id FROM customers c, users u, (VALUES (date '2026-11-15', 90.000), (date '2026-12-01', 260.000)) v(d, t);
INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by) SELECT gen_random_uuid(), c.id, 50.000, 'CASH', '2026-12-25', u.id FROM customers c, users u;
INSERT INTO payment_allocations (payment_id, invoice_id, amount) SELECT p.id, (SELECT min(id) FROM invoices), 50.000 FROM payments p;
DO $$ DECLARE v numeric; BEGIN
  SELECT sum(remaining) INTO v FROM invoice_balances; ASSERT v = 300.000, 'balance after payment: ' || v;
  UPDATE payments SET voided_at = now(), voided_by = (SELECT id FROM users), void_reason = 'خطأ';
  SELECT sum(remaining) INTO v FROM invoice_balances; ASSERT v = 350.000, 'balance after void: ' || v;
END $$;
INSERT INTO audit_logs (action, entity_type) VALUES ('CREATE', 'INVOICE');
DO $$ BEGIN
  ASSERT NOT EXISTS (SELECT 1 FROM products p JOIN categories c ON c.id = p.category_id WHERE c.is_card <> (p.face_value IS NOT NULL)), 'BR-24';
END $$;
CREATE FUNCTION pg_temp.must_fail(q text) RETURNS void LANGUAGE plpgsql AS $$ BEGIN
  BEGIN EXECUTE q; EXCEPTION WHEN OTHERS THEN RETURN; END; RAISE EXCEPTION 'accepted but must fail: %', q; END $$;
SELECT pg_temp.must_fail(q) FROM (VALUES
  ($q$UPDATE audit_logs SET action = 'X'$q$), ($q$DELETE FROM audit_logs$q$), ($q$TRUNCATE audit_logs$q$),
  ($q$INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by) SELECT gen_random_uuid(), 1, 'SALE', '2026-12-01', 0, 1$q$),
  ($q$INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by) SELECT request_key, customer_id, type, invoice_date, total_amount, created_by FROM invoices LIMIT 1$q$),
  ($q$UPDATE invoices SET voided_at = now()$q$), ($q$UPDATE invoices SET due_date = invoice_date - 1$q$),
  ($q$INSERT INTO user_permissions (user_id, resource, can_create) SELECT id, 'INVOICES', true FROM users$q$),
  ($q$INSERT INTO user_permissions (user_id, resource, can_view, can_edit) SELECT id, 'REPORTS', true, true FROM users$q$),
  ($q$INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price, line_total) SELECT min(i.id), min(p.id), 'x', 2, 5, 9 FROM invoices i, products p$q$),
  ($q$INSERT INTO invoice_drafts (request_key, content, created_by) SELECT gen_random_uuid(), '[]', id FROM users$q$),
  ($q$INSERT INTO invoice_drafts (request_key, content, created_by) SELECT gen_random_uuid(), jsonb_build_object('x', repeat('x', 65536)), id FROM users$q$),
  ($q$INSERT INTO invoice_drafts (request_key, content, created_by) SELECT '00000000-0000-4000-8000-000000000001', '{}', id FROM users, generate_series(1, 2)$q$),
  ($q$INSERT INTO brand_names (brand, names) VALUES ('SAMSUNG', '')$q$), ($q$INSERT INTO brand_names (brand, names) VALUES (' ', '')$q$),
  ($q$INSERT INTO settings (id) VALUES (2)$q$), ($q$DELETE FROM categories WHERE id = (SELECT min(category_id) FROM products)$q$)
) t(q);
SELECT 'all checks passed' AS result, (SELECT count(*) FROM products) AS products;
ROLLBACK;
