/*
 * Tencent is pleased to support the open source community by making BK-CI 蓝鲸持续集成平台 available.
 *
 * Copyright (C) 2019 Tencent.  All rights reserved.
 *
 * BK-CI 蓝鲸持续集成平台 is licensed under the MIT license.
 *
 * A copy of the MIT License is included in this file.
 *
 *
 * Terms of the MIT License:
 * ---------------------------------------------------
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 * documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or substantial portions of
 * the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT
 * LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN
 * NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
 * SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package com.tencent.devops.store.common.utils

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.tencent.devops.common.api.util.JsonUtil
import com.tencent.devops.common.redis.RedisOperation
import com.tencent.devops.store.pojo.atom.AtomRunInfo
import com.tencent.devops.store.pojo.common.ATOM_POST_VERSION_TEST_FLAG_KEY_PREFIX
import com.tencent.devops.store.pojo.common.enums.StoreTypeEnum
import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

/**
 * 组件运行时信息两级缓存（本地 Caffeine + Redis）。
 *
 * 读路径：本地缓存(L1) → Redis(L2) → 未命中由调用方回源 DB。
 * 写/删路径：同步刷新 L1 与 L2，保证本机立即生效；跨实例依赖 L1 短 TTL 最终一致。
 *
 * Key 由 [StoreUtils.getStoreRunInfoKey] 生成，Redis 写入后按配置设置过期时间。
 */
