package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.domain.vo.MenuVO;
import com.cqust.campus.service.MenuService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 菜单接口：返回当前用户的动态路由树。
 */
@RestController
@RequestMapping("/api/v1/menus")
@Tag(name = "菜单")
public class MenuController {

    private final MenuService menuService;

    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping("/me")
    @Operation(summary = "当前用户菜单树")
    public Result<List<MenuVO>> myMenus() {
        return Result.ok(menuService.currentUserMenuTree());
    }
}
