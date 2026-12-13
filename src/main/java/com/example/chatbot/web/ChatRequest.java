package com.example.chatbot.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,64}$", message = "conversationId may only contain letters, digits, '-' and '_'")
        String conversationId,
        @NotBlank(message = "message must not be blank")
        @Size(max = 1000, message = "message must be at most 1000 characters")
        String message) {}