@Component
class StoreRunInfoCacheManager @Autowired constructor(
    private val redisOperation: RedisOperation
) {

    @Value("\${store.atom.runInfo.cacheExpireSeconds:300}")
    private val cacheExpireSeconds: Long = DEFAULT_REDIS_EXPIRE_SECONDS

    /**
     * 本地缓存总开关。关闭后读路径仅访问 Redis，写/删仍正常更新 Redis（便于紧急降级）。
     */
    @Value("\${store.atom.runInfo.localCacheEnabled:true}")
    private val localCacheEnabled: Boolean = true

    @Value("\${store.atom.runInfo.localCacheExpireSeconds:60}")
    private val localCacheExpireSeconds: Long = DEFAULT_LOCAL_EXPIRE_SECONDS

    @Value("\${store.atom.runInfo.localCacheMaxSize:10000}")
    private val localCacheMaxSize: Long = DEFAULT_LOCAL_MAX_SIZE

    @Value("\${store.atom.runInfo.versionTestFlagLocalCacheExpireSeconds:30}")
    private val versionTestFlagLocalExpireSeconds: Long = DEFAULT_VERSION_TEST_FLAG_LOCAL_EXPIRE_SECONDS

    @Value("\${store.atom.runInfo.versionTestFlagLocalCacheMaxSize:5000}")
    private val versionTestFlagLocalMaxSize: Long = DEFAULT_VERSION_TEST_FLAG_LOCAL_MAX_SIZE

    private lateinit var atomRunInfoLocalCache: Cache<String, AtomRunInfo>

    /**
     * 用包装类型缓存 Redis 中可能为 null 的测试版本标识，避免 Caffeine 对 null 不落盘。
     */
    private lateinit var versionTestFlagLocalCache: Cache<String, VersionTestFlagHolder>

    @PostConstruct
    fun init() {
        atomRunInfoLocalCache = Caffeine.newBuilder()
            .maximumSize(localCacheMaxSize.coerceAtLeast(1))
            .expireAfterWrite(localCacheExpireSeconds.coerceAtLeast(1), TimeUnit.SECONDS)
            .build()
        versionTestFlagLocalCache = Caffeine.newBuilder()
            .maximumSize(versionTestFlagLocalMaxSize.coerceAtLeast(1))
            .expireAfterWrite(versionTestFlagLocalExpireSeconds.coerceAtLeast(1), TimeUnit.SECONDS)
            .build()
        logger.info(
            "StoreRunInfoCacheManager local cache ready, enabled=$localCacheEnabled, " +
                "runInfoExpire=${localCacheExpireSeconds}s, runInfoMaxSize=$localCacheMaxSize, " +
                "versionTestFlagExpire=${versionTestFlagLocalExpireSeconds}s, " +
                "versionTestFlagMaxSize=$versionTestFlagLocalMaxSize, redisExpire=${cacheExpireSeconds}s"
        )
    }

    /**
     * 获取单个插件运行时信息：L1 → Redis → 反序列化后回填 L1。
     * 未命中返回 null，由调用方决定是否回源 DB。
     */
    fun getAtomRunInfo(atomCode: String, version: String): AtomRunInfo? {
        if (atomCode.isBlank() || version.isBlank()) {
            return null
        }
        val localKey = localCacheKey(atomCode, version)
        if (localCacheEnabled) {
            // 返回副本，避免调用方改写 var 字段污染本地缓存中的共享对象
            atomRunInfoLocalCache.getIfPresent(localKey)?.let { return it.copy() }
        }

        val json = try {
            redisOperation.hget(StoreUtils.getStoreRunInfoKey(StoreTypeEnum.ATOM.name, atomCode), version)
        } catch (ignored: Throwable) {
            logger.warn("get atom run info from redis failed|$atomCode@$version", ignored)
            null
        }
        if (json.isNullOrBlank()) {
            return null
        }
        return parseAndCache(localKey, atomCode, version, json)?.copy()
    }

    /**
     * 批量获取插件运行时信息。
     *
     * 1. 优先吃满本地缓存；
     * 2. 未命中按 atomCode 分组，用 hmGet 一次拉取该插件多个版本，减少 Redis RTT；
     * 3. 命中后回填本地缓存。
     *
     * @return key 为 [localCacheKey]，仅包含命中项
     */
    fun batchGetAtomRunInfos(atomCodeVersions: Collection<Pair<String, String>>): Map<String, AtomRunInfo> {
        if (atomCodeVersions.isEmpty()) {
            return emptyMap()
        }
        val result = LinkedHashMap<String, AtomRunInfo>(atomCodeVersions.size)
        val redisMisses = mutableListOf<Pair<String, String>>()

        atomCodeVersions.forEach { (atomCode, version) ->
            if (atomCode.isBlank() || version.isBlank()) {
                return@forEach
            }
            val localKey = localCacheKey(atomCode, version)
            val localHit = if (localCacheEnabled) {
                atomRunInfoLocalCache.getIfPresent(localKey)
            } else {
                null
            }
            if (localHit != null) {
                result[localKey] = localHit.copy()
            } else {
                redisMisses.add(atomCode to version)
            }
        }
        if (redisMisses.isEmpty()) {
            return result
        }

        redisMisses.groupBy({ it.first }, { it.second }).forEach { (atomCode, versions) ->
            val distinctVersions = versions.distinct()
            val values = try {
                redisOperation.hmGet(
                    StoreUtils.getStoreRunInfoKey(StoreTypeEnum.ATOM.name, atomCode),
                    distinctVersions
                )
            } catch (ignored: Throwable) {
                logger.warn("batch get atom run info from redis failed|$atomCode", ignored)
                null
            } ?: return@forEach

            distinctVersions.forEachIndexed { index, version ->
                val json = values.getOrNull(index)
                if (json.isNullOrBlank()) {
                    return@forEachIndexed
                }
                val localKey = localCacheKey(atomCode, version)
                parseAndCache(localKey, atomCode, version, json)?.let { result[localKey] = it.copy() }
            }
        }
        return result
    }

    /**
     * 获取「大版本内是否有测试中版本」标识：L1 → Redis。
     * 返回值语义与 Redis hget 一致（可为 null）。
     */
    fun getAtomVersionTestFlag(atomCode: String, latestVersion: String): String? {
        if (atomCode.isBlank() || latestVersion.isBlank()) {
            return null
        }
        val localKey = localCacheKey(atomCode, latestVersion)
        if (localCacheEnabled) {
            versionTestFlagLocalCache.getIfPresent(localKey)?.let { return it.value }
        }

        val redisValue = try {
            redisOperation.hget("$ATOM_POST_VERSION_TEST_FLAG_KEY_PREFIX:$atomCode", latestVersion)
        } catch (ignored: Throwable) {
            logger.warn("get atom version test flag from redis failed|$atomCode@$latestVersion", ignored)
            null
        }
        if (localCacheEnabled) {
            versionTestFlagLocalCache.put(localKey, VersionTestFlagHolder(redisValue))
        }
        return redisValue
    }

    /**
     * 写入「大版本内是否有测试中版本」标识，同步刷新 L1。
     */
    fun setAtomVersionTestFlag(atomCode: String, latestVersion: String, values: String) {
        if (atomCode.isBlank() || latestVersion.isBlank()) {
            return
        }
        redisOperation.hset(
            key = "$ATOM_POST_VERSION_TEST_FLAG_KEY_PREFIX:$atomCode",
            hashKey = latestVersion,
            values = values
        )
        if (localCacheEnabled) {
            versionTestFlagLocalCache.put(localCacheKey(atomCode, latestVersion), VersionTestFlagHolder(values))
        }
    }

    /**
     * 写入插件运行时缓存并刷新 Key 过期时间，同时回填本地缓存。
     */
    fun setAtomRunInfo(atomCode: String, version: String, values: String) {
        val key = StoreUtils.getStoreRunInfoKey(StoreTypeEnum.ATOM.name, atomCode)
        redisOperation.hset(key, version, values)
        expire(key)
        parseAndCache(localCacheKey(atomCode, version), atomCode, version, values)
    }

    /**
     * 按插件编码精确删除运行时缓存（Redis + 本地），不扫描 Redis。
     * @return 删除的 Redis key 数量
     */
    fun deleteAtomRunInfoCache(atomCodes: Collection<String>): Int {
        val codes = atomCodes.filter { it.isNotBlank() }.distinct()
        if (codes.isEmpty()) {
            return 0
        }
        val keys = codes.map { StoreUtils.getStoreRunInfoKey(StoreTypeEnum.ATOM.name, it) }
        deleteKeys(keys)
        invalidateLocalCache(codes)
        logger.info("delete atom run info cache, size=${keys.size}")
        return keys.size
    }

    /**
     * 仅失效本地缓存（本机），用于运维排查或扩展失效通道。
     */
    fun invalidateLocalCache(atomCodes: Collection<String>) {
        val codes = atomCodes.filter { it.isNotBlank() }.distinct().toSet()
        if (codes.isEmpty()) {
            return
        }
        atomRunInfoLocalCache.asMap().keys.removeIf { key ->
            val atomCode = key.substringBefore(':', missingDelimiterValue = "")
            atomCode in codes
        }
        versionTestFlagLocalCache.asMap().keys.removeIf { key ->
            val atomCode = key.substringBefore(':', missingDelimiterValue = "")
            atomCode in codes
        }
    }

    fun localCacheKey(atomCode: String, version: String): String = "$atomCode:$version"

    private fun parseAndCache(
        localKey: String,
        atomCode: String,
        version: String,
        json: String
    ): AtomRunInfo? {
        return try {
            val atomRunInfo = JsonUtil.to(json, AtomRunInfo::class.java)
            if (localCacheEnabled) {
                atomRunInfoLocalCache.put(localKey, atomRunInfo)
            }
            atomRunInfo
        } catch (ignored: Throwable) {
            logger.warn("parse atom run info failed|$atomCode@$version", ignored)
            null
        }
    }

    private fun deleteKeys(keys: Collection<String>) {
        if (keys.isEmpty()) {
            return
        }
        keys.chunked(DELETE_BATCH_SIZE).forEach { batch ->
            redisOperation.delete(batch)
        }
    }

    private fun expire(key: String) {
        if (cacheExpireSeconds > 0) {
            redisOperation.expire(key, cacheExpireSeconds)
        }
    }

    private data class VersionTestFlagHolder(val value: String?)

    companion object {
        private val logger = LoggerFactory.getLogger(StoreRunInfoCacheManager::class.java)
        private const val DEFAULT_REDIS_EXPIRE_SECONDS = 300L
        private const val DEFAULT_LOCAL_EXPIRE_SECONDS = 60L
        private const val DEFAULT_LOCAL_MAX_SIZE = 10000L
        private const val DEFAULT_VERSION_TEST_FLAG_LOCAL_EXPIRE_SECONDS = 30L
        private const val DEFAULT_VERSION_TEST_FLAG_LOCAL_MAX_SIZE = 5000L
        private const val DELETE_BATCH_SIZE = 200
    }
}
