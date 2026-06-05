package com.dingtalk.assistant.dws;

import lombok.Value;

@Value
public class DwsRunResult {
    int exitCode;
    String stdout;
    String stderr;

    public boolean isSuccess() {
        return exitCode == 0;
    }

    public String toReplyText() {
        if (isSuccess()) {
            return stdout.isEmpty() ? "dws 执行成功（无输出）" : stdout;
        }
        String err = stderr.isEmpty() ? "exit " + exitCode : stderr;
        if (err.length() > 800) {
            err = err.substring(0, 800) + "...";
        }
        return "dws 执行失败：\n" + err;
    }
}
