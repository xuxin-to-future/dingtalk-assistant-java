package com.dingtalk.assistant.store.mysql.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dingtalk.assistant.store.mysql.entity.MessageStateEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MessageStateMapper extends BaseMapper<MessageStateEntity> {
}
