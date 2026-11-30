package com.ruoyi.framework.web.service;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import com.ruoyi.common.exception.ServiceException;

/** 与网页登录分开计数，避免混用两个系统的密码或错误次数。 */
@Service
public class MiniAppPasswordAttempts {
    private final StringRedisTemplate redis;
    private final int retries, lockMinutes;
    private static final DefaultRedisScript<Long> FAILURE = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end; return n", Long.class);
    public MiniAppPasswordAttempts(StringRedisTemplate redis,
            @Value("${user.password.maxRetryCount:5}") int retries, @Value("${user.password.lockTime:10}") int lockMinutes) {
        this.redis = redis;this.retries = retries;this.lockMinutes = lockMinutes;
    }
    private String key(String phone) { return "miniapp:password:failures:" + phone; }
    public void check(String phone) {
        String count = redis.opsForValue().get(key(phone));
        if (count != null && Long.parseLong(count) >= retries)
            throw new ServiceException("小程序密码错误次数过多，请" + lockMinutes + "分钟后重试，或使用手机号快捷登录");
    }
    public void failed(String phone) { redis.execute(FAILURE, List.of(key(phone)), String.valueOf(lockMinutes * 60)); }
    public void succeeded(String phone) { redis.delete(key(phone)); }
}
