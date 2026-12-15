package com.example.campus_lost_and_found_backend.websocket;

import com.example.campus_lost_and_found_backend.controller.ChatMessageController;
import com.example.campus_lost_and_found_backend.model.ChatMessage;
import com.example.campus_lost_and_found_backend.model.User;
import com.example.campus_lost_and_found_backend.repository.ChatMessageRepository;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.LocalDateTime;

@Controller
public class ChatSocketController {

    private final ChatMessageRepository repo;
    private final UserRepository userRepo;
    private final ClaimRepository claimRepo;
    private final SimpMessagingTemplate messagingTemplate;

    public ChatSocketController(
            ChatMessageRepository repo,
            UserRepository userRepo,
            ClaimRepository claimRepo,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.repo = repo;
        this.userRepo = userRepo;
        this.claimRepo = claimRepo;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/sendMessage")
    public void sendMessage(ChatMessage message, Principal principal) {
        if (principal == null || message == null || message.getReceiverEmail() == null
                || message.getContent() == null || message.getContent().isBlank()) {
            return;
        }
        String sender = principal.getName().trim().toLowerCase();
        String receiver = message.getReceiverEmail().trim().toLowerCase();
        String content = message.getContent().trim();
        if (sender.equals(receiver) || content.length() > 2000) return;

        User senderUser = userRepo.findByEmailIgnoreCase(sender).orElse(null);
        User receiverUser = userRepo.findByEmailIgnoreCase(receiver).orElse(null);
        if (!ChatMessageController.canChat(senderUser, receiverUser, claimRepo)) {
            return;
        }

        ChatMessage outbound = new ChatMessage();
        outbound.setSenderEmail(senderUser.getEmail().toLowerCase());
        outbound.setReceiverEmail(receiverUser.getEmail().toLowerCase());
        outbound.setContent(content);
        outbound.setItemId(message.getItemId());
        outbound.setSentAt(LocalDateTime.now());
        outbound.setIsRead(false);

        ChatMessage saved = repo.save(outbound);
        messagingTemplate.convertAndSend("/topic/chat." + ChatMessageController.sanitizeTopic(saved.getReceiverEmail()), saved);
        messagingTemplate.convertAndSend("/topic/chat." + ChatMessageController.sanitizeTopic(saved.getSenderEmail()), saved);
    }
}
