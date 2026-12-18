package com.grandbear.service;

import com.grandbear.common.Result;
import com.grandbear.dto.AiChatRequest;

public interface IAiService {
    Result chat(AiChatRequest request);
}
