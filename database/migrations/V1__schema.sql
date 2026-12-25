-- الجزيرة موبيل: المخطط الأساسي (PostgreSQL)
-- المبالغ numeric(12,3) بالدينار. لا يوجد عمود رصيد: الرصيد يُحسب من الحركات.

CREATE TABLE users (
  id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username             varchar(30)  NOT NULL UNIQUE,
  password_hash        varchar(100) NOT NULL,
  full_name            varchar(100) NOT NULL,
  role                 varchar(20)  NOT NULL CHECK (role IN ('ADMIN', 'VIEWER', 'CUSTOM')),
  is_active            boolean      NOT NULL DEFAULT true,
  must_change_password boolean      NOT NULL DEFAULT true,
  failed_attempts      integer      NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
  locked_until         timestamptz,
  created_at           timestamptz  NOT NULL DEFAULT now(),
  CHECK (username = lower(username))
);

CREATE TABLE user_permissions (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id    bigint      NOT NULL REFERENCES users (id),
  resource   varchar(30) NOT NULL CHECK (resource IN ('CUSTOMERS', 'PRODUCTS', 'INVOICES', 'PAYMENTS', 'REPORTS', 'AUDIT_LOGS')),
  can_view   boolean     NOT NULL DEFAULT false,
  can_create boolean     NOT NULL DEFAULT false,
  can_edit   boolean     NOT NULL DEFAULT false,
  UNIQUE (user_id, resource),
  CHECK (can_view OR NOT (can_create OR can_edit)),
  CHECK (resource NOT IN ('REPORTS', 'AUDIT_LOGS') OR NOT (can_create OR can_edit))
);

