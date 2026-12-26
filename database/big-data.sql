-- بيانات ضخمة مخترعة للقياس: 5,000 زبون و50,000 فاتورة مع سجل العمليات (NFR-03). التشغيل: scripts/measure-speed.sh
-- لقاعدة مؤقتة فقط. يرفض أي قاعدة لا ينتهي اسمها بـ _throwaway، وأي قاعدة فيها زبون أو فاتورة أو دفعة.
-- كل شيء في أمر واحد، فلا يُنفذ أي سطر بعد الرفض مهما كانت طريقة التشغيل.
DO $$
DECLARE
  today date := (now() AT TIME ZONE 'Asia/Amman')::date;
  seller bigint;
  given text[] := '{محمد,أحمد,خالد,ليث,عمر,إبراهيم,يوسف,سامر,رامي,باسل,سارة,رنا,هبة,آمنة,فاطمة,دانا,لينا,نور,مها,ريم}';
  family text[] := '{العلي,النمر,حداد,قاسم,عودة,زيدان,ناصر,الخطيب,عبيدات,الزعبي,حمدان,شاهين,منصور,السالم,بركات,عطية,خليل}';
BEGIN
  IF current_database() !~ '_throwaway$' THEN
    RAISE EXCEPTION 'refused: "%" is not a throwaway database', current_database();
  END IF;
  IF EXISTS (SELECT FROM customers) OR EXISTS (SELECT FROM invoices) OR EXISTS (SELECT FROM payments) THEN
    RAISE EXCEPTION 'refused: the database is not empty';
  END IF;

  SELECT min(id) INTO seller FROM users;
  IF seller IS NULL THEN
    INSERT INTO users (username, password_hash, full_name, role) VALUES ('big-data', '-', 'بيانات القياس', 'VIEWER')
      RETURNING id INTO seller;
  END IF;

  -- الموقوف 1 من كل 50، ومنهم من عليه دين
  INSERT INTO customers (full_name, phone, is_active)
    SELECT given[1 + n % 20] || ' ' || given[1 + n / 20 % 10] || ' ' || family[1 + n % 17],
           '079' || lpad(n::text, 7, '0'), n % 50 <> 7
    FROM generate_series(1, 5000) n;

  CREATE TEMP TABLE big ON COMMIT DROP AS
    SELECT n, c.id AS customer_id, today - n * 37 % 900 AS day,
           -- 1 من كل 10 زبائن سدد كل شيء، والباقي عليهم دين في 4 من كل 10 فواتير
           CASE WHEN n > 50000 THEN 'voided'
                WHEN n % 5000 % 10 = 0 OR (n + n / 5000) % 10 < 6 THEN 'paid'
                WHEN (n + n / 5000) % 10 < 9 THEN 'part'
                ELSE 'open' END AS state,
           5 + n % 40 + 0.250 AS price1, 10 + n % 300 AS price2
    FROM generate_series(1, 50500) n
    JOIN (SELECT id, row_number() OVER (ORDER BY id) AS no FROM customers) c ON c.no = 1 + n % 5000;

  INSERT INTO invoices (invoice_no, request_key, customer_id, type, invoice_date, due_date, total_amount,
      created_by, voided_at, voided_by, void_reason)
    SELECT 1000 + n, gen_random_uuid(), customer_id, 'SALE', day, CASE WHEN n % 4 = 0 THEN day + 60 END,
           2 * price1 + price2, seller, CASE WHEN state = 'voided' THEN now() END,
           CASE WHEN state = 'voided' THEN seller END, CASE WHEN state = 'voided' THEN 'خطأ' END
    FROM big ORDER BY day, n;
  INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price, list_price, line_total)
    SELECT i.id, p.id, p.name, l.quantity, l.price, l.price, l.quantity * l.price
    FROM big b
    JOIN invoices i ON i.invoice_no = 1000 + b.n
    CROSS JOIN LATERAL (VALUES (0, 2, b.price1), (1, 1, b.price2)) l(line, quantity, price)
    JOIN (SELECT id, name, row_number() OVER (ORDER BY id) AS no FROM products) p ON p.no = 1 + (b.n + l.line) % 250;

  -- دفعة كاملة، أو دفعتان جزئيتان، ودفعة ملغاة على بعض الفواتير
  CREATE TEMP TABLE big_paid ON COMMIT DROP AS
    SELECT row_number() OVER (ORDER BY least(today, b.day + p.after), b.n, p.after) AS no, i.id AS invoice_id,
           b.customer_id, least(today, b.day + p.after) AS day, p.amount, p.voided
    FROM big b
    JOIN invoices i ON i.invoice_no = 1000 + b.n
    CROSS JOIN LATERAL (VALUES
      (b.state = 'paid', b.n % 40, i.total_amount, false),
      (b.state = 'part', b.n % 40, 5.000, false),
      (b.state = 'part', 30 + b.n % 40, 3.500, false),
      (b.state = 'open' AND b.n % 3 = 0, 1, 4.000, true)) p(exists, after, amount, voided)
    WHERE p.exists;
  INSERT INTO payments (receipt_no, request_key, customer_id, amount, method, paid_at, created_by,
      voided_at, voided_by, void_reason)
    SELECT 1000 + no, gen_random_uuid(), customer_id, amount, 'CASH', day, seller,
           CASE WHEN voided THEN now() END, CASE WHEN voided THEN seller END, CASE WHEN voided THEN 'خطأ' END
    FROM big_paid ORDER BY no;
  INSERT INTO payment_allocations (payment_id, invoice_id, amount)
    SELECT p.id, b.invoice_id, b.amount FROM big_paid b JOIN payments p ON p.receipt_no = 1000 + b.no;

  -- قبل السجل، لأنه يقرأ كل هذه الجداول
  ANALYZE customers, invoices, invoice_items, payments, payment_allocations;

  -- سطر في السجل لكل إضافة وإلغاء، كما يكتبها AuditService
  INSERT INTO audit_logs (user_id, action, entity_type, entity_id, old_values, new_values, created_at)
    SELECT seller, action, entity_type, entity_id, old_values, new_values, day + time '12:00'
    FROM (
      SELECT 'CREATE' AS action, 'CUSTOMER' AS entity_type, id AS entity_id, today - 900 AS day,
             NULL::jsonb AS old_values, jsonb_build_object('fullName', full_name, 'phone', phone) AS new_values
      FROM customers
      UNION ALL
      SELECT 'CREATE', 'INVOICE', i.id, i.invoice_date, NULL,
             jsonb_build_object('invoiceNo', i.invoice_no, 'type', i.type, 'customerId', c.id,
               'customerName', c.full_name, 'invoiceDate', i.invoice_date, 'dueDate', i.due_date,
               'totalAmount', i.total_amount::text, 'items', (
                 SELECT jsonb_agg(jsonb_build_object('productId', t.product_id, 'description', t.description,
                   'quantity', t.quantity, 'unitPrice', t.unit_price::text, 'listPrice', t.list_price::text,
                   'lineTotal', t.line_total::text))
                 FROM invoice_items t WHERE t.invoice_id = i.id))
      FROM invoices i JOIN customers c ON c.id = i.customer_id
      UNION ALL
      SELECT 'CREATE', 'PAYMENT', p.id, p.paid_at, NULL,
             jsonb_build_object('receiptNo', p.receipt_no, 'customerId', c.id, 'customerName', c.full_name,
               'amount', p.amount::text, 'method', p.method, 'paidAt', p.paid_at, 'allocations', (
                 SELECT jsonb_agg(jsonb_build_object('invoiceId', i.id, 'invoiceNo', i.invoice_no,
                   'amount', a.amount::text))
                 FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id WHERE a.payment_id = p.id))
      FROM payments p JOIN customers c ON c.id = p.customer_id
      UNION ALL
      SELECT 'VOID', 'INVOICE', id, today,
             jsonb_build_object('status', 'UNPAID', 'remaining', total_amount::text),
             jsonb_build_object('status', 'VOIDED', 'remaining', NULL, 'reason', void_reason)
      FROM invoices WHERE voided_at IS NOT NULL
      UNION ALL
      SELECT 'VOID', 'PAYMENT', id, today,
             jsonb_build_object('status', 'ACTIVE', 'amount', amount::text),
             jsonb_build_object('status', 'VOIDED', 'amount', NULL, 'reason', void_reason)
      FROM payments WHERE voided_at IS NOT NULL) entries
    ORDER BY day, action, entity_id;

  PERFORM setval('invoice_no_seq', 1000 + 50500), setval('receipt_no_seq', 1000 + (SELECT max(no) FROM big_paid));
  ANALYZE audit_logs;
END $$;
