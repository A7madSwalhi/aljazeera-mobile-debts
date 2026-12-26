-- مسودات الفواتير (BR-26). المسودة ليست دينًا: لا رقم لها ولا علاقة لها بجدول invoices.
-- content هو ما كتبه المستخدم كما هو، ومنه مبالغ ناقصة أو خاطئة، ولهذا هو نص وليس numeric.
-- يُفحص كله عند حفظ الفاتورة، ومنها تُحسب المبالغ numeric(12,3).
CREATE TABLE invoice_drafts (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  -- مفتاح النموذج نفسه، وتُحفظ به الفاتورة: مسودة واحدة وفاتورة واحدة لكل نموذج
  request_key uuid        NOT NULL UNIQUE,
  content     jsonb       NOT NULL
    CHECK (jsonb_typeof(content) = 'object' AND octet_length(content::text) <= 65536),
  -- يزيد مع كل تعديل، فلا يمحو تبويب قديم ما حُفظ في غيره
  version     integer     NOT NULL DEFAULT 1 CHECK (version > 0),
  created_by  bigint      NOT NULL REFERENCES users (id),
  created_at  timestamptz NOT NULL DEFAULT now(),
  updated_at  timestamptz NOT NULL DEFAULT now(),
  CHECK (updated_at >= created_at)
);

CREATE INDEX ix_invoice_drafts_user ON invoice_drafts (created_by, updated_at);
