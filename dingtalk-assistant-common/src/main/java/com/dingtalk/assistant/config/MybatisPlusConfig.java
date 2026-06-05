package com.dingtalk.assistant.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 扫描 Mapper（{@code assistant.mysql.enabled=true} 时生效）。
 */
@Configuration
@ConditionalOnProperty(name = "assistant.mysql.enabled", havingValue = "true")
@MapperScan("com.dingtalk.assistant.store.mysql.mapper")
public class MybatisPlusConfig {
}
