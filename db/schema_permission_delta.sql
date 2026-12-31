-- =============================================================
-- D2 / D7 操作权限菜单与角色说明修正
-- 隐藏菜单 visible=0：不出现在侧边栏与路由守卫，仅作为操作权限标识参与鉴权
-- =============================================================

USE ca;

INSERT INTO sys_menu (parent_id, menu_name, route_path, component, icon, menu_type, perm_code, sort_no, visible, status)
SELECT m.id, '审批办件（操作权限）', '#application:approve', NULL, NULL, 'C', 'application:approve', 5, 0, 1
FROM sys_menu m
WHERE m.route_path = '/applications'
  AND NOT EXISTS (SELECT 1 FROM sys_menu x WHERE x.perm_code = 'application:approve');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.perm_code = 'application:approve'
WHERE r.role_code IN ('ADMIN', 'STAFF')
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = m.id);

-- D7 角色说明与实际权限保持一致
UPDATE sys_role SET remark = '用户端：咨询、办理、查询' WHERE role_code = 'STUDENT';
UPDATE sys_role SET remark = '办件审批、我的学生（困难等级配置）、知识库查阅' WHERE role_code = 'STAFF';
UPDATE sys_role SET remark = '全部权限（系统管理，受保护）' WHERE role_code = 'ADMIN';
