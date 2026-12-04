-- Update the public store contact phone without changing older migrations.
UPDATE store_settings
SET settings = jsonb_set(settings, '{phone}', to_jsonb('0378786152'::text), true),
    updated_at = NOW()
WHERE id = 1;
