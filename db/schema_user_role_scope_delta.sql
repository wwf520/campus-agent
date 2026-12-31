-- =============================================================
-- D3 用户角色组织范围：同一账号可同时担任不同部门的角色（org_id 为空=全局）
-- 例：A 部门管理员（role=X, org=A） + B 部门辅导员（role=Y, org=B）
-- =============================================================

USE ca;

ALTER TABLE sys_user_role
  ADD COLUMN org_id BIGINT UNSIGNED NULL COMMENT '角色适用范围组织ID（NULL=全局），关联 sys_org.id' AFTER role_id,
  ADD KEY idx_ur_org (org_id);
