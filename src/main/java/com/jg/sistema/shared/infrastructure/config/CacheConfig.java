package com.jg.sistema.shared.infrastructure.config;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

import java.time.Duration;

@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {
    @Bean
    @ConditionalOnProperty(name="spring.cache.type",havingValue="simple")
    public CacheManager localCacheManager() {
        return new ConcurrentMapCacheManager();
    }
    @Override public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            private void warn(RuntimeException ex) { LoggerFactory.getLogger(CacheConfig.class).warn("Cache unavailable; using database ({})", ex.getClass().getSimpleName()); }
            public void handleCacheGetError(RuntimeException ex,Cache c,Object key) { warn(ex); }
            public void handleCachePutError(RuntimeException ex,Cache c,Object key,Object value) { warn(ex); }
            public void handleCacheEvictError(RuntimeException ex,Cache c,Object key) { warn(ex); }
            public void handleCacheClearError(RuntimeException ex,Cache c) { warn(ex); }
        };
    }

    /**
     * Configures the Redis cache manager with polymorphic type validation.
     * The polymorphic type validator restricts deserialization to trusted
     * application and Java types. Application classes under com.jg.sistema
     * are explicitly allowed, along with java.util collections and
     * java.time types required by the cached objects.
     */
    @Bean
    @ConditionalOnProperty(name="spring.cache.type",havingValue="redis",matchIfMissing=true)
    public RedisCacheManager redisCacheManager(RedisConnectionFactory connectionFactory) {

        return RedisCacheManager.builder(connectionFactory)
                .transactionAware()
                .cacheDefaults(redisDefaults())
                .build();
    }

    public RedisCacheConfiguration redisDefaults() {

        PolymorphicTypeValidator polymorphicTypeValidator = BasicPolymorphicTypeValidator
                .builder()
                .allowIfSubType("com.jg.sistema")
                .allowIfSubType("java.util")
                .allowIfSubType("java.time")
                .build();


        RedisCacheConfiguration defaultConfig = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(60))
                .disableCachingNullValues()
                .serializeKeysWith(
                        RedisSerializationContext.SerializationPair
                                .fromSerializer(new StringRedisSerializer())
                )
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair
                                .fromSerializer(GenericJacksonJsonRedisSerializer
                                        .builder()
                                        .enableDefaultTyping(polymorphicTypeValidator)
                                        .build())
                );

        return defaultConfig;
    }
}
