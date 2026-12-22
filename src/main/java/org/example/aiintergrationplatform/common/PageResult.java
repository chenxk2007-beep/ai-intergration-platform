package org.example.aiintergrationplatform.common;

import java.util.List;

/**
 * 分页结果（契约 02-logs / 03-tasks 统一结构）。
 *
 * list  ：当前页数据
 * total ：满足筛选条件的总条数（不是当前页条数）——前端分页器用
 */
public record PageResult<T>(List<T> list, long total) {
}
