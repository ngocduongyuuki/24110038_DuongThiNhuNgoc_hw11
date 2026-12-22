package com.supportchat.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Controller điều hướng các trang giao diện Thymeleaf:
 * - "/" hoặc "/customer": Trang chat dành cho Khách hàng.
 * - "/admin" hoặc "/support": Trang quản lý & trả lời tin nhắn dành cho Nhân viên hỗ trợ.
 */
@Controller
public class PageController {

    @GetMapping({"/", "/customer"})
    public String customerPage() {
        return "customer";
    }

    @GetMapping({"/admin", "/support"})
    public String supportPage() {
        return "support";
    }
}
