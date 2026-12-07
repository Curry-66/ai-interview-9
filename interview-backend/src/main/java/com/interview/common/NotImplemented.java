package com.interview.common;

import org.springframework.http.HttpStatus;

/** 骨架期占位：契约路径已就位，业务实现随后续增量填充 */
public class NotImplemented extends BizException {
    public NotImplemented(String what) {
        super(HttpStatus.NOT_IMPLEMENTED, "NOT_IMPLEMENTED", what + "：骨架期占位，待业务增量实现");
    }
}
