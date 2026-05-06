package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static com.hmdp.utils.RedisConstants.*;

@Slf4j
@Component
public class CacheClient {

    @Resource
    private  StringRedisTemplate stringRedisTemplate;

    public void set(String key, Object value, Long time, TimeUnit  unit) {
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }

    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit  unit) {
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    public <R, ID> R queryWithPassThrough(String keyPrefix,ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit  unit) {
        String key = keyPrefix + id;

        //1.从redis中查询商铺信息
        String json = stringRedisTemplate.opsForValue().get(key);
        //2.判断redis中是否存在
        if(StrUtil.isNotBlank(json))
        {
            //2.1存在，返回商铺信息
            return JSONUtil.toBean(json,type);
        }
        //2.2 判断缓存中查询的数据是否是空字符串
        if(json != null)
        {
            return null;
        }
        //2.3不存在，根据id查询数据库
        R r = dbFallback.apply(id);
        //3.判断数据库中存不存在
        if(Objects.isNull(r))
        {
            //3.1不存在，缓存空值，返回错误（缓解缓存穿透）
            stringRedisTemplate.opsForValue().set(key, "", CACHE_NULL_TTL, TimeUnit.MINUTES);
            return null;
        }
        //3.2存在，返回商铺信息，并写入redis
        this.set(key, r, time, unit);
        return r;
    }

    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    public <R, ID> R queryWithLogicalExpire(String keyPrefix,String lockKeyPrefix,ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit  unit) {
        String key = keyPrefix + id;
        //1.从redis中查询商铺信息
        String json = stringRedisTemplate.opsForValue().get(key);
        //2.判断redis中是否存在
        if(StrUtil.isBlank(json)){
            //3.未命中直接返回空值
            return null;
        }
        //4.命中，需要先把json反序列化为对象,判断缓存是否过期
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        //4.1 未过期，返回商铺信息
        if(expireTime.isAfter(LocalDateTime.now()))
        {
            return r;
        }
        //4.2 过期，尝试获取锁
        String lockKey = lockKeyPrefix + id;
        boolean isLock = tryLock(lockKey);
        //4。2.1 判断是否获取锁
        if(isLock)
        {
            //4.2.2 获取锁成功，开启独立线程重建数据库
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                try {
                    //查询数据库
                    R r1 = dbFallback.apply(id);
                    //写入redis
                    this.setWithLogicalExpire(key, r1, time, unit);
                }
                catch (Exception e) {
                    throw new RuntimeException(e);
                }
                finally {
                    unlock(lockKey);
                }
            });
        }
        //4.3 返回商铺信息
        return r;
    }

    private boolean tryLock(String key) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    private void unlock(String key) {
        stringRedisTemplate.delete(key);
    }

}
