package com.atinder.service_status_backend.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.atinder.service_status_backend.service.PushService;

import lombok.RequiredArgsConstructor;

/** Turns alerts on and off for one browser. Public, like the page itself. */
@RestController
@RequestMapping("/api/push")
@RequiredArgsConstructor
public class PushController {

    private final PushService push;

    public record Subscription(String endpoint) {}

    @GetMapping
    public Map<String, String> key() {
        return Map.of("key", push.publicKey());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribe(@RequestBody Subscription subscription) {
        push.subscribe(subscription.endpoint());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@RequestBody Subscription subscription) {
        push.unsubscribe(subscription.endpoint());
    }
}
