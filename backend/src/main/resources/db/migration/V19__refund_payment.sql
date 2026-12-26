ALTER TABLE settlement DROP CONSTRAINT settlement_action_check;
ALTER TABLE settlement ADD CONSTRAINT settlement_action_check CHECK(action IN ('COLLECT','PAY','REVERSE','REPAY'));
