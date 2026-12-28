package com.insulator.web;

import com.insulator.common.Result;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api")
public class HomeController {
    private final JdbcTemplate jdbc;public HomeController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @GetMapping("/home/summary") public Result<?> summary(){
        return Result.ok(Map.of("tasks",jdbc.queryForObject("SELECT COUNT(*) FROM inspection_task",Integer.class),
                "images",jdbc.queryForObject("SELECT COUNT(*) FROM inspection_image",Integer.class),
                "pending",jdbc.queryForObject("SELECT COUNT(*) FROM v_review_queue",Integer.class),
                "completed",jdbc.queryForObject("SELECT COUNT(*) FROM inspection_task WHERE task_state='ARCHIVED'",Integer.class)));
    }
}
