package com.example.agent.web;

import com.example.agent.agent.AgentResponse;
import com.example.agent.agent.BankingAgent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ChatController {

    public record ChatRequest(
            String sessionId,
            String userId,
            @NotBlank @Size(max = 2000) String message) {
    }

    private final BankingAgent agent;

    public ChatController(BankingAgent agent) {
        this.agent = agent;
    }

    @PostMapping("/chat")
    public AgentResponse chat(@Valid @RequestBody ChatRequest request) {
        String session = request.sessionId() == null || request.sessionId().isBlank()
                ? UUID.randomUUID().toString()
                : request.sessionId();
        String user = request.userId() == null || request.userId().isBlank() ? "demo-user" : request.userId();
        return agent.run(session, user, request.message());
    }
}
