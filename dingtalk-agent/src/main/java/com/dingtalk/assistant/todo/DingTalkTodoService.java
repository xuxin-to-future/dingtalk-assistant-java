package com.dingtalk.assistant.todo;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.dws.DwsCliClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 钉钉待办创建服务。
 * <p>优先走 dws CLI（无需通讯录 unionId），失败时降级 OpenAPI。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkTodoService {

    private final DingTalkProperties props;
    private final DwsCliClient dwsCli;
    private final DingTalkApiClient dingtalkClient;

    /**
     * 为指定用户创建待办。
     *
     * @param executorStaffId 执行者 staffId
     * @param intent          解析出的标题、截止时间、优先级
     */
    public TodoCreateResult createForUser(String executorStaffId, TodoIntent intent) {
        if (intent == null || intent.getTitle() == null || intent.getTitle().isEmpty()) {
            return TodoCreateResult.fail("待办标题不能为空。");
        }
        log.info("Creating todo: executor={} title={}", executorStaffId, intent.getTitle());

        // 1. 优先 dws todo task create
        if (props.isDwsCliEnabled()) {
            TodoCreateResult dwsResult = dwsCli.createTodo(
                executorStaffId, intent.getTitle(), intent.getDueTimeMs(), intent.getPriority());
            if (dwsResult.isSuccess()) {
                return dwsResult;
            }
            log.warn("dws todo create failed, trying OpenAPI: {}", dwsResult.getMessage());
        }

        // 2. 降级 OpenAPI（需 unionId + 待办写权限）
        return dingtalkClient.createTodoTask(
            executorStaffId,
            intent.getTitle(),
            intent.getDueTimeMs(),
            intent.getPriority()
        );
    }
}
