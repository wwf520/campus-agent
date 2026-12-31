-- =============================================================
-- B1 流程节点处理人：节点类型 + 处理人类型（部门/角色/成员/申请人辅导员/系统自动）
-- 依赖：schema_mysql.sql、schema_user_role_scope_delta.sql
-- =============================================================

USE ca;

ALTER TABLE biz_item_step
  ADD COLUMN handler_type TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '处理人类型：1部门 2角色 3成员 4申请人辅导员 5系统自动' AFTER handler_org_id,
  ADD COLUMN handler_role_id BIGINT UNSIGNED NULL COMMENT '处理角色ID（handler_type=2），关联 sys_role.id' AFTER handler_type,
  ADD COLUMN handler_user_id BIGINT UNSIGNED NULL COMMENT '处理成员ID（handler_type=3），关联 sys_user.id' AFTER handler_role_id,
  ADD COLUMN step_type TINYINT UNSIGNED NOT NULL DEFAULT 2 COMMENT '节点类型：1发起 2审批 3系统自动' AFTER handle_mode;

-- 历史数据回填：第 1 步为发起节点；有承办部门的为部门处理；无承办部门的审批节点为申请人辅导员
UPDATE biz_item_step SET step_type = 1, handler_type = 5 WHERE step_no = 1;
UPDATE biz_item_step SET handler_type = 1 WHERE step_no <> 1 AND handler_org_id IS NOT NULL;
UPDATE biz_item_step SET handler_type = 4 WHERE step_no <> 1 AND handler_org_id IS NULL;

-- 进行中的历史办件若仍停在发起节点，顺延到该事项首个非发起节点
UPDATE biz_application a
SET current_step_no = (
  SELECT MIN(s.step_no) FROM biz_item_step s WHERE s.item_id = a.item_id AND s.step_type <> 1
)
WHERE a.status IN (1, 2)
  AND EXISTS (SELECT 1 FROM biz_item_step s WHERE s.item_id = a.item_id AND s.step_type <> 1)
  AND (a.current_step_no IS NULL
       OR EXISTS (SELECT 1 FROM biz_item_step s2 WHERE s2.item_id = a.item_id
                  AND s2.step_no = a.current_step_no AND s2.step_type = 1));
