-- 辅导员绑定（学生审批归属）：sys_user.counselor_id → 该学生的辅导员（STAFF 用户）
USE ca;

ALTER TABLE sys_user
  ADD COLUMN counselor_id BIGINT UNSIGNED NULL COMMENT '辅导员（STAFF 用户ID，学生办件审批归属）' AFTER org_id;
