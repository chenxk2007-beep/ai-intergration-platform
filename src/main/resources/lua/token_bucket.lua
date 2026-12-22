-- 令牌桶限流（Redis 单线程执行 Lua = 原子，读-算-扣-写不会被打断）
-- KEYS[1] = 桶的 key（按密钥分桶：ratelimit:key:{apiKeyId}）
-- ARGV[1] = capacity      桶容量（允许的突发上限）
-- ARGV[2] = refillRate    每秒补充的令牌数
-- ARGV[3] = now           当前毫秒时间戳（调用方传入）
-- ARGV[4] = cost          本次要消耗的令牌数（固定 1）
-- 返回：1 = 放行 / 0 = 被限流

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill = tonumber(ARGV[2])
local now = tonumber(ARGV[3])
local cost = tonumber(ARGV[4])

local data = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local ts = tonumber(data[2])

-- 第一次访问：初始化为满桶
if tokens == nil then
    tokens = capacity
    ts = now
end

-- 按时间差补充令牌（负值钳到 0 防时钟回拨），上限 capacity
local delta = math.max(0, now - ts) / 1000
tokens = math.min(capacity, tokens + delta * refill)

local allowed = 0
if tokens >= cost then
    tokens = tokens - cost
    allowed = 1
end

-- 注意：被拒绝时也要写回 ts（否则同一段时间会被重复补充）
redis.call('HMSET', key, 'tokens', tokens, 'ts', now)

-- TTL = 从空桶补满所需时间 + 60 秒余量；不能太短（过期重建=白送一个满桶）
local ttl = math.ceil(capacity / refill * 1000) + 60000
redis.call('PEXPIRE', key, ttl)

return allowed
