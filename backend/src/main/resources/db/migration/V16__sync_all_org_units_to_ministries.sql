INSERT IGNORE INTO ministries (id, church_id, name, description, ministry_type, created_by_user_id, created_at)
SELECT id, church_id, name, description,
       CASE WHEN unit_type = 'DEPARTMENT' THEN 'DEPARTMENT' ELSE 'MINISTRY' END,
       created_by_user_id, created_at
FROM org_units;
