package com.example.chatbot.web;

import com.example.chatbot.core.ConversationNotFoundException;
import com.example.chatbot.core.LlmException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/** Consistent JSON errors. Internal details (stack traces, provider responses, prompts) are never returned or logged. */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> invalid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_REQUEST", msg));
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ErrorBody> badRequest(Exception e) {
        String msg = e instanceof IllegalArgumentException ? e.getMessage() : "Request body is missing or not valid JSON";
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_REQUEST", msg));
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    public ResponseEntity<ErrorBody> notFound(ConversationNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorBody("NOT_FOUND", "Conversation not found"));
    }

    @ExceptionHandler(LlmException.class)
    public ResponseEntity<ErrorBody> llm(LlmException e) {
        log.warn("LLM call failed: {} ({})", e.getMessage(),
                e.getCause() == null ? "no cause" : e.getCause().getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ErrorBody("AI_UNAVAILABLE", "The AI service is temporarily unavailable. Please try again."));
    }

    /** Browsers ask for /favicon.ico etc.; a missing static file is a plain 404, not a server error. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Void> noResource(NoResourceFoundException e) {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> other(Exception e) {
        log.error("Unexpected error: {}", e.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorBody("INTERNAL_ERROR", "Something went wrong."));
    }
}
