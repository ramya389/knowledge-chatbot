package com.example.chatbot.core;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory conversation storage. Conversations are only visible to the user who created them. */
public class ConversationStore {
    private final Map<String, Conversation> conversations = new ConcurrentHashMap<>();

    public Conversation create(String ownerId) {
        Conversation c = new Conversation(UUID.randomUUID().toString().replace("-", "").substring(0, 12), ownerId);
        conversations.put(c.id(), c);
        return c;
    }

    /** Existing conversation of this owner, or a new one with the requested id. */
    public Conversation getOrCreate(String ownerId, String requestedId) {
        if (requestedId == null || requestedId.isBlank()) return create(ownerId);
        Conversation c = conversations.computeIfAbsent(requestedId, id -> new Conversation(id, ownerId));
        if (!c.ownerId().equals(ownerId)) throw new ConversationNotFoundException(requestedId);
        return c;
    }

    public Conversation get(String ownerId, String id) {
        Conversation c = conversations.get(id);
        if (c == null || !c.ownerId().equals(ownerId)) throw new ConversationNotFoundException(id);
        return c;
    }

    public void delete(String ownerId, String id) {
        get(ownerId, id);
        conversations.remove(id);
    }
}