CREATE TABLE customers (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  full_name  varchar(100) NOT NULL CHECK (btrim(full_name) <> ''),
  phone      varchar(20)  NOT NULL,
  address    varchar(200),
  notes      varchar(500),
  is_active  boolean      NOT NULL DEFAULT true,
  created_at timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE categories (
  id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name    varchar(100) NOT NULL UNIQUE CHECK (btrim(name) <> ''),
  is_card boolean      NOT NULL DEFAULT false
);

CREATE TABLE products (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  category_id   bigint        NOT NULL REFERENCES categories (id),
  name          varchar(200)  NOT NULL UNIQUE CHECK (btrim(name) <> ''),
  brand         varchar(50),
  barcode       varchar(50)   UNIQUE,
  face_value    numeric(12,3) CHECK (face_value > 0),
  default_price numeric(12,3) NOT NULL CHECK (default_price >= 0),
  image_path    varchar(255),
  is_active     boolean       NOT NULL DEFAULT true,
  created_at    timestamptz   NOT NULL DEFAULT now()
);

CREATE SEQUENCE invoice_no_seq START 1001;
CREATE SEQUENCE receipt_no_seq START 1001;

CREATE TABLE invoices (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  invoice_no   bigint        NOT NULL UNIQUE DEFAULT nextval('invoice_no_seq'),
  request_key  uuid          NOT NULL UNIQUE,
  customer_id  bigint        NOT NULL REFERENCES customers (id),
  type         varchar(20)   NOT NULL CHECK (type IN ('SALE', 'OPENING_BALANCE')),
  invoice_date date          NOT NULL,
  due_date     date          CHECK (due_date >= invoice_date),
  total_amount numeric(12,3) NOT NULL CHECK (total_amount > 0),
  notes        varchar(500),
  created_by   bigint        NOT NULL REFERENCES users (id),
  created_at   timestamptz   NOT NULL DEFAULT now(),
  voided_at    timestamptz,
  voided_by    bigint        REFERENCES users (id),
  void_reason  varchar(300),
  replaces_id  bigint        UNIQUE REFERENCES invoices (id),
  CHECK ((voided_at IS NULL AND voided_by IS NULL AND void_reason IS NULL)
      OR (voided_at IS NOT NULL AND voided_by IS NOT NULL AND btrim(void_reason) <> '' AND void_reason IS NOT NULL)),
  CHECK (replaces_id <> id)
);

CREATE TABLE invoice_items (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  invoice_id  bigint        NOT NULL REFERENCES invoices (id),
  product_id  bigint        NOT NULL REFERENCES products (id),
  description varchar(200)  NOT NULL,
  serial_no   varchar(50),
  quantity    integer       NOT NULL CHECK (quantity > 0),
  unit_price  numeric(12,3) NOT NULL CHECK (unit_price > 0),
  list_price  numeric(12,3) CHECK (list_price >= 0),
  line_total  numeric(12,3) NOT NULL,
  CHECK (line_total = quantity * unit_price)
);

CREATE TABLE payments (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  receipt_no  bigint        NOT NULL UNIQUE DEFAULT nextval('receipt_no_seq'),
  request_key uuid          NOT NULL UNIQUE,
  customer_id bigint        NOT NULL REFERENCES customers (id),
  amount      numeric(12,3) NOT NULL CHECK (amount > 0),
  method      varchar(20)   NOT NULL CHECK (method IN ('CASH', 'CLIQ', 'OTHER')),
  paid_at     date          NOT NULL,
  notes       varchar(500),
  created_by  bigint        NOT NULL REFERENCES users (id),
  created_at  timestamptz   NOT NULL DEFAULT now(),
  voided_at   timestamptz,
  voided_by   bigint        REFERENCES users (id),
  void_reason varchar(300),
  replaces_id bigint        UNIQUE REFERENCES payments (id),
  CHECK ((voided_at IS NULL AND voided_by IS NULL AND void_reason IS NULL)
      OR (voided_at IS NOT NULL AND voided_by IS NOT NULL AND btrim(void_reason) <> '' AND void_reason IS NOT NULL)),
  CHECK (replaces_id <> id)
);

CREATE TABLE payment_allocations (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  payment_id bigint        NOT NULL REFERENCES payments (id),
  invoice_id bigint        NOT NULL REFERENCES invoices (id),
  amount     numeric(12,3) NOT NULL CHECK (amount > 0),
  UNIQUE (payment_id, invoice_id)
);

CREATE TABLE audit_logs (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     bigint      REFERENCES users (id),
  action      varchar(30) NOT NULL,
  entity_type varchar(30) NOT NULL,
  entity_id   bigint,
  old_values  jsonb,
  new_values  jsonb,
  created_at  timestamptz NOT NULL DEFAULT now()
);

-- صف واحد فقط
CREATE TABLE settings (
  id             smallint     PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  shop_name      varchar(100) NOT NULL DEFAULT 'الجزيرة موبيل',
  shop_phone     varchar(20),
  shop_address   varchar(200),
  late_days      integer      NOT NULL DEFAULT 30 CHECK (late_days > 0),
  backup_time    time         NOT NULL DEFAULT '23:00',
  backup_keep    integer      NOT NULL DEFAULT 30 CHECK (backup_keep > 0),
  updated_at     timestamptz  NOT NULL DEFAULT now()
);
INSERT INTO settings (id) VALUES (1);

CREATE TABLE backups (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  file_name  varchar(200) NOT NULL,
  kind       varchar(20)  NOT NULL CHECK (kind IN ('AUTO', 'MANUAL')),
  status     varchar(20)  NOT NULL CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
  size_bytes bigint,
  error      varchar(500),
  created_by bigint       REFERENCES users (id),
  created_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX ix_customers_name      ON customers (full_name);
CREATE INDEX ix_customers_phone     ON customers (phone);
CREATE INDEX ix_products_category   ON products (category_id);
CREATE INDEX ix_invoices_customer   ON invoices (customer_id, invoice_date);
CREATE INDEX ix_invoices_date       ON invoices (invoice_date);
CREATE INDEX ix_items_invoice       ON invoice_items (invoice_id);
CREATE INDEX ix_payments_customer   ON payments (customer_id, paid_at);
CREATE INDEX ix_payments_paid_at    ON payments (paid_at);
CREATE INDEX ix_allocations_invoice ON payment_allocations (invoice_id);
CREATE INDEX ix_audit_entity        ON audit_logs (entity_type, entity_id);
CREATE INDEX ix_audit_created       ON audit_logs (created_at);

-- BR-12: السجل إضافة فقط
CREATE FUNCTION audit_logs_read_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'audit_logs is append-only';
END $$;
CREATE TRIGGER trg_audit_logs_read_only BEFORE UPDATE OR DELETE ON audit_logs
  FOR EACH ROW EXECUTE FUNCTION audit_logs_read_only();
CREATE TRIGGER trg_audit_logs_no_truncate BEFORE TRUNCATE ON audit_logs
  FOR EACH STATEMENT EXECUTE FUNCTION audit_logs_read_only();

-- المدفوع والمتبقي لكل فاتورة غير ملغاة. رصيد الزبون = مجموع remaining
CREATE VIEW invoice_balances AS
SELECT i.id AS invoice_id, i.customer_id, i.invoice_no, i.type, i.invoice_date, i.due_date, i.total_amount,
       COALESCE(SUM(a.amount) FILTER (WHERE p.voided_at IS NULL), 0)::numeric(12,3) AS paid,
       (i.total_amount - COALESCE(SUM(a.amount) FILTER (WHERE p.voided_at IS NULL), 0))::numeric(12,3) AS remaining
FROM invoices i
LEFT JOIN payment_allocations a ON a.invoice_id = i.id
LEFT JOIN payments p ON p.id = a.payment_id
WHERE i.voided_at IS NULL
GROUP BY i.id;
