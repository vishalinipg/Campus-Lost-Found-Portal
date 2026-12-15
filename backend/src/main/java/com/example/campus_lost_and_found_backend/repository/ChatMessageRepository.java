package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.ChatMessage;
import com.example.campus_lost_and_found_backend.model.Claim;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    List<ChatMessage> findBySenderEmailAndReceiverEmailOrReceiverEmailAndSenderEmailOrderBySentAtAsc(
        String sender1, String receiver1, String sender2, String receiver2
    );

    @Query("""
        SELECT m FROM ChatMessage m
        WHERE (LOWER(m.senderEmail) = LOWER(:u1) AND LOWER(m.receiverEmail) = LOWER(:u2))
           OR (LOWER(m.senderEmail) = LOWER(:u2) AND LOWER(m.receiverEmail) = LOWER(:u1))
        ORDER BY m.sentAt ASC
    """)
    List<ChatMessage> findConversation(@Param("u1") String user1, @Param("u2") String user2);

    @Query("""
        SELECT m FROM ChatMessage m
        WHERE LOWER(m.senderEmail) = LOWER(:email) OR LOWER(m.receiverEmail) = LOWER(:email)
        ORDER BY m.sentAt DESC
    """)
    List<ChatMessage> findAllForUserOrderBySentAtDesc(@Param("email") String email);

    List<ChatMessage> findByClaimOrderBySentAtAsc(Claim claim);

    long countByReceiverEmailIgnoreCaseAndIsReadFalse(String receiverEmail);
}
