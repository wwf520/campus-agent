-- 线下纸质材料标注 + 办件材料确认字段（2026-12-15）
-- 1) 材料配置增加 offline_paper：1 = 需线下提交纸质材料（由辅导员确认是否已提交）
ALTER TABLE biz_item_material
  ADD COLUMN offline_paper tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否需线下提交纸质材料 1是' AFTER required;

-- 助学金：国家助学金申请表（打印盖章）、身份证复印件需线下提交纸质版；家庭经济困难认定表为系统归集免提交
UPDATE biz_item_material SET offline_paper = 1 WHERE item_id = 1 AND material_name IN ('国家助学金申请表', '身份证复印件');
UPDATE biz_item_material SET offline_paper = 0 WHERE item_id = 1 AND material_name = '家庭经济困难认定表';
-- 请假：请假条、家长知情书为线下纸质材料
UPDATE biz_item_material SET offline_paper = 1 WHERE item_id = 2 AND material_name IN ('请假条', '家长知情书');

-- 2) 办件材料确认表补充确认人与确认时间
ALTER TABLE biz_application_material
  ADD COLUMN confirm_user_id bigint unsigned NULL AFTER verify_remark,
  ADD COLUMN confirmed_at datetime NULL AFTER confirm_user_id;
