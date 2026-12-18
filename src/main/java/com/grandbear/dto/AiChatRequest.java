package com.grandbear.dto;

import lombok.Data;

import java.util.List;

@Data
public class AiChatRequest {
    private String message;
    private Double x;
    private Double y;
    private String cityName;
    private List<ChatMessage> history;

    @Data
    public static class ChatMessage {
        private String role;
        private String content;
    }
}
