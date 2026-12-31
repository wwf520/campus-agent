-- =====================================================================
-- 佐证材料上传增量（本地对象存储降级 / MinIO 可选）
-- 1) biz_item_material 增加 need_upload：需上传电子佐证材料
-- 2) 示例：国家助学金申请增加选交佐证材料（不影响既有可能办件）
-- =====================================================================
USE ca;

ALTER TABLE biz_item_material
  ADD COLUMN need_upload TINYINT UNSIGNED NOT NULL DEFAULT 0
    COMMENT '是否需上传电子佐证材料：1是 0否' AFTER offline_paper;

INSERT INTO biz_item_material
  (item_id, material_name, copies, obtain_way, need_seal, required, sort_no, need_upload)
SELECT 1, '家庭经济困难佐证材料（如低保证、医疗票据等）', 1, '自行上传', 0, 0, 4, 1
FROM DUAL
WHERE NOT EXISTS (
  SELECT 1 FROM biz_item_material
  WHERE item_id = 1 AND material_name LIKE '家庭经济困难佐证材料%'
);
