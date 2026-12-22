package org.example.aiintergrationplatform.service;

import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.dto.UsageLogView;
import org.example.aiintergrationplatform.entity.UsageLog;
import org.example.aiintergrationplatform.mapper.UsageLogMapper;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 调用日志查询（对应契约 02-logs.md 的 GET /api/v1/admin/logs）。
 */
@Service
public class UsageLogService {

    private final UsageLogMapper usageLogMapper;

    public UsageLogService(UsageLogMapper usageLogMapper) {
        this.usageLogMapper = usageLogMapper;
    }

    public PageResult<UsageLogView> query(int page, int size,
                                          String provider, Boolean success, Long apiKeyId,
                                          String startTime, String endTime) {
        // 1) 参数校验（契约 02-logs 2.1 失败响应表）
        if (page < 1) {
            throw BizException.badRequest("page 必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.badRequest("size 取值范围 1~100");
        }

        Instant start = parseInstant(startTime, "startTime");
        Instant end = parseInstant(endTime, "endTime");
        if (start != null && end != null && start.isAfter(end)) {
            throw BizException.badRequest("起始时间不能晚于截止时间");
        }

        String providerFilter = (provider == null || provider.isBlank()) ? null : provider.trim();
        LocalDateTime startUtc = start == null ? null : LocalDateTime.ofInstant(start, ZoneOffset.UTC);
        LocalDateTime endUtc = end == null ? null : LocalDateTime.ofInstant(end, ZoneOffset.UTC);

        // 2) 总数 + 当前页数据
        long total = usageLogMapper.count(providerFilter, success, apiKeyId, startUtc, endUtc);
        if (total == 0) {
            return new PageResult<>(List.of(), 0);
        }

        long offset = (long) (page - 1) * size;
        List<UsageLog> rows = usageLogMapper.selectPage(
                providerFilter, success, apiKeyId, startUtc, endUtc, size, offset);

        List<UsageLogView> list = rows.stream().map(UsageLogView::from).toList();
        return new PageResult<>(list, total);
    }

    /** 解析 ISO-8601 时间字符串（支持 Z 和 +08:00 偏移）；格式错 → 400 */
    private Instant parseInstant(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException e) {
            throw BizException.badRequest("时间格式错误：" + fieldName);
        }
    }
}
