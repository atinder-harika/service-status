package com.atinder.service_status_backend.service;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.atinder.service_status_backend.dto.ServiceDTO;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** Pushes each finished check to every open page. Messages from pages are ignored. */
@Slf4j
@Component
@RequiredArgsConstructor
public class StatusSocket extends TextWebSocketHandler {

    // The heap is only 128 MB, so don't let open pages use it up.
    private static final int MAX_PAGES = 500;

    private final ObjectMapper json;
    private final Map<String, WebSocketSession> pages = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (pages.size() >= MAX_PAGES) {
            session.close(CloseStatus.SERVICE_OVERLOAD);
            return;
        }
        // Checks finish on many threads at once, and a plain session can't send from two threads.
        pages.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        pages.remove(session.getId());
    }

    public void send(ServiceDTO check) {
        if (pages.isEmpty()) return;
        TextMessage message;
        try {
            message = new TextMessage(json.writeValueAsString(check));
        } catch (IOException e) {
            log.error("Could not write a check as JSON", e);
            return;
        }
        for (WebSocketSession page : pages.values()) {
            try {
                page.sendMessage(message);
            } catch (Exception e) {
                // One slow or closed page must not stop the others.
                pages.remove(page.getId());
                log.debug("Dropped page {}: {}", page.getId(), e.toString());
            }
        }
    }
}
