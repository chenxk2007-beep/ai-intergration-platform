package org.example.aiintergrationplatform.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 生产形态（单端口 8080 同时提供前端页面 + 后端 API）：
 * 前端用 Vue Router history 模式，直接刷新 /admin/keys 这类前端路由时，转发给 index.html 让前端路由接管。
 * 仅当后端 jar 里内嵌了前端构建产物（src/main/resources/static/index.html）时生效；本地开发走 Vite 5173，不经过它。
 */
@Controller
public class SpaForwardController {

    @RequestMapping({"/", "/admin/**", "/play/**"})
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
