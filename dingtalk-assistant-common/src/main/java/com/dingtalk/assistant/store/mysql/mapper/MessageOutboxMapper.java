package com.dingtalk.assistant.store.mysql.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dingtalk.assistant.store.mysql.entity.MessageOutboxEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MessageOutboxMapper extends BaseMapper<MessageOutboxEntity> {
}
