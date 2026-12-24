-- V3__align_user_roles.sql
-- Align users.role check constraint with the four platform roles: CUSTOMER, RESTAURANT, RIDER, ADMIN.

UPDATE users
SET role = 'RESTAURANT'
WHERE role = 'RESTAURANT_OWNER';

ALTER TABLE users
    DROP CONSTRAINT chk_users_role;

ALTER TABLE users
    ADD CONSTRAINT chk_users_role CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN'));
