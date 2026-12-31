-- 1. expenses
ALTER TABLE expenses ADD COLUMN IF NOT EXISTS edited_by_driver BOOLEAN;
UPDATE expenses SET edited_by_driver = FALSE WHERE edited_by_driver IS NULL;
ALTER TABLE expenses ALTER COLUMN edited_by_driver SET NOT NULL;

ALTER TABLE expenses ADD COLUMN IF NOT EXISTS public_id VARCHAR(32);
UPDATE expenses SET public_id = substr(md5(id::text || random()::text), 1, 32) WHERE public_id IS NULL;
ALTER TABLE expenses ALTER COLUMN public_id SET NOT NULL;

ALTER TABLE expenses ADD COLUMN IF NOT EXISTS verification_status VARCHAR(32);
UPDATE expenses SET verification_status = 'UNVERIFIED' WHERE verification_status IS NULL;
ALTER TABLE expenses ALTER COLUMN verification_status SET NOT NULL;

-- 2. payment_transactions
ALTER TABLE payment_transactions ADD COLUMN IF NOT EXISTS public_id VARCHAR(32);
UPDATE payment_transactions SET public_id = substr(md5(id::text || random()::text), 1, 32) WHERE public_id IS NULL;
ALTER TABLE payment_transactions ALTER COLUMN public_id SET NOT NULL;

-- 3. receipt_scans
ALTER TABLE receipt_scans ADD COLUMN IF NOT EXISTS public_id VARCHAR(32);
UPDATE receipt_scans SET public_id = substr(md5(id::text || random()::text), 1, 32) WHERE public_id IS NULL;
ALTER TABLE receipt_scans ALTER COLUMN public_id SET NOT NULL;

-- 4. trips
ALTER TABLE trips ADD COLUMN IF NOT EXISTS public_id VARCHAR(32);
UPDATE trips SET public_id = substr(md5(id::text || random()::text), 1, 32) WHERE public_id IS NULL;
ALTER TABLE trips ALTER COLUMN public_id SET NOT NULL;

-- 5. vehicles
ALTER TABLE vehicles ADD COLUMN IF NOT EXISTS public_id VARCHAR(32);
UPDATE vehicles SET public_id = substr(md5(id::text || random()::text), 1, 32) WHERE public_id IS NULL;
ALTER TABLE vehicles ALTER COLUMN public_id SET NOT NULL;