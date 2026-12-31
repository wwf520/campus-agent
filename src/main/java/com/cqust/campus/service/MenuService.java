package com.cqust.campus.service;

import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.domain.entity.SysMenu;
import com.cqust.campus.domain.vo.MenuVO;
import com.cqust.campus.mapper.SysMenuMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菜单服务：按当前用户角色构建动态路由树。
 */
@Service
public class MenuService {

    private final SysMenuMapper menuMapper;

    public MenuService(SysMenuMapper menuMapper) {
        this.menuMapper = menuMapper;
    }

    public List<MenuVO> currentUserMenuTree() {
        Long userId = SecurityUtils.currentUser().getId();
        List<SysMenu> menus = menuMapper.selectEnabledByUserId(userId);

        Map<Long, MenuVO> nodes = new LinkedHashMap<>();
        menus.forEach(menu -> nodes.put(menu.getId(), MenuVO.from(menu)));

        List<MenuVO> roots = new ArrayList<>();
        for (MenuVO node : nodes.values()) {
            Long parentId = node.getParentId();
            if (parentId == null || parentId == 0L || !nodes.containsKey(parentId)) {
                roots.add(node);
            } else {
                nodes.get(parentId).getChildren().add(node);
            }
        }
        return roots;
    }
}
