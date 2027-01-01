-- LedgerCore | Oracle Database Free | run once with SQL*Plus as LEDGERCORE.
-- Start in a fresh session. Oracle DDL commits implicitly.
-- No DROP statements. If a step fails, inspect existing objects before repair.
SET SQLBLANKLINES ON
SET FEEDBACK ON
SET LINESIZE 160
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK

DECLARE
  n NUMBER;
BEGIN
  IF USER <> 'LEDGERCORE' OR SYS_CONTEXT('USERENV','CON_NAME') <> 'FREEPDB1'
     OR SYS_CONTEXT('USERENV','CURRENT_SCHEMA') <> 'LEDGERCORE' THEN
    RAISE_APPLICATION_ERROR(-20001, 'Expected LEDGERCORE in FREEPDB1');
  END IF;
  SELECT COUNT(*) INTO n FROM user_tables;
  IF n <> 0 THEN
    RAISE_APPLICATION_ERROR(-20002, 'Expected an empty schema. Inspect USER_TABLES before proceeding.');
  END IF;
END;
/

-- Use lowercase login names and email addresses. Never store plaintext passwords.
CREATE TABLE app_users (
  user_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username VARCHAR2(80 CHAR) NOT NULL UNIQUE,
  password_hash VARCHAR2(255 CHAR) NOT NULL,
  user_role VARCHAR2(12 CHAR) NOT NULL,
  enabled NUMBER(1) DEFAULT 1 NOT NULL,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_user_name CHECK (TRIM(username) IS NOT NULL AND username = LOWER(TRIM(username))),
  CONSTRAINT ck_user_role CHECK (user_role IN ('ADMIN','CUSTOMER')),
  CONSTRAINT ck_user_enabled CHECK (enabled IN (0,1))
);

-- An admin can register a customer before a login is linked.
CREATE TABLE customers (
  customer_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id NUMBER(18) UNIQUE REFERENCES app_users(user_id),
  full_name VARCHAR2(120 CHAR) NOT NULL,
  email VARCHAR2(254 CHAR) NOT NULL UNIQUE,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_customer_name CHECK (TRIM(full_name) IS NOT NULL),
  CONSTRAINT ck_customer_email CHECK (TRIM(email) IS NOT NULL AND email = LOWER(TRIM(email)))
);

-- All amounts are INR. The cash asset has no owner. Customer balances are liabilities.
CREATE TABLE accounts (
  account_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  customer_id NUMBER(18) REFERENCES customers(customer_id),
  account_number VARCHAR2(32 CHAR) NOT NULL UNIQUE,
  account_type VARCHAR2(12 CHAR) NOT NULL,
  balance NUMBER(19,2) DEFAULT 0 NOT NULL,
  status VARCHAR2(12 CHAR) DEFAULT 'ACTIVE' NOT NULL,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_account_balance CHECK (balance >= 0),
  CONSTRAINT ck_account_status CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
  CONSTRAINT ck_account_owner CHECK (
    (account_type = 'CUSTOMER' AND customer_id IS NOT NULL AND account_number <> 'SYSTEM_CASH')
    OR (account_type = 'CASH' AND customer_id IS NULL AND account_number = 'SYSTEM_CASH')
  )
);
CREATE INDEX ix_accounts_customer ON accounts(customer_id);

-- Only committed postings survive. Compare type, accounts and amount on a retry.
-- The source is debited, destination credited, including cash movements.
CREATE TABLE payments (
  payment_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  initiated_by NUMBER(18) NOT NULL REFERENCES app_users(user_id),
  idempotency_key VARCHAR2(128 CHAR) NOT NULL,
  payment_type VARCHAR2(12 CHAR) NOT NULL,
  source_account_id NUMBER(18) NOT NULL REFERENCES accounts(account_id),
  destination_account_id NUMBER(18) NOT NULL REFERENCES accounts(account_id),
  amount NUMBER(19,2) NOT NULL,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT uq_payment_request UNIQUE (initiated_by, idempotency_key),
  CONSTRAINT ck_payment_key CHECK (TRIM(idempotency_key) IS NOT NULL),
  CONSTRAINT ck_payment_type CHECK (payment_type IN ('DEPOSIT','WITHDRAWAL','TRANSFER')),
  CONSTRAINT ck_payment_amount CHECK (amount > 0),
  CONSTRAINT ck_payment_accounts CHECK (source_account_id <> destination_account_id)
);
CREATE INDEX ix_payments_source ON payments(source_account_id, created_at, payment_id);
CREATE INDEX ix_payments_dest ON payments(destination_account_id, created_at, payment_id);

-- At most one entry per side and per account. Service must post both in one transaction.
CREATE TABLE ledger_entries (
  entry_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  payment_id NUMBER(18) NOT NULL REFERENCES payments(payment_id),
  account_id NUMBER(18) NOT NULL REFERENCES accounts(account_id),
  entry_type VARCHAR2(6 CHAR) NOT NULL,
  amount NUMBER(19,2) NOT NULL,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_entry_type CHECK (entry_type IN ('DEBIT','CREDIT')),
  CONSTRAINT ck_entry_amount CHECK (amount > 0),
  CONSTRAINT uq_entry_side UNIQUE (payment_id, entry_type),
  CONSTRAINT uq_entry_account UNIQUE (payment_id, account_id)
);
CREATE INDEX ix_entries_history ON ledger_entries(account_id, created_at, entry_id);

CREATE TABLE audit_log (
  audit_id NUMBER(18) GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id NUMBER(18) NOT NULL REFERENCES app_users(user_id),
  payment_id NUMBER(18) REFERENCES payments(payment_id),
  event_type VARCHAR2(64 CHAR) NOT NULL,
  created_at TIMESTAMP(6) WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_event_type CHECK (TRIM(event_type) IS NOT NULL)
);
CREATE INDEX ix_audit_payment ON audit_log(payment_id);
CREATE INDEX ix_audit_user ON audit_log(user_id, created_at);

INSERT INTO accounts (account_number, account_type) VALUES ('SYSTEM_CASH','CASH');
COMMIT;

COLUMN table_name FORMAT A22
COLUMN account_number FORMAT A20
COLUMN account_type FORMAT A12
COLUMN status FORMAT A10
SELECT table_name FROM user_tables ORDER BY table_name;
SELECT account_id, account_number, account_type, balance, status FROM accounts;
SELECT COUNT(*) AS disabled_constraints FROM user_constraints WHERE status = 'DISABLED';
SELECT COUNT(*) AS invalid_indexes FROM user_indexes WHERE status <> 'VALID';
WHENEVER SQLERROR CONTINUE NONE
WHENEVER OSERROR CONTINUE NONE
