package com.cqust.campus.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 事项材料要求表。
 */
@Data
@TableName("biz_item_material")
public class BizItemMaterial {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long itemId;
    private String materialName;
    private Integer copies;
    private String obtainWay;
    private String templateUrl;
    private Integer needSeal;
    private Integer required;
    /** 是否需线下提交纸质材料：1 是（由辅导员确认是否已提交）。 */
    private Integer offlinePaper;
    /** 是否需上传电子佐证材料：1 是（学生表单页上传，存本地对象存储/ MinIO）。 */
    private Integer needUpload;
    private Integer sortNo;
    private LocalDateTime createdAt;
}
