package com.cqust.campus.domain.vo;

import com.cqust.campus.domain.entity.SysMenu;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 菜单树节点（前端动态路由）。
 */
@Data
public class MenuVO {

    private Long id;
    private Long parentId;
    private String name;
    private String path;
    private String component;
    private String icon;
    private String type;
    private String perm;
    private Integer sortNo;
    private List<MenuVO> children = new ArrayList<>();

    public static MenuVO from(SysMenu menu) {
        MenuVO vo = new MenuVO();
        vo.setId(menu.getId());
        vo.setParentId(menu.getParentId());
        vo.setName(menu.getMenuName());
        vo.setPath(menu.getRoutePath());
        vo.setComponent(menu.getComponent());
        vo.setIcon(menu.getIcon());
        vo.setType(menu.getMenuType());
        vo.setPerm(menu.getPermCode());
        vo.setSortNo(menu.getSortNo());
        return vo;
    }
}
