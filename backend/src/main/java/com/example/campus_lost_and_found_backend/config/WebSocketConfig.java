package com.example.campus_lost_and_found_backend.config;

import com.example.campus_lost_and_found_backend.controller.ChatMessageController;
import com.example.campus_lost_and_found_backend.model.User;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.example.campus_lost_and_found_backend.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtService jwtService;
    private final UserRepository userRepository;

    @Value("${app.cors.allowed-origins:http://localhost:8095,http://127.0.0.1:8095,https://localhost:8095}")
    private String allowedOriginsRaw;

    public WebSocketConfig(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = Arrays.stream(allowedOriginsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        registry.addEndpoint("/ws-chat")
                .setAllowedOrigins(origins.length > 0 ? origins : new String[]{"http://localhost:8095"})
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic");
        config.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null) return message;

                if (StompCommand.CONNECT.equals(accessor.getCommand())) {
                    String authHeader = accessor.getFirstNativeHeader("Authorization");
                    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                        throw new AccessDeniedException("Missing WebSocket JWT");
                    }
                    String token = authHeader.substring(7).trim();
                    Map<String, Object> claims = jwtService.parseAndValidate(token);
                    String email = String.valueOf(claims.get("sub"));
                    User user = userRepository.findByEmailIgnoreCase(email)
                            .orElseThrow(() -> new AccessDeniedException("User not found"));
                    if (!Boolean.TRUE.equals(user.getActive())) {
                        throw new AccessDeniedException("Account disabled");
                    }
                    String role = user.getRole() != null ? user.getRole().toUpperCase() : "USER";
                    var auth = new UsernamePasswordAuthenticationToken(
                            user.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role))
                    );
                    accessor.setUser(auth);
                } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
                    Principal user = accessor.getUser();
                    String dest = accessor.getDestination();
                    if (user == null || dest == null) {
                        throw new AccessDeniedException("Authentication required");
                    }
                    String expectedTopic = "/topic/chat." + ChatMessageController.sanitizeTopic(user.getName());
                    if (!dest.equals(expectedTopic)) {
                        throw new AccessDeniedException("Cannot subscribe to another user's chat topic");
                    }
                } else if (StompCommand.SEND.equals(accessor.getCommand())) {
                    if (accessor.getUser() == null) {
                        throw new AccessDeniedException("Authentication required");
                    }
                }
                return message;
            }
        });
    }
}
