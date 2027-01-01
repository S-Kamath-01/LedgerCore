-- LedgerCore | Oracle Database Free | Run in a fresh LEDGERCORE session.
-- DDL commits implicitly. The smoke test rolls back its synthetic rows.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
SET SQLBLANKLINES ON
BEGIN
  IF USER <> 'LEDGERCORE' OR SYS_CONTEXT('USERENV','CON_NAME') <> 'FREEPDB1'
     OR SYS_CONTEXT('USERENV','CURRENT_SCHEMA') <> 'LEDGERCORE' THEN
    RAISE_APPLICATION_ERROR(-20000,'Expected LEDGERCORE in FREEPDB1');
  END IF;
END;
/

-- One statement gives a consistent snapshot of the balance and ledger.
-- Customer liabilities increase on credit. Cash is excluded from this report.
CREATE OR REPLACE PROCEDURE get_account_summary (
    p_account_id IN NUMBER,
    p_balance OUT NUMBER,
    p_deposits OUT NUMBER,
    p_withdrawals OUT NUMBER,
    p_transfers_in OUT NUMBER,
    p_transfers_out OUT NUMBER,
    p_payment_count OUT NUMBER,
    p_ledger_balance OUT NUMBER
) AUTHID DEFINER AS
BEGIN
    SELECT a.balance,
           NVL(SUM(CASE WHEN p.payment_type='DEPOSIT' THEN e.amount END),0),
           NVL(SUM(CASE WHEN p.payment_type='WITHDRAWAL' THEN e.amount END),0),
           NVL(SUM(CASE WHEN p.payment_type='TRANSFER' AND e.entry_type='CREDIT' THEN e.amount END),0),
           NVL(SUM(CASE WHEN p.payment_type='TRANSFER' AND e.entry_type='DEBIT' THEN e.amount END),0),
           COUNT(e.entry_id),
           NVL(SUM(CASE e.entry_type WHEN 'CREDIT' THEN e.amount WHEN 'DEBIT' THEN -e.amount END),0)
      INTO p_balance,p_deposits,p_withdrawals,p_transfers_in,p_transfers_out,p_payment_count,p_ledger_balance
      FROM accounts a
      LEFT JOIN ledger_entries e ON e.account_id=a.account_id
      LEFT JOIN payments p ON p.payment_id=e.payment_id
     WHERE a.account_id=p_account_id AND a.account_type='CUSTOMER'
     GROUP BY a.account_id,a.balance;
EXCEPTION
    WHEN NO_DATA_FOUND THEN
        RAISE_APPLICATION_ERROR(-20001,'Customer account not found');
END;
/
SHOW ERRORS PROCEDURE get_account_summary

-- Gross activity, not net movement. TRANSFER includes both incoming and outgoing.
-- Half-open interval [from, until). The type and either time bound can be null.
CREATE OR REPLACE FUNCTION get_transaction_total (
    p_account_id IN NUMBER,
    p_payment_type IN VARCHAR2 DEFAULT NULL,
    p_from IN TIMESTAMP WITH TIME ZONE DEFAULT NULL,
    p_until IN TIMESTAMP WITH TIME ZONE DEFAULT NULL
) RETURN NUMBER AUTHID DEFINER AS
    v_total NUMBER;
    v_type VARCHAR2(32767) := UPPER(TRIM(p_payment_type));
BEGIN
    IF p_payment_type IS NOT NULL AND (v_type IS NULL OR v_type NOT IN ('DEPOSIT','WITHDRAWAL','TRANSFER')) THEN
        RAISE_APPLICATION_ERROR(-20002,'Invalid payment type');
    END IF;
    IF p_from IS NOT NULL AND p_until IS NOT NULL AND p_from >= p_until THEN
        RAISE_APPLICATION_ERROR(-20003,'End must follow start');
    END IF;
    SELECT NVL(SUM(p.amount),0) INTO v_total
      FROM accounts a
      LEFT JOIN ledger_entries e ON e.account_id=a.account_id
      LEFT JOIN payments p ON p.payment_id=e.payment_id
           AND (v_type IS NULL OR p.payment_type=v_type)
           AND (p_from IS NULL OR p.created_at>=p_from)
           AND (p_until IS NULL OR p.created_at<p_until)
     WHERE a.account_id=p_account_id AND a.account_type='CUSTOMER'
     GROUP BY a.account_id;
    RETURN v_total;
EXCEPTION
    WHEN NO_DATA_FOUND THEN
        RAISE_APPLICATION_ERROR(-20001,'Customer account not found');
END;
/
SHOW ERRORS FUNCTION get_transaction_total

SELECT object_name, status FROM user_objects
 WHERE object_name IN ('GET_ACCOUNT_SUMMARY','GET_TRANSACTION_TOTAL')
 ORDER BY object_name;

DECLARE
    v_customer NUMBER;
    v_account NUMBER;
    v_balance NUMBER;
    v_dep NUMBER;
    v_wd NUMBER;
    v_in NUMBER;
    v_out NUMBER;
    v_count NUMBER;
    v_ledger NUMBER;
    v_total NUMBER;
BEGIN
    SAVEPOINT report_check;
    INSERT INTO customers(full_name,email)
    VALUES ('Report Check',LOWER(RAWTOHEX(SYS_GUID()))||'@example.test')
    RETURNING customer_id INTO v_customer;
    INSERT INTO accounts(customer_id,account_number,account_type)
    VALUES (v_customer,RAWTOHEX(SYS_GUID()),'CUSTOMER')
    RETURNING account_id INTO v_account;

    get_account_summary(v_account,v_balance,v_dep,v_wd,v_in,v_out,v_count,v_ledger);
    v_total := get_transaction_total(v_account,'DEPOSIT');
    IF NVL(v_balance,-1)<>0 OR NVL(v_count,-1)<>0 OR NVL(v_ledger,-1)<>0
       OR NVL(v_total,-1)<>0 OR NVL(v_dep+v_wd+v_in+v_out,-1)<>0 THEN
        RAISE_APPLICATION_ERROR(-20004,'Empty account check failed');
    END IF;
    DBMS_OUTPUT.PUT_LINE('PASS empty customer account');

    BEGIN
        v_total := get_transaction_total(-1);
        RAISE_APPLICATION_ERROR(-20005,'Missing account was accepted');
    EXCEPTION WHEN OTHERS THEN
        IF SQLCODE <> -20001 THEN RAISE; END IF;
    END;
    DBMS_OUTPUT.PUT_LINE('PASS missing account');

    BEGIN
        v_total := get_transaction_total(v_account,NULL,SYSTIMESTAMP,SYSTIMESTAMP-INTERVAL '1' DAY);
        RAISE_APPLICATION_ERROR(-20006,'Invalid interval was accepted');
    EXCEPTION WHEN OTHERS THEN
        IF SQLCODE <> -20003 THEN RAISE; END IF;
    END;
    DBMS_OUTPUT.PUT_LINE('PASS invalid date range');
    ROLLBACK TO report_check;
    DBMS_OUTPUT.PUT_LINE('Temporary rows rolled back');
EXCEPTION
    WHEN OTHERS THEN
        ROLLBACK TO report_check;
        RAISE;
END;
/
WHENEVER SQLERROR CONTINUE NONE
