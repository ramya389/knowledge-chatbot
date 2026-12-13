package com.example.chatbot.web;

import com.example.chatbot.core.ChatResult;
import com.example.chatbot.core.ChatService;
import com.example.chatbot.core.Conversation;
import com.example.chatbot.core.UsageSnapshot;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class ChatController {
    private final ChatService chat;
    private final ClientIdentity identity;

    public ChatController(ChatService chat, ClientIdentity identity) {
        this.chat = chat;
        this.identity = identity;
    }

    /** Ask a question. Budget exhausted -> HTTP 402 with an explanatory answer (rate limit is HTTP 429). */
    @PostMapping("/chat")
    public ResponseEntity<ChatResult> ask(@Valid @RequestBody ChatRequest body, HttpServletRequest request) {
        ChatResult result = chat.chat(identity.resolve(request), body.conversationId(), body.message());
        return ResponseEntity.status(result.blocked() ? HttpStatus.PAYMENT_REQUIRED : HttpStatus.OK).body(result);
    }

    @PostMapping("/conversations")
    public ResponseEntity<Map<String, String>> newConversation(HttpServletRequest request) {
        Conversation c = chat.newConversation(identity.resolve(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("conversationId", c.id()));
    }

    @GetMapping("/conversations/{id}")
    public ConversationView history(@PathVariable String id, HttpServletRequest request) {
        return ConversationView.of(chat.getConversation(identity.resolve(request), id));
    }

    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<Void> clear(@PathVariable String id, HttpServletRequest request) {
        chat.deleteConversation(identity.resolve(request), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/usage")
    public UsageSnapshot usage(HttpServletRequest request) {
        return chat.usage(identity.resolve(request));
    }
}
