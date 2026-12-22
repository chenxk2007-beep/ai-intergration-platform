package org.example.aiintergrationplatform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.dto.ApiKeyView;
import org.example.aiintergrationplatform.entity.ApiKey;
import org.example.aiintergrationplatform.mapper.ApiKeyMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * 密钥业务逻辑（Service 层）。对应契约 01-keys.md。
 */
@Service
public class ApiKeyService {

    private final ApiKeyMapper apiKeyMapper;

    public ApiKeyService(ApiKeyMapper apiKeyMapper) {
        this.apiKeyMapper = apiKeyMapper;
    }

    /** 查询所有密钥，转成对外视图 */
    public List<ApiKeyView> listAll() {
        // MyBatis-Plus：LambdaQueryWrapper 构造查询条件（按 id 升序）
        return apiKeyMapper.selectList(new LambdaQueryWrapper<ApiKey>().orderByAsc(ApiKey::getId))
                .stream()
                .map(ApiKeyView::from)
                .toList();
    }

    /**
     * 业务接口鉴权：拿请求头里的 X-Api-Key 查 api_key 表。
     * 三种失败都给 401（对应契约 00-common.md 鉴权约定）。
     */
    public ApiKey authenticate(String keyValue) {
        if (keyValue == null || keyValue.isBlank()) {
            throw BizException.unauthorized("缺少 API Key，请在请求头 X-Api-Key 中携带");
        }
        ApiKey key = apiKeyMapper.selectByKeyValue(keyValue.trim());
        if (key == null) {
            throw BizException.unauthorized("无效的 API Key");
        }
        if (!Boolean.TRUE.equals(key.getEnabled())) {
            throw BizException.unauthorized("该 API Key 已被禁用");
        }
        return key;
    }

    /**
     * 新建密钥：sk- + 24 位十六进制。
     * 校验（契约 01-keys 2.2）：name 非空且非纯空白、长度 ≤ 64；quota > 0。
     */
    @Transactional
    public ApiKeyView create(String name, long quota) {
        if (name == null || name.isBlank()) {
            throw BizException.badRequest("密钥名称不能为空");
        }
        String displayName = name.trim();
        if (displayName.length() > 64) {
            throw BizException.badRequest("密钥名称不能超过 64 个字符");
        }
        if (quota <= 0) {
            throw BizException.badRequest("额度必须大于 0");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        ApiKey key = new ApiKey();
        key.setKeyValue("sk-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        key.setDisplayName(displayName);
        key.setEnabled(true);
        key.setQuotaTokens(quota);
        key.setUsedTokens(0L);
        key.setCreatedAt(now);
        key.setUpdatedAt(now);

        apiKeyMapper.insert(key);   // 自增 id 会回填到 key.id
        return ApiKeyView.from(key);
    }

    /** 启用 / 禁用；id 不存在 → 404 */
    @Transactional
    public ApiKeyView setEnabled(long id, boolean enabled) {
        int rows = apiKeyMapper.updateEnabled(id, enabled, LocalDateTime.now(ZoneOffset.UTC));
        if (rows == 0) {
            throw BizException.notFound("密钥不存在：" + id);
        }
        return ApiKeyView.from(apiKeyMapper.selectById(id));
    }

    /** 重置已用量（usedTokens = 0）；id 不存在 → 404 */
    @Transactional
    public ApiKeyView resetUsage(long id) {
        int rows = apiKeyMapper.resetUsedTokens(id, LocalDateTime.now(ZoneOffset.UTC));
        if (rows == 0) {
            throw BizException.notFound("密钥不存在：" + id);
        }
        return ApiKeyView.from(apiKeyMapper.selectById(id));
    }
}
