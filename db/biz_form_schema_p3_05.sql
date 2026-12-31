-- =============================================================
-- P3-05 动态表单配置：国家助学金申请 / 学生请假办理
-- 6 个档案预填字段 + 事项特有输入字段；字段随该 JSON 配置变化
-- =============================================================

UPDATE biz_item SET form_schema = JSON_ARRAY(
  JSON_OBJECT('key','name','label','姓名','type','text','source','name','readonly',TRUE),
  JSON_OBJECT('key','studentNo','label','学号','type','text','source','studentNo','readonly',TRUE),
  JSON_OBJECT('key','grade','label','年级','type','text','source','grade','readonly',TRUE),
  JSON_OBJECT('key','college','label','学院','type','text','source','college','readonly',TRUE),
  JSON_OBJECT('key','enrollmentStatus','label','学籍状态','type','text','source','enrollmentStatus','readonly',TRUE),
  JSON_OBJECT('key','difficultyLevel','label','困难认定等级','type','text','source','difficultyLevel','readonly',TRUE),
  JSON_OBJECT('key','phone','label','联系电话','type','phonenum','required',TRUE,'placeholder','请输入本人手机号'),
  JSON_OBJECT('key','reason','label','申请理由','type','textarea','required',TRUE,'placeholder','请简述家庭经济困难情况（不少于 10 字）'),
  JSON_OBJECT('key','bankCard','label','资助发放银行卡号','type','text','required',TRUE,'placeholder','请输入本人银行卡号')
) WHERE item_code = 'NATIONAL_GRANT';

UPDATE biz_item SET form_schema = JSON_ARRAY(
  JSON_OBJECT('key','name','label','姓名','type','text','source','name','readonly',TRUE),
  JSON_OBJECT('key','studentNo','label','学号','type','text','source','studentNo','readonly',TRUE),
  JSON_OBJECT('key','grade','label','年级','type','text','source','grade','readonly',TRUE),
  JSON_OBJECT('key','college','label','学院','type','text','source','college','readonly',TRUE),
  JSON_OBJECT('key','enrollmentStatus','label','学籍状态','type','text','source','enrollmentStatus','readonly',TRUE),
  JSON_OBJECT('key','difficultyLevel','label','困难认定等级','type','text','source','difficultyLevel','readonly',TRUE),
  JSON_OBJECT('key','leaveType','label','请假类型','type','select','required',TRUE,'options',JSON_ARRAY('病假','事假','婚假','丧假','产假')),
  JSON_OBJECT('key','startDate','label','开始日期','type','date','required',TRUE,'placeholder','请选择开始日期'),
            JSON_OBJECT('key','endDate','label','结束日期','type','date','required',TRUE,'placeholder','请选择结束日期'),
  JSON_OBJECT('key','reason','label','请假事由','type','textarea','required',TRUE,'placeholder','请说明请假原因'),
  JSON_OBJECT('key','emergencyPhone','label','紧急联系人电话','type','phonenum','required',TRUE,'placeholder','请输入紧急联系人电话')
) WHERE item_code = 'LEAVE_APPLY';

-- 演示：建立计算机科学与工程学院并关联学生档案（预填"学院"字段）
INSERT INTO sys_org (parent_id, org_name, org_type, sort_no)
SELECT 0, '计算机科学与工程学院', 1, 10
WHERE NOT EXISTS (SELECT 1 FROM sys_org WHERE org_name = '计算机科学与工程学院');

UPDATE sys_user
SET org_id = (SELECT id FROM sys_org WHERE org_name = '计算机科学与工程学院' LIMIT 1)
WHERE student_no = '2025520537';
