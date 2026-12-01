-- Migration V75: Extend User Mapping Hierarchy & Audit History for Employee Parent Support

ALTER TABLE user_mappings
    ADD COLUMN IF NOT EXISTS previous_parent_employee_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS previous_parent_sub_role VARCHAR(40),
    ADD COLUMN IF NOT EXISTS new_parent_employee_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS new_parent_sub_role VARCHAR(40);

CREATE INDEX IF NOT EXISTS idx_user_mappings_new_parent_employee_id ON user_mappings(new_parent_employee_id);
CREATE INDEX IF NOT EXISTS idx_user_mappings_prev_parent_employee_id ON user_mappings(previous_parent_employee_id);
CREATE INDEX IF NOT EXISTS idx_user_mappings_user_role ON user_mappings(user_role);
CREATE INDEX IF NOT EXISTS idx_users_parent_user_id ON users(parent_user_id);
